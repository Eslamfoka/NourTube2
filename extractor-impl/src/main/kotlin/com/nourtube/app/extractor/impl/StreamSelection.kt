package com.nourtube.app.extractor.impl

import com.nourtube.app.core.model.StreamVariant
import com.nourtube.app.core.model.SubtitleTrack
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.SubtitlesStream
import org.schabi.newpipe.extractor.stream.VideoStream

/** Matches a trailing high-frame-rate suffix, e.g. the "0p60" in "720p60". */
private val TRAILING_HIGH_FRAMERATE_SUFFIX = Regex("""0p\d+$""")
private val NON_DIGIT = Regex("""\D""")

/**
 * Parses a NewPipeExtractor video resolution label (e.g. `"720p"`, `"1080p60"`,
 * [VideoStream.RESOLUTION_UNKNOWN]) into a comparable [Int], for sorting/picking the best
 * [VideoStream].
 *
 * Ports the exact algorithm NewPipe's own reference app uses for this
 * (`org.schabi.newpipe.util.ListHelper.compareVideoStreamResolution`, `TeamNewPipe/NewPipe`):
 * strip a trailing high-frame-rate suffix by replacing it with `"1"` (so e.g. `"720p60"` parses
 * just above plain `"720p"`, reflecting the extra smoothness of the higher frame rate), then
 * strip all remaining non-digit characters and parse what's left, e.g.:
 * ```
 * "720p"    -> 720
 * "720p60"  -> 721
 * "1080p"   -> 1080
 * "1080p60" -> 1081
 * ```
 * Returns `null` if the label has no parseable digits at all (e.g. [VideoStream.RESOLUTION_UNKNOWN],
 * which is `""`) -- callers should treat streams with an unparseable resolution as lowest
 * priority rather than crashing.
 */
fun parseVideoResolution(resolution: String): Int? =
    resolution
        .replace(TRAILING_HIGH_FRAMERATE_SUFFIX, "1")
        .replace(NON_DIGIT, "")
        .toIntOrNull()

/**
 * Picks the highest-resolution entry from [streams] using [parseVideoResolution]. Streams with an
 * unparseable resolution sort last (never preferred over one with a known resolution) but can
 * still be returned if they're the only entry in the list, so a caller never gets a false
 * "no streams" failure purely because of a label this app couldn't parse.
 *
 * Constructible NewPipeExtractor stream classes (`VideoStream`/`AudioStream`, both plain
 * `Serializable` POJOs built via their own `Builder`, with no Android or network dependency) made
 * this practical to unit-test directly, per the task brief's guidance to only extract/test this
 * kind of helper when the dependency's classes are simple enough to construct standalone.
 */
fun bestVideoStream(streams: List<VideoStream>): VideoStream? =
    streams.maxWithOrNull(compareBy { parseVideoResolution(it.getResolution()) ?: -1 })

/**
 * Picks the audio stream to play/save — the video's ORIGINAL language, never an AI dub.
 *
 * YouTube's auto-dubbed videos list one audio stream per language and the dub can carry the
 * highest bitrate, so the old plain max-bitrate pick played originally-Arabic videos in English
 * (owner report 2026-12-10: Arabic videos "speak English"). NewPipeExtractor types each stream
 * ([AudioStream.getAudioTrackType]): tracks typed [AudioTrackType.ORIGINAL] — or unmarked, which
 * is what the original track looks like in responses without track metadata — are the preferred
 * pool; DUBBED/DESCRIPTIVE/SECONDARY tracks are used only when no original/unmarked track exists
 * at all, so a dub-only listing still plays something. Within the pool the pick stays highest
 * average bitrate.
 */
fun bestAudioStream(streams: List<AudioStream>): AudioStream? {
    val originalPool = streams.filter {
        it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL
    }
    val pool = originalPool.ifEmpty { streams }
    return pool.maxWithOrNull(compareBy { it.averageBitrate })
}

