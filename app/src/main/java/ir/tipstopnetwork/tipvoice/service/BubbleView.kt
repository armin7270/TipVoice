package ir.tipstopnetwork.tipvoice.service

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewOutlineProvider
import android.graphics.Matrix
import android.graphics.PathMeasure
import android.view.animation.OvershootInterpolator
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.DrawableCompat
import ir.tipstopnetwork.tipvoice.R
import ir.tipstopnetwork.tipvoice.data.BubbleAppearance
import ir.tipstopnetwork.tipvoice.ui.theme.HdColors
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.sin

/**
 * The floating bubble: a round brand-blue disc (no card behind it) with the ice-blue double
 * peak and live waveform bars inside. Drawn by hand so every state animates smoothly. Pure
 * presentation: the service owns all behavior (drag, tap, long-press).
 *
 * Visual states: idle (calm bars), recording (disc stays brand blue; an amber ring/wave and
 * the bars follow the mic level), processing (shimmering wave across the bars), and
 * short-lived done / error flashes. The 0.1.2 device screenshot showed the old droplet
 * silhouette stretched into an amber egg while recording, so the shape no longer changes
 * with state — only the ring and bars do.
 */
class BubbleView(context: Context) : View(context) {

    enum class Visual { IDLE, RECORDING, PROCESSING, DONE, ERROR }

    /** Latest microphone level 0..1; read every frame while recording. */
    var levelProvider: () -> Float = { 0f }

    private val density = resources.displayMetrics.density
    private val dropW = DROP_W_DP * density
    private val dropH = DROP_H_DP * density
    private val ringMax = 6f * density

    private var visual = Visual.IDLE

    // Appearance (size / opacity / shrink-to-dot). `dot` animates 0 (full droplet) .. 1 (small dot).
    private var appearance = BubbleAppearance()
    private var dot = 0f
    private val shrinkRunnable = Runnable {
        if (visual == Visual.IDLE && appearance.shrinkWhenIdle) animateValue(dot, 1f, 280) { dot = it }
    }
    private var flashRunnable: Runnable? = null

    private var colorMix = 0f          // 0 = brand-blue glass, 1 = fully state-tinted
    private var tintColor = Color.TRANSPARENT
    private var level = 0f
    private var pop = 1f
    private var shake = 0f
    private var ringAlpha = 0f
    private var checkProgress = 0f
    private var crossProgress = 0f
    private val bars = FloatArray(BAR_BASE.size) { BAR_BASE[it] * IDLE_SCALE }
    private var barsSettling = false

    private val clock = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000
        repeatCount = ValueAnimator.INFINITE
        interpolator = android.view.animation.LinearInterpolator()
        addUpdateListener { onFrame() }
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dropPath = Path()
    private val work = Path()
    private val m = Matrix()
    private val rect = RectF()

