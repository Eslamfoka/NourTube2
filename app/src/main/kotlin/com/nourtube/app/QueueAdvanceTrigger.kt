package com.nourtube.app

import com.nourtube.app.player.PlaybackCommands
import com.nourtube.app.player.PlayerConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Listens, for the whole life of the process, for the two signals that mean "play the next queued
 * video": a video running to its end, and the media notification's ⏭.
 *
 * **v1.11.4 — why this exists.** Both signals are `MutableSharedFlow`s with `replay = 0`, emitted
 * with `tryEmit`. That combination **discards the value when nobody is collecting** — the buffer
 * exists to keep a slow *existing* subscriber from blocking the emitter, not to hold events for a
 * future one. (`PlaybackCommands`' own KDoc claimed the opposite; it has been corrected.) Until this
 * version the only collectors were two `LaunchedEffect`s inside `NourTubeApp`'s Compose scaffold, so
 * both signals existed only while a composition did.
 *
 * That is the wrong lifetime for this app. Playback deliberately outlives the UI here — background
 * audio, the mini-player, the popup player, notification transport controls — and `PlaybackService`
 * happily keeps going after Android has destroyed `MainActivity`, which EMUI does eagerly on the
 * owner's phone. Every video that finished after that point emitted into nothing, and the queue
 * simply stopped: *"I put a video in the queue list but after the running video finishes the next
 * one doesn't work."*
 *
 * Subscribing from `Application.onCreate` costs one coroutine per signal and creates nothing:
 * [PlayerConnection] is a cheap singleton (it holds a Context; the `MediaController` is only built
 * when something calls `connect()`), and [QueueAutoAdvancer] is behind a [Provider] so its half of
 * the graph — the stream resolver, watch history, resume positions — is not constructed during cold
 * start, which this app guards carefully (see `NourTubeApplication.onCreate`). It is built the first
 * time a video actually ends.
 */
@Singleton
class QueueAdvanceTrigger @Inject constructor(
    private val playerConnection: PlayerConnection,
    private val autoAdvancer: Provider<QueueAutoAdvancer>,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var started = false

    /** Idempotent: `Application.onCreate` is the only caller, but a second call must not double-subscribe. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            playerConnection.playbackEndedSignal().collect { autoAdvancer.get().onPlaybackEnded() }
        }
        scope.launch {
            PlaybackCommands.skipNext.collect { autoAdvancer.get().onPlaybackEnded() }
        }
    }
}
