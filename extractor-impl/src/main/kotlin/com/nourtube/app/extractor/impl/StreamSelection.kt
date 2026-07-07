package com.nourtube.app.extractor.impl

import org.schabi.newpipe.extractor.stream.AudioStream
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

/** Picks the highest-average-bitrate entry from [streams]. */
fun bestAudioStream(streams: List<AudioStream>): AudioStream? =
    streams.maxWithOrNull(compareBy { it.averageBitrate })
