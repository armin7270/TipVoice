package ir.tipstopnetwork.tipvoice.data

/**
 * How the floating droplet looks. Pure data so it can be unit-tested and shared by the settings
 * screen (live preview) and the overlay service.
 *
 * - [sizePercent]: 70..150, 100 is the default droplet size.
 * - [opacityPercent]: 20..100, applied while the bubble is idle (it is fully opaque while
 *   recording or processing so the state is always readable).
 * - [shrinkWhenIdle]: after a short pause the idle droplet shrinks to a small dot.
 */
data class BubbleAppearance(
    val sizePercent: Int = DEFAULT_SIZE,
    val opacityPercent: Int = MAX_OPACITY,
    val shrinkWhenIdle: Boolean = false
) {
    val sizeScale: Float get() = sizePercent / 100f
    val idleOpacity: Float get() = opacityPercent / 100f

    /** Opacity for a given state: always opaque when the bubble is busy. */
    fun opacityFor(idle: Boolean): Float = if (idle) idleOpacity else 1f

    /** Extra scale of the idle dot relative to the full droplet (1f when not shrinking). */
    fun dotScale(shrunk: Boolean): Float = if (shrinkWhenIdle && shrunk) DOT_SCALE else 1f

    fun sanitized(): BubbleAppearance = copy(
        sizePercent = sizePercent.coerceIn(MIN_SIZE, MAX_SIZE),
        opacityPercent = opacityPercent.coerceIn(MIN_OPACITY, MAX_OPACITY)
    )

    companion object {
        const val MIN_SIZE = 70
        const val MAX_SIZE = 150
        const val DEFAULT_SIZE = 100
        const val MIN_OPACITY = 20
        const val MAX_OPACITY = 100
        const val DOT_SCALE = 0.42f
        const val SHRINK_DELAY_MS = 2500L
    }
}
