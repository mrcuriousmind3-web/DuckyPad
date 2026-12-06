package com.mrcuriousmind.duckypad.tv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.min

/**
 * 10-foot TV live controller preview so users can verify Wi-Fi input immediately on the TV screen.
 */
class TvLivePreviewView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val yellow = Color.rgb(255, 214, 83)
    private val green = Color.rgb(114, 230, 164)
    private val ink = Color.rgb(242, 246, 255)
    private val muted = Color.rgb(154, 171, 200)
    private val border = Color.rgb(55, 76, 110)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val snap = TvHostState.getSnapshot()
        val profile = TvHostState.activeProfile

        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(16, 26, 44)
        canvas.drawRoundRect(RectF(2f, 2f, w - 2f, h - 2f), 28f, 28f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = border
        canvas.drawRoundRect(RectF(2f, 2f, w - 2f, h - 2f), 28f, 28f, paint)

        drawText(canvas, "LIVE CONTROLLER PREVIEW (${profile.uppercase()})", 26f, 34f, min(w * 0.025f, 16f), yellow, Paint.Align.LEFT)

        val unit = min(w / 14f, h / 8f)
        val topBarY = 58f
        val barH = unit * 0.65f
        val barW = unit * 1.9f

        drawTrigger(canvas, RectF(w * 0.06f, topBarY, w * 0.06f + barW, topBarY + barH), "L2", snap.l2)
        drawPill(canvas, RectF(w * 0.06f + barW + 12f, topBarY, w * 0.06f + barW * 2f + 12f, topBarY + barH), "L1", snap.l1)

        drawTrigger(canvas, RectF(w * 0.94f - barW, topBarY, w * 0.94f, topBarY + barH), "R2", snap.r2)
        drawPill(canvas, RectF(w * 0.94f - barW * 2f - 12f, topBarY, w * 0.94f - barW - 12f, topBarY + barH), "R1", snap.r1)

        val midY = h * 0.56f
        val stickR = unit * 1.15f
        drawStick(canvas, w * 0.16f, midY, stickR, "L STICK", snap.leftX, snap.leftY, snap.l3)

        val dpadCell = unit * 0.72f
        val dpadCx = w * 0.36f
        drawPill(canvas, RectF(dpadCx - dpadCell / 2f, midY - dpadCell * 1.5f, dpadCx + dpadCell / 2f, midY - dpadCell * 0.5f), "▲", snap.dpadUp)
        drawPill(canvas, RectF(dpadCx - dpadCell / 2f, midY + dpadCell * 0.5f, dpadCx + dpadCell / 2f, midY + dpadCell * 1.5f), "▼", snap.dpadDown)
        drawPill(canvas, RectF(dpadCx - dpadCell * 1.5f, midY - dpadCell / 2f, dpadCx - dpadCell * 0.5f, midY + dpadCell / 2f), "◀", snap.dpadLeft)
        drawPill(canvas, RectF(dpadCx + dpadCell * 0.5f, midY - dpadCell / 2f, dpadCx + dpadCell * 1.5f, midY + dpadCell / 2f), "▶", snap.dpadRight)

        val utilW = unit * 1.45f
        val utilH = unit * 0.62f
        drawPill(canvas, RectF(w * 0.50f - utilW - 8f, h * 0.80f, w * 0.50f - 8f, h * 0.80f + utilH), "SELECT", snap.select)
        drawPill(canvas, RectF(w * 0.50f + 8f, h * 0.80f, w * 0.50f + utilW + 8f, h * 0.80f + utilH), "START", snap.start)

        drawStick(canvas, w * 0.64f, midY, stickR, "R STICK", snap.rightX, snap.rightY, snap.r3)

        val faceCx = w * 0.84f
        val faceOffset = unit * 0.92f
        val faceR = unit * 0.44f
        val labels = when (profile) {
            "duckstation" -> mapOf("a" to "×", "b" to "○", "x" to "□", "y" to "△")
            "nintendo" -> mapOf("a" to "B", "b" to "A", "x" to "Y", "y" to "X")
            else -> mapOf("a" to "A", "b" to "B", "x" to "X", "y" to "Y")
        }
        drawFace(canvas, faceCx, midY - faceOffset, faceR, labels["y"]!!, Color.rgb(218, 179, 67), snap.y)
        drawFace(canvas, faceCx - faceOffset, midY, faceR, labels["x"]!!, Color.rgb(83, 139, 208), snap.x)
        drawFace(canvas, faceCx + faceOffset, midY, faceR, labels["b"]!!, Color.rgb(192, 81, 96), snap.b)
        drawFace(canvas, faceCx, midY + faceOffset, faceR, labels["a"]!!, Color.rgb(68, 166, 128), snap.a)
    }

    private fun drawTrigger(canvas: Canvas, rect: RectF, label: String, pressure: Float) {
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(28, 43, 69)
        canvas.drawRoundRect(rect, 10f, 10f, paint)
        if (pressure > 0.02f) {
            paint.color = yellow
            canvas.drawRoundRect(
                RectF(rect.left, rect.top, rect.left + rect.width() * pressure.coerceIn(0f, 1f), rect.bottom),
                10f, 10f, paint
            )
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f
        paint.color = border
        canvas.drawRoundRect(rect, 10f, 10f, paint)
        drawText(canvas, "$label ${(pressure * 100).toInt()}%", rect.centerX(), rect.centerY() + 6f, 14f,
            if (pressure > 0.55f) Color.rgb(22, 28, 42) else ink, Paint.Align.CENTER)
    }

    private fun drawPill(canvas: Canvas, rect: RectF, label: String, active: Boolean) {
        paint.style = Paint.Style.FILL
        paint.color = if (active) yellow else Color.rgb(28, 43, 69)
        canvas.drawRoundRect(rect, 10f, 10f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f
        paint.color = if (active) yellow else border
        canvas.drawRoundRect(rect, 10f, 10f, paint)
        drawText(canvas, label, rect.centerX(), rect.centerY() + 6f, 14f,
            if (active) Color.rgb(22, 28, 42) else ink, Paint.Align.CENTER)
    }

    private fun drawStick(canvas: Canvas, cx: Float, cy: Float, r: Float, label: String, x: Float, y: Float, clicked: Boolean) {
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(25, 39, 63)
        canvas.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (clicked) 3f else 1.5f
        paint.color = if (clicked) green else border
        canvas.drawCircle(cx, cy, r, paint)

        val kx = cx + x * r * 0.62f
        val ky = cy - y * r * 0.62f
        paint.style = Paint.Style.FILL
        paint.color = if (clicked) green else yellow
        canvas.drawCircle(kx, ky, r * 0.36f, paint)
        drawText(canvas, label, cx, cy + r + 20f, 12f, muted, Paint.Align.CENTER)
    }

    private fun drawFace(canvas: Canvas, cx: Float, cy: Float, r: Float, label: String, color: Int, pressed: Boolean) {
        paint.style = Paint.Style.FILL
        paint.color = if (pressed) color else Color.argb(60, Color.red(color), Color.green(color), Color.blue(color))
        canvas.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (pressed) 3f else 1.8f
        paint.color = color
        canvas.drawCircle(cx, cy, r, paint)
        drawText(canvas, label, cx, cy + r * 0.34f, r * 0.85f,
            if (pressed) Color.rgb(18, 24, 36) else ink, Paint.Align.CENTER)
    }

    private fun drawText(canvas: Canvas, value: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align) {
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.textSize = size
        paint.textAlign = align
        paint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        canvas.drawText(value, x, y, paint)
    }
}