/**
 * Maps NewPipeExtractor's progressive/muxed [streams] into playable [StreamVariant]s, sorted
 * best-to-worst using the exact same [parseVideoResolution]-based comparator [bestVideoStream]
 * uses -- so `toStreamVariants(streams).first()`'s URL always matches what [bestVideoStream] would
 * have picked for the same [streams].
 *
 * A stream with an unparseable resolution (e.g. [VideoStream.RESOLUTION_UNKNOWN]) is still kept
 * (so a video that only exposes such a stream has *something* selectable) but sorts last and gets
 * an "Unknown quality" label rather than a blank one.
 *
 * [VideoStream.getHeight] is used for [StreamVariant.heightPx] (the real pixel height, populated
 * by NewPipeExtractor's YouTube extractor from the underlying itag's metadata) rather than
 * [parseVideoResolution]'s label-derived score, which intentionally isn't a real height (e.g. it
 * scores `"720p60"` as `721` to break ties in favor of the higher frame rate). A height of `0`
 * (itag metadata unavailable -- e.g. a hand-built [VideoStream] in a test that never called
 * `setItagItem`) maps to `null`.
 */
fun toStreamVariants(streams: List<VideoStream>): List<StreamVariant> =
    streams
        .sortedByDescending { parseVideoResolution(it.getResolution()) ?: -1 }
        .map { stream ->
            val resolution = stream.getResolution()
            StreamVariant(
                url = stream.content,
                qualityLabel = resolution.takeUnless { it.isNullOrBlank() } ?: "Unknown quality",
                heightPx = stream.height.takeIf { it > 0 },
            )
        }

/**
 * Picks which [variants] index playback should start on. NewPipeExtractor's muxed/progressive
 * streams are already capped around 720p in practice (see [NewPipeStreamResolver]'s class doc),
 * but this explicitly prefers an exact 720p match, else the best quality at or below 720p, else
 * (only if every variant is somehow above 720p) the lowest-quality variant available -- matching
 * this app's existing "playback tops out around 720p" behavior even if a future NewPipeExtractor
 * version ever surfaces a higher-resolution progressive stream.
 *
 * [variants] must already be sorted best-to-worst (see [toStreamVariants]). Returns `0` for an
 * empty list -- callers must not use that index without first checking [variants] is non-empty,
 * matching [StreamOptions][com.nourtube.app.core.model.StreamOptions]'s "never empty on success"
 * contract.
 */
fun defaultVariantIndex(variants: List<StreamVariant>): Int {
    if (variants.isEmpty()) return 0
    val exactMatch = variants.indexOfFirst { it.heightPx == PREFERRED_MAX_HEIGHT_PX }
    if (exactMatch >= 0) return exactMatch
    val bestAtOrBelowPreferred = variants.indexOfFirst { (it.heightPx ?: Int.MAX_VALUE) <= PREFERRED_MAX_HEIGHT_PX }
    if (bestAtOrBelowPreferred >= 0) return bestAtOrBelowPreferred
    return variants.lastIndex
}

/** The quality [defaultVariantIndex] prefers, matching this app's existing ~720p playback cap. */
private const val PREFERRED_MAX_HEIGHT_PX = 720

/**
 * Maps NewPipeExtractor's [streams] into this app's [SubtitleTrack]s for the caption selector.
 * [SubtitlesStream.getLanguageTag] and [SubtitlesStream.getDisplayLanguageName] are guaranteed
 * non-blank for any successfully-constructed [SubtitlesStream] (NewPipeExtractor's own builder
 * validates the language code at construction time -- see [SubtitlesStream]'s class doc), but are
 * still treated as nullable/blank-checked here per this codebase's "every NewPipeExtractor getter
 * is an untrusted platform type" convention (see `NewPipeContentSource`'s class docs).
 */
fun toSubtitleTracks(streams: List<SubtitlesStream>): List<SubtitleTrack> =
    streams.mapNotNull { stream ->
        val languageCode = stream.languageTag
        val languageName = stream.displayLanguageName
        if (languageCode.isNullOrBlank() || languageName.isNullOrBlank()) {
            null
        } else {
            SubtitleTrack(
                url = stream.content,
                languageCode = languageCode,
                languageName = languageName,
                mimeType = stream.format?.getMimeType() ?: "text/vtt",
            )
        }
    }
