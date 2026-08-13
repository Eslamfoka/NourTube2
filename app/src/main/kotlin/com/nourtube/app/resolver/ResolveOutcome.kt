package com.nourtube.app.resolver

import com.nourtube.app.tiktok.TikTokVideo

/**
 * Why a paste/share link did not become a playable video (v1.11.9).
 *
 * ## The defect this replaces
 *
 * Before this, every failure -- a dead resolver instance, a network drop, a short link cobalt
 * refused, an unsupported site, and a genuinely private video -- collapsed to `null` at
 * [CobaltResolver], stayed `null` through [ResolverEngine], and was rendered by `LinksViewModel` as
 * one hardcoded sentence naming **"private or login-only pages (most private Facebook and
 * Instagram)"**.
 *
 * So the app told the owner their *public* Facebook video was private, on evidence it never had.
 * Cobalt names the cause precisely in its response; the app was discarding that and substituting a
 * guess. This is the same defect class as v1.11.3's player screen and v1.11.5's tikwm message --
 * the app knowing more than it said -- and the fix is the same shape: carry the reason.
 */
enum class ResolveFailure {
    /** The content is genuinely behind a login or marked private. The only reason allowed to say so. */
    LoginRequired,

    /** The video is deleted, expired, or the page carries no such post any more. */
    Unavailable,

    /** This site or link shape is not something the resolver can handle at all. */
    Unsupported,

    /** A resolver or network problem: rate limits, timeouts, dead instances, 5xx. Worth retrying. */
    Temporary,

    /**
     * The saved media URL has expired and needs re-resolving from the page URL. Facebook and
     * Instagram CDN URLs are signed and last hours, so this is the ordinary state of any link
     * opened the next day -- recoverable, and never the user's fault.
     */
    ExpiredMedia,

    /** The page resolved, but it holds no video (a photo post, a text post, an image carousel). */
    NoVideo,
}

/** The result of resolving a pasted or shared link: a playable video, or why not. */
sealed interface ResolveOutcome {
    data class Resolved(val video: TikTokVideo) : ResolveOutcome

    /** [detail] carries the resolver's own code (e.g. `error.api.fetch.short_link`) for logs. */
    data class Failed(val reason: ResolveFailure, val detail: String? = null) : ResolveOutcome
}

/**
 * Maps a cobalt error code to the reason the user is told.
 *
 * Codes taken from the imputnet/cobalt API, verified against the live instance the app defaults to
 * (`co.otomir23.me`, v11.7.1) on 2026-08-13.
 *
 * **An unrecognised code maps to [ResolveFailure.Temporary], deliberately.** Cobalt adds and renames
 * codes between versions and the app talks to community instances of varying vintage, so unknown
 * codes are expected in normal operation. Calling an unknown failure "private" is exactly the bug
 * this release fixes; calling it "temporary, try again" is both the likelier truth and the harmless
 * direction to be wrong in.
 */
fun cobaltFailureFor(errorCode: String): ResolveFailure {
    val code = errorCode.lowercase()
    return when {
        // Genuinely restricted content. These -- and only these -- may say "private / login".
        code.contains("content.video.private") ||
            code.contains("content.post.private") ||
            code.contains("content.video.age") ||
            code.contains("youtube.login") ||
            code.contains("auth.") && code.contains("login") -> ResolveFailure.LoginRequired

        // Gone, deleted, or never existed. `fetch.empty` is what a valid-shaped but non-existent
        // Facebook/Instagram id answers -- probed directly, so it is mapped from measurement.
        code.contains("content.video.unavailable") ||
            code.contains("content.post.unavailable") ||
            code.contains("content.video.region") ||
            code.contains("fetch.empty") -> ResolveFailure.Unavailable

        // Shapes the resolver will not take. `fetch.short_link` belongs here rather than under
        // Temporary because retrying it unchanged can never succeed -- the caller must expand the
        // link first, which is what ResolverEngine now does before ever reaching this point.
        code.contains("link.unsupported") ||
            code.contains("service.unsupported") ||
            code.contains("service.disabled") ||
            code.contains("link.invalid") ||
            code.contains("fetch.short_link") -> ResolveFailure.Unsupported

        else -> ResolveFailure.Temporary
    }
}

/**
 * The message shown to the user, naming [source] (e.g. "Facebook") so it reads as being about their
 * link rather than about the app.
 *
 * Each reason gets its own wording and its own next step. The word "private" appears in exactly one
 * branch -- [ResolveFailure.LoginRequired] -- which is the property that makes the reported
 * regression impossible to reintroduce, and is asserted by a test over every enum value.
 */
fun resolveFailureMessage(reason: ResolveFailure, source: String): String = when (reason) {
    ResolveFailure.LoginRequired ->
        "This $source video is private or needs a login, so it can't be opened. " +
            "Only public videos work."

    ResolveFailure.Unavailable ->
        "This $source video isn't available any more — it may have been deleted, or the link may " +
            "point at a post that no longer exists."

    ResolveFailure.Unsupported ->
        "That $source link isn't a video NourTube can open. Try opening the video itself and " +
            "sharing it again."

    ResolveFailure.Temporary ->
        "Couldn't reach the resolver for this $source link just now. This is usually temporary — " +
            "check your connection and try again."

    ResolveFailure.ExpiredMedia ->
        "This $source video's link has expired, which happens after a few hours. Tap it again to " +
            "fetch a fresh one."

    ResolveFailure.NoVideo ->
        "That $source link has no video on it — it looks like a photo or text post."
}
