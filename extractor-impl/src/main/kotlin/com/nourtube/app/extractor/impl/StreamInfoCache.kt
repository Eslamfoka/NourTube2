package com.nourtube.app.extractor.impl

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * How long a fetched [StreamInfo] stays reusable.
 *
 * **Raised from 120s to 10 minutes in v1.11.14**, against the owner's report that opening a video
 * "takes many sec". The dominant cost of an open is running YouTube's obfuscated `nsig` script
 * through Rhino, which Android forces into interpreted mode — unavoidable the first time, and pure
 * waste every time after. Two minutes was short enough that the ordinary loop of backing out of a
 * video and opening it again, or returning to one watched earlier in the session, paid that cost
 * afresh.
 *
 * This adds **no** requests — it strictly removes them, so it cannot contribute to the request-burst
 * throttling documented in v1.11.3. The bound on how long it may safely be is stream-URL expiry:
 * YouTube's `googlevideo` URLs carry an `expire` several hours out, so ten minutes stays far inside
 * the window where a cached entry is still playable.
 */
private const val CACHE_TTL_MS = 600_000L

/**
 * How many videos' info to keep.
 *
 * 12 → 24 alongside the TTL rise: a longer window is only useful if entries survive it, and 12 was
 * small enough that a scroll through a feed could evict a video the user was about to reopen. Still
 * a de-duplicating cache, not an archive — a `StreamInfo` is a modest object and 24 is bounded.
 */
private const val MAX_CACHED = 24

/** Attempts per request: the first try plus two retries. */
private const val MAX_ATTEMPTS = 3

/** Backoff before retry 1 and retry 2. Short — a person is staring at a spinner. */
private val RETRY_DELAYS_MS = longArrayOf(400L, 1_200L)

/**
 * One shared, de-duplicating, retrying front door to `StreamInfo.getInfo()`.
 *
 * **The bug this fixes.** Opening a video fired *two* independent `StreamInfo.getInfo()` calls for
 * the same id, back to back: `PlayerViewModel` → [NewPipeStreamResolver] to resolve the playable
 * stream, and `PlayerDetailsViewModel` → [NewPipeContentSource.fetchVideoDetails] to fill the info
 * panel. `NewPipeContentSource` documented this as a deliberate tradeoff. It stopped being harmless:
 * YouTube throttles bursts of identical requests from one IP, so the second call was the one that
 * got refused — which is exactly the shape of the failure the owner saw, a video that plays fine
 * with "Failed to fetch video details" printed underneath it.
 *
 * Three things address it, in order of how much they matter:
 *
 * 1. **De-duplication.** Both callers now come through here. The second one arriving while the first
 *    is still in flight *joins* it ([inFlight]) rather than opening its own connection, so one player
 *    open is one request instead of two.
 * 2. **A short TTL cache.** A repeat within [CACHE_TTL_MS] — re-opening the same video, rotating the
 *    screen, the details panel retrying — is served from memory with no network at all.
 * 3. **Retry with backoff.** What's left of genuine transient failures (a throttle, a dropped
 *    connection, a signature-cipher hiccup) is retried up to [MAX_ATTEMPTS] times. Permanent
 *    failures — private, deleted, age- or region-blocked — are [isPermanent] and returned
 *    immediately, because retrying those just makes the user wait longer for the same answer.
 *
 * Failures are never cached, so a retry after a failure always goes back to the network.
 */
@Singleton
class StreamInfoCache @Inject constructor() {

    private data class Entry(val info: StreamInfo, val fetchedAtMs: Long)

    /** Access-ordered so eviction drops the least-recently-used entry. */
    private val cache = object : LinkedHashMap<String, Entry>(MAX_CACHED, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > MAX_CACHED
    }

    private val inFlight = mutableMapOf<String, Deferred<Result<StreamInfo>>>()
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * The [StreamInfo] for [videoId] — from cache, by joining an in-flight fetch, or by fetching it
     * with retries. Both the stream resolver and the details fetcher call this.
     */
    suspend fun get(videoId: String): Result<StreamInfo> {
        val now = System.currentTimeMillis()
        var fresh: StreamInfo? = null
        var job: Deferred<Result<StreamInfo>>? = null

        mutex.withLock {
            val entry = cache[videoId]
            if (entry != null && now - entry.fetchedAtMs < CACHE_TTL_MS) {
                fresh = entry.info
            } else {
                // Stale entries are dropped here rather than re-checked on every call.
                if (entry != null) cache.remove(videoId)
                // getOrPut is what makes a concurrent second caller join the first one's fetch
                // instead of starting its own — the de-duplication this class exists for.
                job = inFlight.getOrPut(videoId) { scope.async { fetchWithRetries(videoId) } }
            }
        }

        fresh?.let { return Result.success(it) }
        val running = job ?: return Result.failure(IllegalStateException("No fetch started for $videoId"))

        val result = running.await()
        mutex.withLock {
            // Identity check: a later caller may already have replaced this entry after a failure.
            if (inFlight[videoId] === running) inFlight.remove(videoId)
            // Only successes are cached — a failure must be able to retry against the network.
            result.getOrNull()?.let { cache[videoId] = Entry(it, System.currentTimeMillis()) }
        }
        return result
    }

