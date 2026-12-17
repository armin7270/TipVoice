package ir.tipstopnetwork.tipvoice.service

/** Where the check and X buttons go relative to the droplet. All values are pixels. */
object BubbleControlsPlacement {
    data class Spot(val x: Int, val y: Int)

    /**
     * Puts the controls beside the droplet, vertically centred on it: on the right when they fit
     * on screen, otherwise on the left. The result is clamped so the controls never leave the screen.
     */
    fun place(
        bubbleX: Int, bubbleY: Int, bubbleW: Int, bubbleH: Int,
        controlsW: Int, controlsH: Int,
        screenW: Int, screenH: Int,
        gap: Int = 0,
    ): Spot {
        val right = bubbleX + bubbleW + gap
        val x = if (right + controlsW <= screenW) right else bubbleX - controlsW - gap
        val y = bubbleY + (bubbleH - controlsH) / 2
        return Spot(
            x.coerceIn(0, (screenW - controlsW).coerceAtLeast(0)),
            y.coerceIn(0, (screenH - controlsH).coerceAtLeast(0)),
        )
    }

    /** Controls show only while recording in tap mode, when the user switched them on. */
    fun visible(enabled: Boolean, holdToTalk: Boolean, recording: Boolean) = enabled && !holdToTalk && recording
}
