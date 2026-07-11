package com.nourtube.app.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins review finding 1 (Round 5 Task 8): [shouldStartPinch] is the pure decision extracted out of
 * `videoSurfaceGestures`' `awaitEachGesture` loop precisely so this doesn't need a Compose UI test
 * harness (none exist anywhere in this repo yet -- see [shouldStartPinch]'s own doc).
 */
class VideoSurfaceGesturesTest {

    @Test
    fun `two pointers with zoom enabled and no active gesture starts a pinch`() {
        assertTrue(shouldStartPinch(VideoGestureMode.NONE, zoomGestureEnabled = true, pointerCount = 2))
    }

    @Test
    fun `a single pointer never starts a pinch regardless of mode`() {
        assertFalse(shouldStartPinch(VideoGestureMode.NONE, zoomGestureEnabled = true, pointerCount = 1))
    }

    @Test
    fun `zoom gesture disabled never starts a pinch even with two pointers`() {
        assertFalse(shouldStartPinch(VideoGestureMode.NONE, zoomGestureEnabled = false, pointerCount = 2))
    }

    @Test
    fun `a second pointer during an active hold-speed never switches to pinch`() {
        // This is the exact bug review finding 1 describes: a second finger joining mid-hold used
        // to unconditionally reassign mode to PINCH, which meant videoSurfaceGestures' finally
        // block never saw mode == HOLD_SPEED and so never called onHoldSpeedEnd() -- the video got
        // stuck at the hold multiplier forever.
        assertFalse(shouldStartPinch(VideoGestureMode.HOLD_SPEED, zoomGestureEnabled = true, pointerCount = 2))
        assertFalse(shouldStartPinch(VideoGestureMode.HOLD_SPEED, zoomGestureEnabled = true, pointerCount = 3))
    }

    @Test
    fun `an already-active pinch or brightness gesture is unaffected by this decision`() {
        // Already-PINCH is expected to keep re-evaluating true each event (that's how the pinch
        // branch keeps tracking span deltas); BRIGHTNESS mode is a same-touch drag that a second
        // pointer joining should still be able to hand off to pinch, unlike HOLD_SPEED.
        assertTrue(shouldStartPinch(VideoGestureMode.PINCH, zoomGestureEnabled = true, pointerCount = 2))
        assertTrue(shouldStartPinch(VideoGestureMode.BRIGHTNESS, zoomGestureEnabled = true, pointerCount = 2))
    }
}
