package com.nourtube.app.extractor.impl

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/** A raw external video (a direct stream URL grabbed from a web page) plus a display [title]. */
data class ExternalVideo(val url: String, val title: String)

/**
 * Lets a raw stream URL flow through the whole videoId-based pipeline without a videoId (Part B,
 * raw-URL player path). The External Browser [register]s a grabbed URL and gets back a short,
 * URL-safe synthetic id (`ext_<n>`); it navigates to the normal player route with that id, and
 * [NewPipeStreamResolver] short-circuits to the registered URL instead of hitting NewPipe. Because
 * every consumer (player, download, clip, enqueue) resolves through the same [videoId] ->
 * StreamResolver call, they all work for the external video with no further plumbing.
 *
 * In-memory (@Singleton): a registered id survives navigation within the process but not a process
 * death (an acceptable edge -- the player would just fail to resolve and the user re-grabs it).
 */
@Singleton
class ExternalVideoRegistry @Inject constructor() {

    private val entries = ConcurrentHashMap<String, ExternalVideo>()
    private val counter = AtomicInteger(0)

    fun register(url: String, title: String): String {
        val id = ID_PREFIX + counter.incrementAndGet()
        entries[id] = ExternalVideo(url, title)
        return id
    }

    fun resolve(id: String): ExternalVideo? = entries[id]

    companion object {
        const val ID_PREFIX = "ext_"

        /** Whether [videoId] is a synthetic external-video id (so callers can skip NewPipe extraction for it). */
        fun isExternalId(videoId: String): Boolean = videoId.startsWith(ID_PREFIX)
    }
}