    init {
        // Droplet silhouette, built once in view coordinates (origin = view center).
        buildDrop(dropPath, dropW, dropH)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                val p = Path(dropPath)
                val k = appearance.sizeScale * (1f - dot * (1f - BubbleAppearance.DOT_SCALE))
                val mm = Matrix().apply { setScale(k, k) }
                p.transform(mm)
                p.offset(view.width / 2f, view.height / 2f)
                outline.setConvexPath(p)
                outline.alpha = 0.9f
            }
        }
        elevation = 7f * density
        contentDescription = context.getString(R.string.app_name)
    }

    private fun palette(): HdColors {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return if (night) HdColors.Dark else HdColors.Light
    }

    private fun isNight() = palette().isDark

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        syncClock()
    }

    override fun onDetachedFromWindow() {
        clock.cancel()
        removeCallbacks(shrinkRunnable)
        flashRunnable?.let { removeCallbacks(it) }
        super.onDetachedFromWindow()
    }

    private fun syncClock() {
        val needs = visual != Visual.IDLE || level > 0.01f || barsSettling
        if (needs && !clock.isRunning && isAttachedToWindow) clock.start()
        if (!needs && clock.isRunning) clock.cancel()
    }

    /** True when (x, y) in view coordinates is inside the droplet (for the touch hit area). */
    fun hitsDroplet(x: Float, y: Float): Boolean {
        // The touch target keeps its full size even when the droplet shrinks to a dot.
        val slop = 6f * density
        val k = appearance.sizeScale
        rect.set(width / 2f - dropW * k / 2 - slop, height / 2f - dropH * k / 2 - slop, width / 2f + dropW * k / 2 + slop, height / 2f + dropH * k / 2 + slop)
        return rect.contains(x, y)
    }

    /** Apply size / opacity / shrink settings. Safe to call often (every settings change). */
    fun setAppearance(next: BubbleAppearance) {
        val clean = next.sanitized()
        if (clean == appearance) return
        appearance = clean
        if (!clean.shrinkWhenIdle) {
            removeCallbacks(shrinkRunnable)
            animateValue(dot, 0f, 180) { dot = it }
        } else wake()
        requestLayout()
        invalidateOutline()
        applyAlpha(animated = true)
        invalidate()
    }

    /** Expand a shrunken dot and restart the idle timer. Called on touch and on state changes. */
    fun wake() {
        removeCallbacks(shrinkRunnable)
        if (dot > 0f) animateValue(dot, 0f, 180) { dot = it }
        if (appearance.shrinkWhenIdle && visual == Visual.IDLE) {
            postDelayed(shrinkRunnable, BubbleAppearance.SHRINK_DELAY_MS)
        }
    }

    private fun applyAlpha(animated: Boolean) {
        val target = appearance.opacityFor(visual == Visual.IDLE)
        if (!animated) { alpha = target; return }
        animate().alpha(target).setDuration(200).start()
    }

    fun setVisual(next: Visual, haptic: Boolean = true) {
        if (next == visual) return
        flashRunnable?.let { removeCallbacks(it) }
        flashRunnable = null
        val prev = visual
        visual = next
        applyAlpha(animated = true)
        wake()
        val c = palette()
        // Brand state colors: recording amber, processing blue, done green, error red.
        tintColor = when (next) {
            Visual.RECORDING -> c.connecting.toArgb()
            Visual.PROCESSING -> c.accent.toArgb()
            Visual.DONE -> c.success.toArgb()
            Visual.ERROR -> c.danger.toArgb()
            Visual.IDLE -> Color.TRANSPARENT
        }
        val tintTarget = when (next) {
            Visual.DONE, Visual.ERROR -> 1f
            Visual.RECORDING -> 0.22f
            Visual.PROCESSING -> 0.55f
            Visual.IDLE -> 0f
        }
        animateValue(colorMix, tintTarget, 240) { colorMix = it }
        animateValue(ringAlpha, if (next == Visual.RECORDING) 1f else 0f, 220) { ringAlpha = it }
        animateValue(checkProgress, if (next == Visual.DONE) 1f else 0f, if (next == Visual.DONE) 320 else 120) { checkProgress = it }
        animateValue(crossProgress, if (next == Visual.ERROR) 1f else 0f, if (next == Visual.ERROR) 260 else 120) { crossProgress = it }
        if (next != Visual.RECORDING) animateValue(level, 0f, 260) { level = it }
        if (next != prev) {
            ValueAnimator.ofFloat(0.88f, 1f).apply {
                duration = 380
                interpolator = OvershootInterpolator(2.2f)
                addUpdateListener { pop = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        if (next == Visual.ERROR) {
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 380
                addUpdateListener { shake = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        if (haptic) buzz(next)
        barsSettling = true
        syncClock()
        invalidate()
    }

    /** Snap to a state with no animation (previews and screenshot tests only). */
    fun snapTo(next: Visual, levelNow: Float = 0f, timeSec: Float = 0.3f) {
        visual = next
        val c = palette()
        tintColor = when (next) {
            Visual.RECORDING -> c.connecting.toArgb()
            Visual.PROCESSING -> c.accent.toArgb()
            Visual.DONE -> c.success.toArgb()
            Visual.ERROR -> c.danger.toArgb()
            Visual.IDLE -> Color.TRANSPARENT
        }
        colorMix = when (next) {
            Visual.DONE, Visual.ERROR -> 1f
            Visual.RECORDING -> 0.22f
            Visual.PROCESSING -> 0.55f
            Visual.IDLE -> 0f
        }
        ringAlpha = if (next == Visual.RECORDING) 1f else 0f
        checkProgress = if (next == Visual.DONE) 1f else 0f
        crossProgress = if (next == Visual.ERROR) 1f else 0f
        level = levelNow
        for (i in bars.indices) bars[i] = barTarget(i, timeSec)
        invalidate()
    }

    /** Show done or error for a moment, then settle back to idle. */
    fun flash(kind: Visual, holdMs: Long = 900L) {
        if (kind != Visual.DONE && kind != Visual.ERROR) return
        setVisual(kind)
        val r = Runnable { setVisual(Visual.IDLE, haptic = false) }
        flashRunnable = r
        postDelayed(r, holdMs)
    }

    private fun buzz(v: Visual) {
        val const = when (v) {
            Visual.RECORDING, Visual.DONE ->
                if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP
            Visual.PROCESSING -> HapticFeedbackConstants.CLOCK_TICK
            Visual.ERROR ->
                if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
            Visual.IDLE -> return
        }
        performHapticFeedback(const)
    }

    private fun animateValue(from: Float, to: Float, ms: Long, set: (Float) -> Unit) {
        ValueAnimator.ofFloat(from, to).apply {
            duration = ms
            interpolator = android.view.animation.DecelerateInterpolator(1.6f)
            addUpdateListener { set(it.animatedValue as Float); invalidate() }
            start()
        }
    }

    private fun nowSec(): Float = (System.nanoTime() / 1_000_000L % 100_000L) / 1000f

    private fun barTarget(i: Int, t: Float): Float {
        val base = BAR_BASE[i]
        return when (visual) {
            Visual.RECORDING -> {
                val wobble = 1f + 0.18f * level * sin(t * 9f + i * 1.7f)
                (base * (0.22f + 0.95f * level) * wobble).coerceIn(0.1f, 1f)
            }
            Visual.PROCESSING -> {
                val w = 0.5f + 0.5f * sin(2 * PI * (t * 0.9f - i / BAR_BASE.size.toFloat())).toFloat()
                base * (0.4f + 0.5f * w)
            }
            Visual.DONE, Visual.ERROR -> base * 0.4f
            Visual.IDLE -> base * IDLE_SCALE
        }
    }

    private fun onFrame() {
        if (visual == Visual.RECORDING) {
            val target = levelProvider().coerceIn(0f, 1f)
            // fast attack, slow release: feels like a physical meter
            level += (target - level) * (if (target > level) 0.45f else 0.12f)
        }
        val t = nowSec()
        var settling = false
        for (i in bars.indices) {
            val target = barTarget(i, t)
            bars[i] += (target - bars[i]) * 0.28f
            if (kotlin.math.abs(target - bars[i]) > 0.004f) settling = true
        }
        barsSettling = settling
        if (visual == Visual.IDLE && level <= 0.01f && !settling) syncClock()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val k = appearance.sizeScale * (1f - dot * (1f - BubbleAppearance.DOT_SCALE))
        val dx = if (visual == Visual.ERROR) sin(shake * PI * 4).toFloat() * (1f - shake) * 5f * density else 0f
        canvas.save()
        canvas.translate(dx, 0f)
        canvas.scale(pop, pop, cx, cy)
        canvas.translate(cx, cy)
        canvas.scale(k, k)

        // Ripple rings that follow the droplet silhouette (recording)
        if (ringAlpha > 0.01f) {
            val ringColor = if (visual == Visual.RECORDING) RECORDING_AMBER else BRAND_GLOW
            for (k in 1..2) {
                val grow = 1f + (ringMax * (0.35f + level) * k * 0.55f) / dropW
                m.setScale(grow, grow)
                work.set(dropPath); work.transform(m)
                ringPaint.color = ColorUtils.setAlphaComponent(ringColor, ((90 - 30 * k) * ringAlpha * (0.5f + 0.5f * level)).toInt().coerceIn(0, 255))
                canvas.drawPath(work, ringPaint)
            }
        }

        // Glass droplet body: brand-blue gradient #2196F3 -> #0B2A5B.
        val top = 0xFF2196F3.toInt()
        val bottom = 0xFF0B2A5B.toInt()
        val tintTop = ColorUtils.blendARGB(top, tintColor, colorMix)
        val tintBottom = ColorUtils.blendARGB(bottom, tintColor, colorMix)
        fillPaint.shader = LinearGradient(0f, -dropH / 2, 0f, dropH / 2, tintTop, tintBottom, Shader.TileMode.CLAMP)
        canvas.drawPath(dropPath, fillPaint)
        borderPaint.shader = LinearGradient(
            0f, -dropH / 2, 0f, dropH / 2,
            0xCC38BDF8.toInt(), 0x5538BDF8, Shader.TileMode.CLAMP
        )
        canvas.drawPath(dropPath, borderPaint)

        // Soft highlight, top-left
        shine.color = 0x66FFFFFF
        rect.set(-dropW * 0.30f, -dropH * 0.36f, -dropW * 0.06f, -dropH * 0.20f)
        canvas.save()
        canvas.rotate(-35f, rect.centerX(), rect.centerY())
        canvas.drawOval(rect, shine)
        canvas.restore()

        // Ice-blue double peak (the one TipsTopNetwork logo mark), small, above the bars.
        if (dot < 0.5f) {
            val u = dropW / 100f
            val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = ColorUtils.setAlphaComponent(0xFFC9EFFF.toInt(), (255 * (1f - dot)).toInt().coerceIn(0, 255))
            }
            work.reset()
            // Small peak (left) and big peak (right), unit box centred on origin.
            work.moveTo(-22f * u, -16f * u); work.lineTo(-10f * u, -34f * u); work.lineTo(0f, -16f * u); work.close()
            work.moveTo(-4f * u, -16f * u); work.lineTo(12f * u, -42f * u); work.lineTo(26f * u, -16f * u); work.close()
            canvas.drawPath(work, peakPaint)
        }

        // Waveform bars
        val barsAlpha = ((1f - checkProgress) * (1f - crossProgress) * (1f - dot)).coerceIn(0f, 1f)
        if (barsAlpha > 0.01f) {
            val shimmer = if (visual == Visual.PROCESSING) 0.78f + 0.22f * sin(nowSec() * 6f) else 1f
            val barAlpha = (255 * barsAlpha * shimmer).toInt().coerceIn(0, 255)
            val bw = dropW * 0.064f
            val gap = dropW * 0.115f
            val maxH = dropH * 0.34f
            val midY = dropH * 0.16f
            val n = bars.size
            for (i in 0 until n) {
                val x = (i - (n - 1) / 2f) * gap
                val h = (bars[i] * maxH).coerceAtLeast(bw)
                rect.set(x - bw / 2, midY - h / 2, x + bw / 2, midY + h / 2)
                // Mature multicolour gradient bars (3.0.8 design language), ice-white centre.
                barPaint.color = ColorUtils.setAlphaComponent(BAR_COLORS[i % BAR_COLORS.size], barAlpha)
                canvas.drawRoundRect(rect, bw / 2, bw / 2, barPaint)
            }
        }
        glyphPaint.color = Color.WHITE
        if (checkProgress > 0.01f) {
            val u = density
            work.reset()
            work.moveTo(-8f * u, 2f * u)
            work.lineTo(-2.5f * u, 7.5f * u)
            work.lineTo(8f * u, -6f * u)
            val pm = PathMeasure(work, false)
            val seg = Path()
            pm.getSegment(0f, pm.length * checkProgress, seg, true)
            canvas.drawPath(seg, glyphPaint)
        }
        if (crossProgress > 0.01f) {
            val u = density * 7f * crossProgress
            canvas.drawLine(-u, -u + 2 * density, u, u + 2 * density, glyphPaint)
            canvas.drawLine(-u, u + 2 * density, u, -u + 2 * density, glyphPaint)
        }
        canvas.restore()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val k = appearance.sizeScale
        setMeasuredDimension(((DROP_W_DP + 2 * PAD_DP) * k * density).toInt(), ((DROP_H_DP + 2 * PAD_DP) * k * density).toInt())
    }

    companion object {
        const val DROP_W_DP = 56f
        const val DROP_H_DP = 56f
        const val PAD_DP = 9f
        const val WINDOW_W_DP = DROP_W_DP + 2 * PAD_DP
        const val WINDOW_H_DP = DROP_H_DP + 2 * PAD_DP
        private const val IDLE_SCALE = 0.6f
        /** Icy glow / ring color of the TipsTopNetwork double peak. */
        private const val BRAND_GLOW = 0xFF38BDF8.toInt()

        /** Brand connecting/recording amber, used for the ring only — never the whole disc. */
        private const val RECORDING_AMBER = 0xFFF59E0B.toInt()

        /** Relative heights of the 7 bars, same pattern as the app icon. */
        val BAR_BASE = floatArrayOf(0.25f, 0.43f, 0.68f, 1f, 0.68f, 0.43f, 0.25f)
        private val BAR_COLORS = intArrayOf(
            0xFF22D3EE.toInt(), 0xFF38BDF8.toInt(), 0xFF7EE4FF.toInt(), 0xFFFFFFFF.toInt(),
            0xFF7EE4FF.toInt(), 0xFF38BDF8.toInt(), 0xFF22D3EE.toInt(),
        )

        /** Round disc silhouette centered on the origin; same shape in every state. */
        fun buildDrop(out: Path, w: Float, h: Float) {
            out.reset()
            out.addCircle(0f, 0f, minOf(w, h) / 2f, Path.Direction.CW)
        }
    }
}
