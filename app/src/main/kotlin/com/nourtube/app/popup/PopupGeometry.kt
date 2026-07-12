package com.nourtube.app.popup

/**
 * Pure geometry/decision helpers for [PopupPlayerService]'s floating overlay window -- kept free of
 * any `android.*` type so they're unit-testable from a plain JVM test, the same "extract the math,
 * leave the `WindowManager`/`View` glue compile-verified-only" split this codebase already follows
 * for [com.nourtube.app.record.screenRecordingFileName] and its siblings (`ScreenshotSaver`'s/
 * `ClipExporter`'s filename builders, `ClipTrimming`'s range math).
 */

/** The popup window's height for a 16:9 aspect ratio, given its (fixed) [widthPx]. */
fun popupHeightPx(widthPx: Int): Int = widthPx * 9 / 16

/**
 * Clamps a candidate top-left window position ([x], [y]) so a [popupWidth]x[popupHeight] window
 * never ends up positioned off either edge of a [screenWidth]x[screenHeight] screen. A screen
 * smaller than the popup itself (degenerate, but not impossible on a tiny or rotated display) still
 * returns a valid `(0, 0)` rather than a negative range, via [Int.coerceAtLeast] on the upper bound.
 */
fun clampPopupPosition(
    x: Int,
    y: Int,
    popupWidth: Int,
    popupHeight: Int,
    screenWidth: Int,
    screenHeight: Int,
): Pair<Int, Int> {
    val maxX = (screenWidth - popupWidth).coerceAtLeast(0)
    val maxY = (screenHeight - popupHeight).coerceAtLeast(0)
    return x.coerceIn(0, maxX) to y.coerceIn(0, maxY)
}

/**
 * The popup's new top-left position after a drag gesture: [initialWindowX]/[initialWindowY] (the
 * window's position when the drag's `ACTION_DOWN` landed) offset by however far the pointer has
 * moved in raw screen coordinates since then ([downRawX]/[downRawY] to [currentRawX]/[currentRawY]),
 * then clamped on-screen via [clampPopupPosition]. Using the *raw* down-to-current delta (rather
 * than accumulating a running total across every `ACTION_MOVE`) avoids drift from clamping: a drag
 * that pushes the window against an edge and keeps going doesn't "wind up" slack that would
 * otherwise cause a jump once the drag later reverses direction.
 */
fun draggedPopupPosition(
    initialWindowX: Int,
    initialWindowY: Int,
    downRawX: Float,
    downRawY: Float,
    currentRawX: Float,
    currentRawY: Float,
    popupWidth: Int,
    popupHeight: Int,
    screenWidth: Int,
    screenHeight: Int,
): Pair<Int, Int> {
    val candidateX = initialWindowX + (currentRawX - downRawX).toInt()
    val candidateY = initialWindowY + (currentRawY - downRawY).toInt()
    return clampPopupPosition(candidateX, candidateY, popupWidth, popupHeight, screenWidth, screenHeight)
}

/**
 * Whether [PopupPlayerService.onStartCommand] should actually show the popup window: only when the
 * "draw over other apps" permission is currently granted ([hasOverlayPermission] --
 * `Settings.canDrawOverlays`, checked at the call site since this file stays framework-free) and no
 * popup is already showing or in the process of starting ([alreadyShowing]) -- the double-start
 * guard, mirroring `ScreenRecordService.beginRecording`'s guard against a second concurrent start
 * silently leaking/overwriting the first one's resources.
 */
fun shouldShowPopup(hasOverlayPermission: Boolean, alreadyShowing: Boolean): Boolean =
    hasOverlayPermission && !alreadyShowing
