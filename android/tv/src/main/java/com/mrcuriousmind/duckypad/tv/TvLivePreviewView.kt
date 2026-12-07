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
 * 10-foot TV Dual-Player USB Controller & OS Kernel Hardware Monitor.
 * Displays Player 1 (Gold) and Player 2 (Sky) analog sticks, triggers, buttons, and live OS InputDevice confirmation.
 */
class TvLivePreviewView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gold = Color.rgb(255, 214, 83)
    private val sky = Color.rgb(96, 206, 255)
    private val green = Color.rgb(114, 230, 164)
    private val ink = Color.rgb(242, 246, 255)
    private val muted = Color.rgb(154, 171, 200)
    private val border = Color.rgb(58, 82, 122)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(12, 21, 39)
        canvas.drawRoundRect(RectF(2f, 2f, w - 2f, h - 2f), 26f, 26f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = if (TvHostState.driverReady) Color.argb(120, 114, 230, 164) else border
        canvas.drawRoundRect(RectF(2f, 2f, w - 2f, h - 2f), 26f, 26f, paint)

        val footerH = 44f
        val contentBottom = h - footerH - 10f

        if (TvHostState.multiPlayerEnabled) {
            val gap = 12f
            val padH = (contentBottom - 14f - gap) / 2f
            drawPadCard(
                canvas,
                RectF(14f, 12f, w - 14f, 12f + padH),
                slot = 1,
                conn = TvHostState.player1,
                snap = TvHostState.getSnapshot(1),
                accent = gold
            )
            drawPadCard(
                canvas,
                RectF(14f, 12f + padH + gap, w - 14f, 12f + padH * 2f + gap),
                slot = 2,
                conn = TvHostState.player2,
                snap = TvHostState.getSnapshot(2),
                accent = sky
            )
        } else {
            drawPadCard(
                canvas,
                RectF(14f, 12f, w - 14f, contentBottom),
                slot = 1,
                conn = TvHostState.player1,
                snap = TvHostState.getSnapshot(1),
                accent = gold
            )
        }

        val barRect = RectF(14f, h - footerH - 4f, w - 14f, h - 10f)
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(8, 15, 29)
        canvas.drawRoundRect(barRect, 12f, 12f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f
        paint.color = if (TvHostState.osRegisteredDevices.isNotEmpty()) green else border
        canvas.drawRoundRect(barRect, 12f, 12f, paint)

        val statusText = TvHostState.lastOsVerifiedEvent
        drawText(
            canvas,
            statusText,
            barRect.left + 14f,
            barRect.centerY() + 5f,
            min(w * 0.019f, 13f),
            if (TvHostState.osRegisteredDevices.isNotEmpty()) green else muted,
            Paint.Align.LEFT
        )
    }

    private fun drawPadCard(
        canvas: Canvas,
        box: RectF,
        slot: Int,
        conn: TvPlayerConnection,
        snap: TvGamepadSnapshot,
        accent: Int
    ) {
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(18, 30, 54)
        canvas.drawRoundRect(box, 20f, 20f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (conn.connected) 2.2f else 1.3f
        paint.color = if (conn.connected) accent else border
        canvas.drawRoundRect(box, 20f, 20f, paint)

        val cw = box.width()
        val ch = box.height()
        val title = if (conn.connected) {
            "PLAYER $slot · USB PAD #$slot · ${conn.label.uppercase()} (${conn.profile.uppercase()})"
        } else {
            "PLAYER $slot · USB PAD #$slot · READY FOR WI-FI PAIR"
        }
        drawText(
            canvas,
            title,
            box.left + 16f,
            box.top + 22f,
            min(cw * 0.022f, 13.5f),
            if (conn.connected) accent else muted,
            Paint.Align.LEFT
        )

        val unit = min(cw / 14f, (ch - 32f) / 6.4f)
        val topBarY = box.top + 32f
        val barH = unit * 0.56f
        val barW = unit * 1.8f

        drawTrigger(canvas, RectF(box.left + cw * 0.04f, topBarY, box.left + cw * 0.04f + barW, topBarY + barH), "L2", snap.l2, accent)
        drawPill(canvas, RectF(box.left + cw * 0.04f + barW + 10f, topBarY, box.left + cw * 0.04f + barW * 2f + 10f, topBarY + barH), "L1", snap.l1, accent)

        drawTrigger(canvas, RectF(box.right - cw * 0.04f - barW, topBarY, box.right - cw * 0.04f, topBarY + barH), "R2", snap.r2, accent)
        drawPill(canvas, RectF(box.right - cw * 0.04f - barW * 2f - 10f, topBarY, box.right - cw * 0.04f - barW - 10f, topBarY + barH), "R1", snap.r1, accent)

        val midY = box.top + 24f + (ch - 24f) * 0.56f
        val stickR = unit * 1.12f
        drawStick(canvas, box.left + cw * 0.14f, midY, stickR, "LS", snap.leftX, snap.leftY, snap.l3, accent)

        val dpadCell = unit * 0.68f
        val dpadCx = box.left + cw * 0.34f
        drawPill(canvas, RectF(dpadCx - dpadCell / 2f, midY - dpadCell * 1.45f, dpadCx + dpadCell / 2f, midY - dpadCell * 0.45f), "▲", snap.dpadUp, accent)
        drawPill(canvas, RectF(dpadCx - dpadCell / 2f, midY + dpadCell * 0.45f, dpadCx + dpadCell / 2f, midY + dpadCell * 1.45f), "▼", snap.dpadDown, accent)
        drawPill(canvas, RectF(dpadCx - dpadCell * 1.45f, midY - dpadCell / 2f, dpadCx - dpadCell * 0.45f, midY + dpadCell / 2f), "◀", snap.dpadLeft, accent)
        drawPill(canvas, RectF(dpadCx + dpadCell * 0.45f, midY - dpadCell / 2f, dpadCx + dpadCell * 1.45f, midY + dpadCell / 2f), "▶", snap.dpadRight, accent)

        val utilW = unit * 1.28f
        val utilH = unit * 0.54f
        val utilY = box.bottom - utilH - 12f
        drawPill(canvas, RectF(box.centerX() - utilW - 6f, utilY, box.centerX() - 6f, utilY + utilH), "SEL", snap.select, accent)
        drawPill(canvas, RectF(box.centerX() + 6f, utilY, box.centerX() + utilW + 6f, utilY + utilH), "START", snap.start, accent)

        drawStick(canvas, box.left + cw * 0.65f, midY, stickR, "RS", snap.rightX, snap.rightY, snap.r3, accent)

        val faceCx = box.left + cw * 0.85f
        val faceOffset = unit * 0.9f
        val faceR = unit * 0.42f
        val labels = when (conn.profile) {
            "duckstation" -> mapOf("a" to "×", "b" to "○", "x" to "□", "y" to "△")
            "nintendo" -> mapOf("a" to "B", "b" to "A", "x" to "Y", "y" to "X")
            else -> mapOf("a" to "A", "b" to "B", "x" to "X", "y" to "Y")
        }
        drawFace(canvas, faceCx, midY - faceOffset, faceR, labels["y"]!!, Color.rgb(218, 179, 67), snap.y)
        drawFace(canvas, faceCx - faceOffset, midY, faceR, labels["x"]!!, Color.rgb(83, 139, 208), snap.x)
        drawFace(canvas, faceCx + faceOffset, midY, faceR, labels["b"]!!, Color.rgb(192, 81, 96), snap.b)
        drawFace(canvas, faceCx, midY + faceOffset, faceR, labels["a"]!!, Color.rgb(68, 166, 128), snap.a)
    }

    private fun drawTrigger(canvas: Canvas, rect: RectF, label: String, pressure: Float, accent: Int) {
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(28, 43, 69)
        canvas.drawRoundRect(rect, 9f, 9f, paint)
        if (pressure > 0.02f) {
            paint.color = accent
            canvas.drawRoundRect(
                RectF(rect.left, rect.top, rect.left + rect.width() * pressure.coerceIn(0f, 1f), rect.bottom),
                9f, 9f, paint
            )
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.4f
        paint.color = border
        canvas.drawRoundRect(rect, 9f, 9f, paint)
        drawText(
            canvas,
            "$label ${(pressure * 100).toInt()}%",
            rect.centerX(),
            rect.centerY() + 4.5f,
            11.5f,
            if (pressure > 0.55f) Color.rgb(18, 24, 38) else ink,
            Paint.Align.CENTER
        )
    }

    private fun drawPill(canvas: Canvas, rect: RectF, label: String, active: Boolean, accent: Int) {
        paint.style = Paint.Style.FILL
        paint.color = if (active) accent else Color.rgb(28, 43, 69)
        canvas.drawRoundRect(rect, 9f, 9f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.4f
        paint.color = if (active) accent else border
        canvas.drawRoundRect(rect, 9f, 9f, paint)
        drawText(
            canvas,
            label,
            rect.centerX(),
            rect.centerY() + 4.5f,
            11.5f,
            if (active) Color.rgb(18, 24, 38) else ink,
            Paint.Align.CENTER
        )
    }

    private fun drawStick(canvas: Canvas, cx: Float, cy: Float, r: Float, label: String, x: Float, y: Float, clicked: Boolean, accent: Int) {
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
        paint.color = if (clicked) green else accent
        canvas.drawCircle(kx, ky, r * 0.36f, paint)
        drawText(canvas, label, cx, cy + r + 15f, 10.5f, muted, Paint.Align.CENTER)
    }

    private fun drawFace(canvas: Canvas, cx: Float, cy: Float, r: Float, label: String, color: Int, pressed: Boolean) {
        paint.style = Paint.Style.FILL
        paint.color = if (pressed) color else Color.argb(60, Color.red(color), Color.green(color), Color.blue(color))
        canvas.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (pressed) 3f else 1.7f
        paint.color = color
        canvas.drawCircle(cx, cy, r, paint)
        drawText(
            canvas,
            label,
            cx,
            cy + r * 0.34f,
            r * 0.85f,
            if (pressed) Color.rgb(18, 24, 36) else ink,
            Paint.Align.CENTER
        )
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
