package com.mrcuriousmind.duckypad

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import org.json.JSONObject
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Fully native, canvas-rendered gamepad. No WebView, browser controls or page layout.
 * All geometry is recalculated from the current landscape viewport and all controls
 * use Android pointer IDs so multiple fingers can operate controls simultaneously.
 */
class NativeGamepadView(
    context: Context,
    private val connectionMode: String,
    private val sendMessage: (JSONObject) -> Unit,
    private val sendProfile: (String) -> Unit,
    private val disconnect: () -> Unit
) : View(context) {
    private data class ButtonTarget(val name: String, val rect: RectF, val label: String)
    private data class StickTarget(val name: String, val cx: Float, val cy: Float, val radius: Float)
    private data class PointValue(var x: Float = 0f, var y: Float = 0f)

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val buttons = mutableListOf<ButtonTarget>()
    private val sticks = mutableMapOf<String, StickTarget>()
    private val pointerTargets = mutableMapOf<Int, String>()
    private val stickValues = mutableMapOf("left" to PointValue(), "right" to PointValue())

    private var profile = "pc"
    private var connected = true
    private var networkRtt = "NET —"
    private var widthDp = 0f
    private var heightDp = 0f
    private var profilePcRect = RectF()
    private var profilePsRect = RectF()
    private var exitRect = RectF()
    private val activeButtons = mutableSetOf<String>()

    private val bg = Color.rgb(9, 15, 27)
    private val panel = Color.rgb(17, 28, 47)
    private val border = Color.rgb(48, 65, 92)
    private val ink = Color.rgb(244, 247, 255)
    private val muted = Color.rgb(151, 169, 198)
    private val yellow = Color.rgb(255, 214, 83)

    init {
        isFocusable = true
        isClickable = true
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
    }

    fun setProfile(value: String) {
        profile = if (value == "duckstation") "duckstation" else "pc"
        invalidate()
    }

    fun setConnectionState(active: Boolean, label: String) {
        connected = active
        invalidate()
    }

    fun setNetworkRtt(milliseconds: Long) {
        networkRtt = "NET ${milliseconds}ms"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val save = canvas.save()
        canvas.scale(density, density)
        widthDp = width / density
        heightDp = height / density
        buttons.clear()
        sticks.clear()

        canvas.drawColor(bg)
        drawBackgroundGlow(canvas)
        drawTopBar(canvas)
        drawShoulders(canvas)

        val top = 98f
        val bottom = heightDp - 61f
        val gap = 12f
        val outer = 14f
        val half = (widthDp - outer * 2f - gap) / 2f
        val panelHeight = max(130f, bottom - top)
        val left = RectF(outer, top, outer + half, top + panelHeight)
        val right = RectF(outer + half + gap, top, widthDp - outer, top + panelHeight)

        drawPanel(canvas, left)
        drawPanel(canvas, right)
        drawLeftControls(canvas, left)
        drawRightControls(canvas, right)
        drawBottomControls(canvas)
        canvas.restoreToCount(save)
    }

    private fun drawBackgroundGlow(canvas: Canvas) {
        paint.shader = LinearGradient(
            0f, 0f, widthDp, heightDp,
            intArrayOf(Color.rgb(24, 39, 65), bg, Color.rgb(10, 19, 34)),
            null, Shader.TileMode.CLAMP
        )
        paint.style = Paint.Style.FILL
        canvas.drawRect(0f, 0f, widthDp, heightDp, paint)
        paint.shader = null
    }

    private fun drawTopBar(canvas: Canvas) {
        // Small duck mark, drawn natively rather than depending on an image or web asset.
        paint.color = yellow
        paint.style = Paint.Style.FILL
        canvas.drawCircle(24f, 23f, 11f, paint)
        paint.color = Color.rgb(255, 145, 61)
        val beak = android.graphics.Path().apply {
            moveTo(31f, 22f); lineTo(39f, 25f); lineTo(31f, 28f); close()
        }
        canvas.drawPath(beak, paint)
        drawText(canvas, "DUCKYPAD", 49f, 27f, 15f, ink, true, Paint.Align.LEFT)

        val chipY = 7f
        val chipH = 30f
        val rightEdge = widthDp - 13f
        exitRect = RectF(rightEdge - 58f, chipY, rightEdge, chipY + chipH)
        drawChip(canvas, exitRect, "EXIT", false, Color.rgb(47, 60, 82))
        val netW = 86f
        val netRect = RectF(exitRect.left - netW - 7f, chipY, exitRect.left - 7f, chipY + chipH)
        drawChip(canvas, netRect, networkRtt, false, Color.rgb(21, 39, 54))
        val modeW = 54f
        val modeRect = RectF(netRect.left - modeW - 7f, chipY, netRect.left - 7f, chipY + chipH)
        drawChip(canvas, modeRect, if (connectionMode == "usb") "USB" else "WI-FI", false,
            if (connectionMode == "usb") Color.rgb(38, 73, 84) else Color.rgb(36, 57, 79))
        val psW = 64f
        profilePsRect = RectF(modeRect.left - psW - 7f, chipY, modeRect.left - 7f, chipY + chipH)
        profilePcRect = RectF(profilePsRect.left - psW - 5f, chipY, profilePsRect.left - 5f, chipY + chipH)
        drawChip(canvas, profilePcRect, "PC", profile == "pc", Color.rgb(37, 53, 77))
        drawChip(canvas, profilePsRect, "PS1", profile == "duckstation", Color.rgb(37, 53, 77))
    }

    private fun drawShoulders(canvas: Canvas) {
        val y = 48f
        val h = 40f
        val gap = 7f
        val leftStart = 14f
        val rightEnd = widthDp - 14f
        val buttonW = min(112f, (widthDp * .19f - gap) / 2f)
        drawButton(canvas, "l2", "L2", "LEFT TRIGGER", RectF(leftStart, y, leftStart + buttonW, y + h))
        drawButton(canvas, "l1", "L1", "LEFT BUMPER", RectF(leftStart + buttonW + gap, y, leftStart + buttonW * 2f + gap, y + h))
        drawButton(canvas, "r1", "R1", "RIGHT BUMPER", RectF(rightEnd - buttonW * 2f - gap, y, rightEnd - buttonW - gap, y + h))
        drawButton(canvas, "r2", "R2", "RIGHT TRIGGER", RectF(rightEnd - buttonW, y, rightEnd, y + h))
    }

    private fun drawPanel(canvas: Canvas, rect: RectF) {
        paint.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(Color.rgb(20, 34, 57), Color.rgb(12, 23, 40)), null, Shader.TileMode.CLAMP)
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(rect, 17f, 17f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = border
        canvas.drawRoundRect(rect, 17f, 17f, paint)
        paint.style = Paint.Style.FILL
        drawText(canvas, if (rect.left < widthDp / 2f) "MOVE" else "ACTION",
            rect.left + 15f, rect.top + 20f, 9f, muted, true, Paint.Align.LEFT)
        drawText(canvas, if (rect.left < widthDp / 2f) "LEFT SIDE" else "RIGHT SIDE",
            rect.right - 15f, rect.top + 20f, 9f, muted, true, Paint.Align.RIGHT)
    }

    private fun drawLeftControls(canvas: Canvas, panelRect: RectF) {
        val availableH = panelRect.height() - 42f
        val centerY = panelRect.top + 42f + availableH * .54f
        val dpadSize = min(116f, availableH * .72f).coerceAtLeast(86f)
        val dpadCell = dpadSize / 3f
        val dpadCx = panelRect.left + panelRect.width() * .25f
        val dpadCy = centerY
        drawText(canvas, "D-PAD", dpadCx, dpadCy - dpadSize * .60f, 9f, muted, true, Paint.Align.CENTER)
        val positions = listOf(
            Triple("dpadUp", "▲", 1 to 0),
            Triple("dpadLeft", "◀", 0 to 1),
            Triple("dpadRight", "▶", 2 to 1),
            Triple("dpadDown", "▼", 1 to 2)
        )
        for ((name, label, cell) in positions) {
            val col = cell.first
            val row = cell.second
            val rect = RectF(
                dpadCx - dpadSize / 2f + col * dpadCell + 2f,
                dpadCy - dpadSize / 2f + row * dpadCell + 2f,
                dpadCx - dpadSize / 2f + (col + 1) * dpadCell - 2f,
                dpadCy - dpadSize / 2f + (row + 1) * dpadCell - 2f
            )
            drawButton(canvas, name, label, "", rect, compact = true)
        }
        paint.color = Color.rgb(29, 44, 68)
        canvas.drawRoundRect(
            RectF(dpadCx - dpadCell / 2f + 2f, dpadCy - dpadCell / 2f + 2f,
                dpadCx + dpadCell / 2f - 2f, dpadCy + dpadCell / 2f - 2f),
            8f, 8f, paint
        )
        drawText(canvas, "DP", dpadCx, dpadCy + 4f, 10f, muted, true, Paint.Align.CENTER)

        val stickCx = panelRect.left + panelRect.width() * .75f
        val stickRadius = min(68f, availableH * .37f).coerceAtLeast(48f)
        drawStick(canvas, "left", stickCx, centerY, stickRadius)
        drawText(canvas, "LEFT STICK", stickCx, centerY + stickRadius + 17f, 9f, muted, true, Paint.Align.CENTER)
        drawSmallPill(canvas, "L3", "l3", RectF(stickCx - 30f, centerY + stickRadius + 23f, stickCx + 30f, centerY + stickRadius + 47f))
    }

    private fun drawRightControls(canvas: Canvas, panelRect: RectF) {
        val availableH = panelRect.height() - 42f
        val centerY = panelRect.top + 42f + availableH * .53f
        val stickCx = panelRect.left + panelRect.width() * .25f
        val stickRadius = min(61f, availableH * .34f).coerceAtLeast(45f)
        drawStick(canvas, "right", stickCx, centerY, stickRadius)
        drawText(canvas, "RIGHT STICK", stickCx, centerY + stickRadius + 17f, 9f, muted, true, Paint.Align.CENTER)
        drawSmallPill(canvas, "R3", "r3", RectF(stickCx - 30f, centerY + stickRadius + 23f, stickCx + 30f, centerY + stickRadius + 47f))

        val faceCx = panelRect.left + panelRect.width() * .75f
        val faceCy = centerY
        val radius = min(24f, availableH * .14f).coerceAtLeast(18f)
        drawFace(canvas, "y", if (profile == "duckstation") "△" else "Y", faceCx, faceCy - radius * 1.95f, radius, Color.rgb(218, 179, 67))
        drawFace(canvas, "x", if (profile == "duckstation") "□" else "X", faceCx - radius * 1.95f, faceCy, radius, Color.rgb(83, 139, 208))
        drawFace(canvas, "b", if (profile == "duckstation") "○" else "B", faceCx + radius * 1.95f, faceCy, radius, Color.rgb(192, 81, 96))
        drawFace(canvas, "a", if (profile == "duckstation") "×" else "A", faceCx, faceCy + radius * 1.95f, radius, Color.rgb(68, 166, 128))
    }

    private fun drawBottomControls(canvas: Canvas) {
        val center = widthDp / 2f
        val y = heightDp - 38f
        val buttonW = min(112f, widthDp * .14f)
        drawButton(canvas, "select", "SELECT", "", RectF(center - buttonW - 8f, y - 16f, center - 8f, y + 16f), compact = true)
        drawButton(canvas, "start", "START", "", RectF(center + 8f, y - 16f, center + buttonW + 8f, y + 16f), compact = true)
    }

    private fun drawStick(canvas: Canvas, name: String, cx: Float, cy: Float, radius: Float) {
        sticks[name] = StickTarget(name, cx, cy, radius)
        paint.color = Color.rgb(31, 48, 75)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = Color.rgb(74, 94, 127)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.color = Color.rgb(72, 91, 121)
        canvas.drawLine(cx - radius * .72f, cy, cx + radius * .72f, cy, paint)
        canvas.drawLine(cx, cy - radius * .72f, cx, cy + radius * .72f, paint)
        paint.style = Paint.Style.FILL
        val value = stickValues[name] ?: PointValue()
        val knobCx = cx + value.x * radius * .62f
        val knobCy = cy - value.y * radius * .62f
        paint.shader = LinearGradient(knobCx - radius, knobCy - radius, knobCx + radius, knobCy + radius,
            Color.rgb(255, 235, 153), yellow, Shader.TileMode.CLAMP)
        canvas.drawCircle(knobCx, knobCy, radius * .42f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = Color.rgb(255, 240, 184)
        canvas.drawCircle(knobCx, knobCy, radius * .42f, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawFace(canvas: Canvas, control: String, label: String, cx: Float, cy: Float, radius: Float, color: Int) {
        val pressed = activeButtons.contains(control)
        paint.color = Color.rgb(6, 13, 24)
        canvas.drawCircle(cx, cy + 3f, radius + 1f, paint)
        paint.shader = LinearGradient(cx - radius, cy - radius, cx + radius, cy + radius,
            if (pressed) intArrayOf(Color.WHITE, color) else intArrayOf(color, darken(color)), null, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = Color.argb(90, 255, 255, 255)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.style = Paint.Style.FILL
        drawText(canvas, label, cx, cy + radius * .36f, radius * 1.05f, if (control == "y") Color.rgb(35, 42, 57) else Color.WHITE, true, Paint.Align.CENTER)
        buttons.add(ButtonTarget(control, RectF(cx - radius * 1.25f, cy - radius * 1.25f, cx + radius * 1.25f, cy + radius * 1.25f), label))
    }

    private fun drawSmallPill(canvas: Canvas, label: String, control: String, rect: RectF) {
        drawButton(canvas, control, label, "CLICK", rect, compact = true)
    }

    private fun drawButton(
        canvas: Canvas,
        control: String,
        label: String,
        subtitle: String,
        rect: RectF,
        compact: Boolean = false
    ) {
        val pressed = activeButtons.contains(control)
        paint.shader = LinearGradient(rect.left, rect.top, rect.left, rect.bottom,
            if (pressed) intArrayOf(Color.rgb(78, 105, 148), Color.rgb(45, 66, 98))
            else intArrayOf(Color.rgb(48, 70, 105), Color.rgb(25, 42, 68)), null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, if (compact) 9f else 12f, if (compact) 9f else 12f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = border
        canvas.drawRoundRect(rect, if (compact) 9f else 12f, if (compact) 9f else 12f, paint)
        paint.style = Paint.Style.FILL
        val middleY = if (subtitle.isBlank()) rect.centerY() + 4f else rect.centerY() - 3f
        drawText(canvas, label, rect.centerX(), middleY, if (compact) 10f else 13f, ink, true, Paint.Align.CENTER)
        if (subtitle.isNotBlank()) {
            drawText(canvas, subtitle, rect.centerX(), rect.centerY() + 12f, 6.5f, muted, true, Paint.Align.CENTER)
        }
        buttons.add(ButtonTarget(control, rect, label))
    }

    private fun drawChip(canvas: Canvas, rect: RectF, label: String, selected: Boolean, fill: Int) {
        paint.color = if (selected) yellow else fill
        canvas.drawRoundRect(rect, 9f, 9f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = if (selected) yellow else border
        canvas.drawRoundRect(rect, 9f, 9f, paint)
        paint.style = Paint.Style.FILL
        drawText(canvas, label, rect.centerX(), rect.centerY() + 3.5f, 8f,
            if (selected) Color.rgb(28, 36, 51) else ink, true, Paint.Align.CENTER)
    }

    private fun drawText(canvas: Canvas, value: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean, align: Paint.Align) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.textSize = size
        paint.textAlign = align
        paint.typeface = if (bold) Typeface.create("sans-serif", Typeface.BOLD) else Typeface.create("sans-serif", Typeface.NORMAL)
        canvas.drawText(value, x, y, paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val index = event.actionIndex
                handleDown(event.getPointerId(index), event.xAt(index), event.yAt(index))
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                for (index in 0 until event.pointerCount) {
                    val id = event.getPointerId(index)
                    val target = pointerTargets[id] ?: continue
                    if (target == "leftStick" || target == "rightStick") {
                        updateStick(target, event.xAt(index), event.yAt(index))
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                releasePointer(event.getPointerId(event.actionIndex))
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                releaseAll()
                return true
            }
        }
        return true
    }

    private fun handleDown(pointerId: Int, xPx: Float, yPx: Float) {
        val x = xPx / density
        val y = yPx / density
        if (profilePcRect.contains(x, y)) {
            setProfile("pc")
            sendProfile("pc")
            return
        }
        if (profilePsRect.contains(x, y)) {
            setProfile("duckstation")
            sendProfile("duckstation")
            return
        }
        if (exitRect.contains(x, y)) {
            disconnect()
            return
        }

        val stick = sticks.values.firstOrNull {
            hypot((x - it.cx).toDouble(), (y - it.cy).toDouble()) <= it.radius * 1.35f
        }
        if (stick != null) {
            pointerTargets[pointerId] = stick.name + "Stick"
            updateStick(stick.name + "Stick", xPx, yPx)
            return
        }

        val button = buttons.lastOrNull { it.rect.contains(x, y) } ?: return
        pointerTargets[pointerId] = button.name
        setButton(button.name, true)
    }

    private fun updateStick(name: String, xPx: Float, yPx: Float) {
        val stickName = if (name == "leftStick") "left" else "right"
        val area = sticks[stickName] ?: return
        var x = (xPx / density - area.cx) / (area.radius * .78f)
        var y = (area.cy - yPx / density) / (area.radius * .78f)
        val magnitude = hypot(x.toDouble(), y.toDouble()).toFloat()
        if (magnitude > 1f) {
            x /= magnitude
            y /= magnitude
        }
        if (kotlin.math.abs(x) < .035f) x = 0f
        if (kotlin.math.abs(y) < .035f) y = 0f
        val old = stickValues[stickName] ?: PointValue()
        if (kotlin.math.abs(old.x - x) < .006f && kotlin.math.abs(old.y - y) < .006f) return
        stickValues[stickName] = PointValue(x, y)
        sendMessage(JSONObject().put("type", "stick").put("stick", stickName).put("x", x.toDouble()).put("y", y.toDouble()))
        invalidate()
    }

    private fun setButton(name: String, down: Boolean) {
        if (down) activeButtons.add(name) else activeButtons.remove(name)
        if (name == "l2" || name == "r2") {
            sendMessage(JSONObject().put("type", "trigger").put("control", name).put("value", if (down) 1 else 0))
        } else {
            sendMessage(JSONObject().put("type", "button").put("control", name).put("down", down))
        }
        invalidate()
    }

    private fun releasePointer(pointerId: Int) {
        val target = pointerTargets.remove(pointerId) ?: return
        when (target) {
            "leftStick" -> resetStick("left")
            "rightStick" -> resetStick("right")
            else -> {
                // Keep a shared control held until the last pointer holding it is lifted.
                if (!pointerTargets.values.contains(target)) setButton(target, false)
            }
        }
    }

    private fun resetStick(name: String) {
        stickValues[name] = PointValue()
        sendMessage(JSONObject().put("type", "stick").put("stick", name).put("x", 0).put("y", 0))
        invalidate()
    }

    fun releaseAll() {
        pointerTargets.values.toSet().forEach { target ->
            when (target) {
                "leftStick" -> resetStick("left")
                "rightStick" -> resetStick("right")
                else -> setButton(target, false)
            }
        }
        pointerTargets.clear()
        activeButtons.clear()
        invalidate()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun MotionEvent.xAt(index: Int): Float = getX(index)
    private fun MotionEvent.yAt(index: Int): Float = getY(index)

    private fun darken(color: Int): Int = Color.rgb(
        (Color.red(color) * .68f).toInt(),
        (Color.green(color) * .68f).toInt(),
        (Color.blue(color) * .68f).toInt()
    )
}