    /** Drop everything — used when the app wants a genuinely fresh fetch (an explicit user retry). */
    suspend fun invalidate(videoId: String) {
        mutex.withLock { cache.remove(videoId) }
    }

    private suspend fun fetchWithRetries(videoId: String): Result<StreamInfo> {
        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
        var lastError: Throwable? = null
        repeat(MAX_ATTEMPTS) { attempt ->
            val result = runCatching { StreamInfo.getInfo(ServiceList.YouTube, watchUrl) }
            result.onSuccess { return Result.success(it) }
            val error = result.exceptionOrNull() ?: return Result.failure(
                IllegalStateException("StreamInfo.getInfo returned neither a value nor an error"),
            )
            lastError = error
            // Anything that isn't a transient network/extraction hiccup won't get better by asking
            // again, and anything we can't classify is rethrown rather than swallowed.
            if (isPermanent(error) || !isRetryable(error)) {
                logExtractionFailure(videoId, attempt, error, giveUp = true)
                return Result.failure(error)
            }
            logExtractionFailure(videoId, attempt, error, giveUp = false)
            if (attempt < RETRY_DELAYS_MS.size) delay(RETRY_DELAYS_MS[attempt])
        }
        return Result.failure(lastError ?: IllegalStateException("No attempts were made for $videoId"))
    }

    /**
     * Whether asking again could plausibly succeed. Only the two exception families NewPipeExtractor
     * throws for network and parsing trouble qualify; anything else (a programming error, an OOM)
     * propagates instead of being retried three times and then reported as a fetch failure.
     */
    private fun isRetryable(error: Throwable): Boolean =
        error is IOException || error is ExtractionException

    /**
     * A definitive "no" from YouTube — private, deleted, age-restricted, region-blocked, members-only.
     * [ContentNotAvailableException] is the parent of all of those in NewPipeExtractor, so one check
     * covers them and the user gets the real answer immediately instead of after two pointless waits.
     */
    private fun isPermanent(error: Throwable): Boolean = error is ContentNotAvailableException
}

/**
 * The one place an extraction failure becomes visible.
 *
 * Before this existed, `extractor-impl` logged nothing at all and `PlayerScreen` replaced the
 * computed reason with a fixed "This video can't be played". A whole debugging session went into
 * unzipping the shipped APK and grepping `classes.dex` for NewPipe and Rhino classes — work that a
 * single logged exception class would have made unnecessary. The full cause chain is printed
 * because the interesting part is usually the *bottom* of it: an `IOException` wrapping a
 * `SocketTimeoutException` is a network stall, but one wrapping a 429 is YouTube throttling the
 * device's IP, and those want opposite responses from the user.
 */
private fun logExtractionFailure(videoId: String, attempt: Int, error: Throwable, giveUp: Boolean) {
    // take(6) is a guard, not a style choice: a self-referencing cause is handled by the !== check,
    // but a two-throwable cycle (a.cause == b, b.cause == a) would otherwise spin forever, and this
    // runs on a user's device inside a failure path.
    val chain = generateSequence(error) { it.cause.takeIf { cause -> cause !== it } }
        .take(6)
        .joinToString(" <- ") { "${it::class.java.simpleName}: ${it.message.orEmpty().take(160)}" }
    val verdict = if (giveUp) "giving up" else "will retry"
    Log.w("NourTubeExtract", "getInfo($videoId) attempt ${attempt + 1}/$MAX_ATTEMPTS failed, $verdict — $chain")
}

/**
 * A message a person can act on, for a failed video-details fetch.
 *
 * The old text was `Failed to fetch video details for videoId="kgaIClin81c"` — an internal
 * identifier and a verb, printed in red across the info panel. It told the owner nothing about
 * whether to wait, retry, or give up. This says which of those it is: content YouTube refuses to
 * serve reads differently from a connection that dropped, and both read differently from a throttle
 * that will clear on its own. Pure, so it's unit-testable.
 */
fun videoDetailsErrorMessage(error: Throwable): String = when {
    error is ContentNotAvailableException ->
        "YouTube won't share this video's details — it may be private, removed, or blocked in your region."
    error is IOException ->
        "Couldn't reach YouTube. Check your connection and try again."
    error is ExtractionException ->
        "YouTube didn't answer with the details this time. Tap to try again."
    else ->
        "Couldn't load this video's details. Tap to try again."
}
