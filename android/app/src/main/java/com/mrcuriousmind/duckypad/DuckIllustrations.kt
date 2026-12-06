package com.mrcuriousmind.duckypad

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Illustrated DuckyPad mascot hero banner with animated Wi-Fi waves,
 * stylized duck with gaming headset, gamepad silhouette, and floating button glyphs.
 */
class DuckHeroView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var phase = 0f
    private var theme: ControllerTheme = ControllerTheme.MIDNIGHT_DUCK

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2600L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    fun setTheme(next: ControllerTheme) {
        theme = next
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w * 0.5f
        val cy = h * 0.56f
        val unit = min(w * 0.25f, h * 0.42f)
        val bob = sin(phase * Math.PI * 2.0).toFloat() * (unit * 0.04f)

        // Ambient radial spotlight
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx, cy, unit * 2.1f,
            intArrayOf(
                Color.argb(72, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent)),
                Color.argb(28, Color.red(theme.secondaryAccent), Color.green(theme.secondaryAccent), Color.blue(theme.secondaryAccent)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, unit * 2.1f, paint)
        paint.shader = null

        // Pulsing Wi-Fi waves above mascot
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        for (i in 0..2) {
            val waveProgress = (phase + i * 0.33f) % 1f
            val r = unit * (0.72f + waveProgress * 0.72f)
            val alpha = ((1f - waveProgress) * 165f).toInt().coerceIn(0, 165)
            paint.strokeWidth = unit * 0.055f
            paint.color = Color.argb(alpha, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent))
            val oval = RectF(cx - r, cy - unit * 0.52f - r * 0.8f, cx + r, cy - unit * 0.52f + r * 0.8f)
            canvas.drawArc(oval, -135f, 90f, false, paint)
        }

        // Stylized gamepad silhouette backdrop behind the duck
        drawControllerBackdrop(canvas, cx, cy + unit * 0.20f + bob * 0.4f, unit * 1.38f)

        // Duck mascot body & head
        val duckY = cy + bob
        drawDuckMascot(canvas, cx, duckY, unit * 0.80f)

        // Floating geometric PlayStation / Xbox button glyphs
        drawFloatingGlyphs(canvas, cx, cy, unit)
    }

    private fun drawControllerBackdrop(canvas: Canvas, cx: Float, cy: Float, span: Float) {
        val bodyPath = Path().apply {
            moveTo(cx - span * 0.82f, cy - span * 0.25f)
            cubicTo(cx - span * 1.10f, cy - span * 0.22f, cx - span * 1.18f, cy + span * 0.45f, cx - span * 0.90f, cy + span * 0.62f)
            cubicTo(cx - span * 0.66f, cy + span * 0.72f, cx - span * 0.45f, cy + span * 0.32f, cx - span * 0.25f, cy + span * 0.32f)
            lineTo(cx + span * 0.25f, cy + span * 0.32f)
            cubicTo(cx + span * 0.45f, cy + span * 0.32f, cx + span * 0.66f, cy + span * 0.72f, cx + span * 0.90f, cy + span * 0.62f)
            cubicTo(cx + span * 1.18f, cy + span * 0.45f, cx + span * 1.10f, cy - span * 0.22f, cx + span * 0.82f, cy - span * 0.25f)
            close()
        }
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            cx, cy - span * 0.3f, cx, cy + span * 0.7f,
            theme.controlTop, theme.chassisFill, Shader.TileMode.CLAMP
        )
        canvas.drawPath(bodyPath, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = span * 0.03f
        paint.color = Color.argb(180, Color.red(theme.chassisRim), Color.green(theme.chassisRim), Color.blue(theme.chassisRim))
        canvas.drawPath(bodyPath, paint)

        // Mini sticks & face dots on backdrop
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(115, 10, 18, 32)
        canvas.drawCircle(cx - span * 0.64f, cy + span * 0.08f, span * 0.16f, paint)
        canvas.drawCircle(cx + span * 0.64f, cy + span * 0.08f, span * 0.16f, paint)
        paint.color = theme.accent
        canvas.drawCircle(cx - span * 0.64f, cy + span * 0.08f, span * 0.07f, paint)
        paint.color = theme.secondaryAccent
        canvas.drawCircle(cx + span * 0.64f, cy + span * 0.08f, span * 0.07f, paint)
    }

    private fun drawDuckMascot(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        // Headset band
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.14f
        paint.color = Color.rgb(42, 58, 88)
        canvas.drawArc(RectF(cx - r * 0.88f, cy - r * 0.96f, cx + r * 0.88f, cy + r * 0.56f), 192f, 156f, false, paint)

        paint.strokeWidth = r * 0.05f
        paint.color = theme.accent
        canvas.drawArc(RectF(cx - r * 0.88f, cy - r * 0.96f, cx + r * 0.88f, cy + r * 0.56f), 205f, 130f, false, paint)

        // Head circle with warm yellow gradient
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            cx - r, cy - r, cx + r, cy + r,
            Color.rgb(255, 240, 144), Color.rgb(245, 174, 48), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * 0.78f, paint)
        paint.shader = null

        // Cute head tuft
        val tuft = Path().apply {
            moveTo(cx - r * 0.12f, cy - r * 0.74f)
            quadTo(cx - r * 0.02f, cy - r * 1.06f, cx + r * 0.14f, cy - r * 0.88f)
            quadTo(cx + r * 0.24f, cy - r * 0.98f, cx + r * 0.22f, cy - r * 0.74f)
            close()
        }
        paint.color = Color.rgb(255, 226, 102)
        canvas.drawPath(tuft, paint)

        // Head outline
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.06f
        paint.color = Color.rgb(28, 38, 58)
        canvas.drawCircle(cx, cy, r * 0.78f, paint)

        // Headset earcups
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(34, 48, 74)
        canvas.drawRoundRect(RectF(cx - r * 0.96f, cy - r * 0.25f, cx - r * 0.68f, cy + r * 0.26f), r * 0.14f, r * 0.14f, paint)
        canvas.drawRoundRect(RectF(cx + r * 0.68f, cy - r * 0.25f, cx + r * 0.96f, cy + r * 0.26f), r * 0.14f, r * 0.14f, paint)
        paint.color = theme.accent
        canvas.drawRoundRect(RectF(cx - r * 0.87f, cy - r * 0.12f, cx - r * 0.77f, cy + r * 0.13f), r * 0.05f, r * 0.05f, paint)
        canvas.drawRoundRect(RectF(cx + r * 0.77f, cy - r * 0.12f, cx + r * 0.87f, cy + r * 0.13f), r * 0.05f, r * 0.05f, paint)

        // Rosy cheeks
        paint.color = Color.argb(95, 255, 118, 108)
        canvas.drawCircle(cx - r * 0.42f, cy + r * 0.08f, r * 0.12f, paint)
        canvas.drawCircle(cx + r * 0.42f, cy + r * 0.08f, r * 0.12f, paint)

        // Glossy eyes
        paint.color = Color.rgb(26, 35, 54)
        canvas.drawCircle(cx - r * 0.25f, cy - r * 0.16f, r * 0.105f, paint)
        canvas.drawCircle(cx + r * 0.25f, cy - r * 0.16f, r * 0.105f, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(cx - r * 0.22f, cy - r * 0.19f, r * 0.038f, paint)
        canvas.drawCircle(cx + r * 0.28f, cy - r * 0.19f, r * 0.038f, paint)

        // Orange duck beak
        paint.shader = LinearGradient(
            cx, cy - r * 0.02f, cx, cy + r * 0.34f,
            Color.rgb(255, 162, 74), Color.rgb(235, 96, 52), Shader.TileMode.CLAMP
        )
        val beakRect = RectF(cx - r * 0.28f, cy - r * 0.02f, cx + r * 0.28f, cy + r * 0.30f)
        canvas.drawRoundRect(beakRect, r * 0.16f, r * 0.16f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.045f
        paint.color = Color.rgb(28, 38, 58)
        canvas.drawRoundRect(beakRect, r * 0.16f, r * 0.16f, paint)
    }

    private fun drawFloatingGlyphs(canvas: Canvas, cx: Float, cy: Float, unit: Float) {
        val drift = sin(phase * Math.PI * 2.0 + 1.0).toFloat() * (unit * 0.06f)
        val badges = listOf(
            Triple("×", Color.rgb(92, 168, 245), Pair(cx - unit * 1.45f, cy - unit * 0.42f + drift)),
            Triple("△", Color.rgb(94, 212, 158), Pair(cx - unit * 1.18f, cy - unit * 0.92f - drift)),
            Triple("○", Color.rgb(232, 102, 118), Pair(cx + unit * 1.45f, cy - unit * 0.42f - drift)),
            Triple("□", Color.rgb(218, 144, 240), Pair(cx + unit * 1.18f, cy - unit * 0.92f + drift))
        )
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        for ((sym, col, pos) in badges) {
            val bx = pos.first
            val by = pos.second
            val br = unit * 0.18f
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(170, 16, 26, 46)
            canvas.drawCircle(bx, by, br, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.5f
            paint.color = col
            canvas.drawCircle(bx, by, br, paint)
            paint.style = Paint.Style.FILL
            paint.color = col
            paint.textSize = br * 1.1f
            canvas.drawText(sym, bx, by + br * 0.38f, paint)
        }
    }
}

/**
 * Live interactive stick deadzone + response curve diagram inside Controls Settings.
 */
class StickCurvePreviewView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
    }

    private var deadzone = 0.04f
    private var outerThreshold = 0.96f
    private var sensitivity = 1.0f
    private var curve = StickCurve.LINEAR
    private var gate = StickGate.CIRCLE
    private var theme = ControllerTheme.MIDNIGHT_DUCK

    fun configure(
        deadzone: Float,
        outerThreshold: Float,
        sensitivity: Float,
        curve: StickCurve,
        gate: StickGate,
        theme: ControllerTheme
    ) {
        this.deadzone = deadzone
        this.outerThreshold = outerThreshold
        this.sensitivity = sensitivity
        this.curve = curve
        this.gate = gate
        this.theme = theme
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(10, 18, 32)
        canvas.drawRoundRect(RectF(0f, 0f, w, h), 24f, 24f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.argb(90, Color.red(theme.chassisRim), Color.green(theme.chassisRim), Color.blue(theme.chassisRim))
        canvas.drawRoundRect(RectF(1f, 1f, w - 1f, h - 1f), 24f, 24f, paint)

        // Left: Stick Gate + Inner/Outer Deadzone Ring
        val ringCx = w * 0.25f
        val ringCy = h * 0.53f
        val radius = min(w * 0.17f, h * 0.35f)

        if (gate == StickGate.OCTAGON) {
            val oct = Path()
            for (i in 0 until 8) {
                val angle = Math.toRadians(i * 45.0 + 22.5)
                val px = ringCx + (cos(angle) * radius * 1.06f).toFloat()
                val py = ringCy + (sin(angle) * radius * 1.06f).toFloat()
                if (i == 0) oct.moveTo(px, py) else oct.lineTo(px, py)
            }
            oct.close()
            paint.style = Paint.Style.FILL
            paint.color = theme.chassisFill
            canvas.drawPath(oct, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.5f
            paint.color = theme.accent
            canvas.drawPath(oct, paint)
        } else {
            paint.style = Paint.Style.FILL
            paint.color = theme.chassisFill
            canvas.drawCircle(ringCx, ringCy, radius, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.5f
            paint.color = theme.accent
            canvas.drawCircle(ringCx, ringCy, radius, paint)
        }

        // Outer threshold ring
        dashPaint.strokeWidth = 2f
        dashPaint.color = theme.secondaryAccent
        canvas.drawCircle(ringCx, ringCy, radius * outerThreshold, dashPaint)

        // Inner deadzone shaded ring
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(95, 255, 118, 92)
        canvas.drawCircle(ringCx, ringCy, radius * deadzone.coerceAtLeast(0.03f), paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.rgb(255, 138, 108)
        canvas.drawCircle(ringCx, ringCy, radius * deadzone.coerceAtLeast(0.03f), paint)

        // Crosshairs
        paint.strokeWidth = 1.2f
        paint.color = Color.argb(90, 170, 190, 220)
        canvas.drawLine(ringCx - radius * 0.85f, ringCy, ringCx + radius * 0.85f, ringCy, paint)
        canvas.drawLine(ringCx, ringCy - radius * 0.85f, ringCx, ringCy + radius * 0.85f, paint)

        // Right: Input -> Output Response Curve Plot
        val gx = w * 0.50f
        val gy = h * 0.19f
        val gw = w * 0.43f
        val gh = h * 0.65f
        val graphRect = RectF(gx, gy, gx + gw, gy + gh)

        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(15, 26, 46)
        canvas.drawRoundRect(graphRect, 12f, 12f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f
        paint.color = Color.argb(85, 150, 175, 210)
        canvas.drawRoundRect(graphRect, 12f, 12f, paint)

        // Diagonal 1:1 reference line
        dashPaint.color = Color.argb(75, 170, 190, 220)
        canvas.drawLine(gx, gy + gh, gx + gw, gy, dashPaint)

        // Deadzone vertical band
        if (deadzone > 0.01f) {
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(55, 255, 118, 92)
            canvas.drawRect(gx, gy, gx + gw * deadzone, gy + gh, paint)
        }

        // Response curve path
        val curvePath = Path()
        val steps = 50
        for (i in 0..steps) {
            val raw = i / steps.toFloat()
            val out = evalStickCurve(raw)
            val px = gx + raw * gw
            val py = gy + gh - out * gh
            if (i == 0) curvePath.moveTo(px, py) else curvePath.lineTo(px, py)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4.5f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = theme.accent
        canvas.drawPath(curvePath, paint)

        // Labels
        paint.style = Paint.Style.FILL
        paint.textSize = min(h * 0.095f, 24f)
        paint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        paint.textAlign = Paint.Align.CENTER
        paint.color = theme.muted
        canvas.drawText("GATE & DEADZONE", ringCx, h * 0.13f, paint)
        canvas.drawText("RESPONSE CURVE", gx + gw * 0.5f, h * 0.13f, paint)
        canvas.drawText("${curve.label} • ${String.format(java.util.Locale.US, "%.2fx", sensitivity)}", gx + gw * 0.5f, h * 0.94f, paint)
    }

    private fun evalStickCurve(raw: Float): Float {
        if (raw <= deadzone) return 0f
        val span = (outerThreshold - deadzone).coerceAtLeast(0.05f)
        var norm = ((raw - deadzone) / span).coerceIn(0f, 1f)
        norm = when (curve) {
            StickCurve.LINEAR -> norm
            StickCurve.SMOOTH -> norm * norm
            StickCurve.AGGRESSIVE -> sqrt(norm)
            StickCurve.S_CURVE -> norm * norm * (3f - 2f * norm)
        }
        return (norm * sensitivity).coerceIn(0f, 1f)
    }
}

/**
 * Illustrated theme swatch preview card inside Controls Settings.
 */
class ThemeSwatchView(context: Context, val controllerTheme: ControllerTheme) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var selected = false

    fun setSelectedState(isSelected: Boolean) {
        selected = isSelected
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, 0f, w, h, controllerTheme.bgTop, controllerTheme.bgBottom, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(RectF(2f, 2f, w - 2f, h - 2f), 18f, 18f, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (selected) 5f else 2f
        paint.color = if (selected) controllerTheme.accent else controllerTheme.chassisRim
        canvas.drawRoundRect(RectF(3f, 3f, w - 3f, h - 3f), 18f, 18f, paint)

        // Mini left stick + right face dots preview
        val cy = h * 0.42f
        paint.style = Paint.Style.FILL
        paint.color = controllerTheme.chassisFill
        canvas.drawCircle(w * 0.30f, cy, h * 0.19f, paint)
        paint.color = controllerTheme.accent
        canvas.drawCircle(w * 0.30f, cy, h * 0.09f, paint)

        paint.color = controllerTheme.secondaryAccent
        canvas.drawCircle(w * 0.72f, cy - h * 0.11f, h * 0.07f, paint)
        paint.color = controllerTheme.accent
        canvas.drawCircle(w * 0.72f, cy + h * 0.11f, h * 0.07f, paint)
        paint.color = controllerTheme.controlTop
        canvas.drawCircle(w * 0.62f, cy, h * 0.07f, paint)
        paint.color = controllerTheme.controlTop
        canvas.drawCircle(w * 0.82f, cy, h * 0.07f, paint)

        paint.color = if (selected) controllerTheme.accent else controllerTheme.ink
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = h * 0.17f
        paint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        canvas.drawText(controllerTheme.title, w * 0.5f, h * 0.85f, paint)
    }
}
