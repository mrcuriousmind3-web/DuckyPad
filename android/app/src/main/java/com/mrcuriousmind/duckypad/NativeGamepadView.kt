package com.mrcuriousmind.duckypad

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt

/**
 * Fully native, canvas-rendered gamepad with live drag-and-drop placement editor,
 * customizable stick/trigger/D-pad specs, multi-touch pointer tracking, and safe cutouts.
 */
class NativeGamepadView(
    context: Context,
    private val connectionMode: String,
    private val sendMessage: (JSONObject) -> Unit,
    private val sendProfile: (String) -> Unit,
    private val onOpenSpecs: () -> Unit,
    private val onPulseHaptic: (Int) -> Unit,
    private val disconnect: () -> Unit
) : View(context) {

    private data class ButtonTarget(val name: String, val rect: RectF, val label: String)
    private data class StickTarget(val name: String, val cx: Float, val cy: Float, val radius: Float)
    private data class DpadArea(val rect: RectF, val cx: Float, val cy: Float, val halfSize: Float)
    private data class PlaceableHit(val id: String, val rect: RectF)
    private data class PointValue(var x: Float = 0f, var y: Float = 0f)
    private data class DragState(
        val id: String,
        val pointerId: Int,
        val startX: Float,
        val startY: Float,
        val origX: Float,
        val origY: Float
    )

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(6f, 5f), 0f)
    }

    private val buttons = mutableListOf<ButtonTarget>()
    private val sticks = mutableMapOf<String, StickTarget>()
    private var dpadArea: DpadArea? = null
    private val placeableHits = mutableListOf<PlaceableHit>()

    private val pointerTargets = mutableMapOf<Int, String>()
    private val dpadSlidePointers = mutableMapOf<Int, Set<String>>()
    private val stickOrigins = mutableMapOf<String, PointValue>()
    private val stickValues = mutableMapOf("left" to PointValue(), "right" to PointValue())
    private val triggerValues = mutableMapOf("l2" to 0f, "r2" to 0f)
    private val activeButtons = mutableSetOf<String>()

    private var profile = ControllerConfigStore.loadProfile(context)
    private var activePreset = ControllerConfigStore.loadActivePreset(context)
    private var placements = ControllerConfigStore.loadPlacements(context, activePreset)
    private var specs = ControllerConfigStore.loadSpecs(context)

    private var hostPlatform = "windows"
    private var connected = true
    private var statusBadge = if (connectionMode == "usb") "USB" else "WI-FI"
    private var networkRtt = "NET —"
    private var previewOnly = false

    private var editMode = false
    private var gridSnap = true
    private var selectedPlaceId = "leftStick"
    private var dragState: DragState? = null

    private var insetLeftDp = 0f
    private var insetTopDp = 0f
    private var insetRightDp = 0f
    private var insetBottomDp = 0f

    private var widthDp = 0f
    private var heightDp = 0f
    private var playRect = RectF()

    private var profilePcRect = RectF()
    private var profilePsRect = RectF()
    private var profileNinRect = RectF()
    private var placeRect = RectF()
    private var specsRect = RectF()
    private var exitRect = RectF()

    private var edPresetRect = RectF()
    private var edGridRect = RectF()
    private var edMinusRect = RectF()
    private var edPlusRect = RectF()
    private var edVisRect = RectF()
    private var edResetRect = RectF()
    private var edDoneRect = RectF()

    private val bg = Color.rgb(9, 15, 27)
    private val border = Color.rgb(48, 65, 92)
    private val ink = Color.rgb(244, 247, 255)
    private val muted = Color.rgb(151, 169, 198)
    private val yellow = Color.rgb(255, 214, 83)
    private val green = Color.rgb(114, 230, 164)

    init {
        isFocusable = true
        isClickable = true
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
    }

    fun setSafeInsets(leftPx: Int, topPx: Int, rightPx: Int, bottomPx: Int) {
        insetLeftDp = leftPx / density
        insetTopDp = topPx / density
        insetRightDp = rightPx / density
        insetBottomDp = bottomPx / density
        invalidate()
    }

    fun setPreviewOnly(preview: Boolean) {
        previewOnly = preview
        if (preview) {
            statusBadge = "PREVIEW"
            networkRtt = "OFFLINE"
            editMode = true
        }
        invalidate()
    }

    fun setHostInfo(platform: String, wifiOnly: Boolean) {
        hostPlatform = platform
        statusBadge = when {
            previewOnly -> "PREVIEW"
            platform == "tv" || wifiOnly -> "TV WI-FI"
            connectionMode == "usb" -> "USB"
            else -> "WI-FI"
        }
        invalidate()
    }

    fun setProfile(value: String) {
        profile = when (value) {
            "duckstation" -> "duckstation"
            "nintendo" -> "nintendo"
            else -> "pc"
        }
        ControllerConfigStore.saveProfile(context, profile)
        invalidate()
    }

    fun updateSpecs(next: ControllerSpecs) {
        specs = next
        ControllerConfigStore.saveSpecs(context, next)
        invalidate()
    }

    fun getSpecs(): ControllerSpecs = specs

    fun setConnectionState(active: Boolean, label: String) {
        connected = active
        if (!active) {
            networkRtt = label
        }
        invalidate()
    }

    fun setNetworkRtt(milliseconds: Long) {
        networkRtt = "NET ${milliseconds}ms"
        invalidate()
    }

    private fun controlAlpha(): Int =
        (specs.opacity.coerceIn(0.4f, 1.0f) * 255f).toInt()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val save = canvas.save()
        canvas.scale(density, density)
        widthDp = width / density
        heightDp = height / density

        buttons.clear()
        sticks.clear()
        placeableHits.clear()
        dpadArea = null

        canvas.drawColor(bg)
        drawBackgroundGlow(canvas)
        drawTopBar(canvas)

        val leftBound = insetLeftDp + 8f
        val rightBound = widthDp - insetRightDp - 8f
        val topBound = insetTopDp + 44f
        val bottomBound = heightDp - insetBottomDp - (if (editMode) 54f else 6f)
        playRect = RectF(leftBound, topBound, max(leftBound + 100f, rightBound), max(topBound + 100f, bottomBound))

        if (editMode) {
            drawEditorGrid(canvas)
        } else {
            drawSubtleZones(canvas)
        }

        drawAllPlacedControls(canvas)

        if (editMode) {
            drawEditorBar(canvas)
        }

        canvas.restoreToCount(save)
    }

    private fun drawBackgroundGlow(canvas: Canvas) {
        paint.shader = LinearGradient(
            0f, 0f, widthDp, heightDp,
            intArrayOf(Color.rgb(24, 39, 65), bg, Color.rgb(10, 19, 34)),
            null, Shader.TileMode.CLAMP
        )
        paint.style = Paint.Style.FILL
        paint.alpha = 255
        canvas.drawRect(0f, 0f, widthDp, heightDp, paint)
        paint.shader = null
    }

    private fun drawTopBar(canvas: Canvas) {
        val topY = insetTopDp + 6f
        val chipH = 29f
        val leftX = insetLeftDp + 12f
        val rightEdge = widthDp - insetRightDp - 12f

        paint.alpha = 255
        paint.color = yellow
        paint.style = Paint.Style.FILL
        canvas.drawCircle(leftX + 11f, topY + 14.5f, 10f, paint)
        paint.color = Color.rgb(255, 145, 61)
        val beak = Path().apply {
            moveTo(leftX + 18f, topY + 13.5f)
            lineTo(leftX + 26f, topY + 16f)
            lineTo(leftX + 18f, topY + 19f)
            close()
        }
        canvas.drawPath(beak, paint)

        val compact = widthDp < 640f
        if (!compact) {
            drawText(canvas, "DUCKYPAD", leftX + 33f, topY + 19f, 13.5f, ink, true, Paint.Align.LEFT)
        }

        val exitW = if (compact) 46f else 54f
        val netW = if (compact) 64f else 78f
        val modeW = if (compact) 52f else 62f
        val specsW = if (compact) 48f else 56f
        val placeW = if (compact) 48f else 56f
        val profW = if (compact) 35f else 42f
        val gap = if (compact) 4f else 6f

        exitRect = RectF(rightEdge - exitW, topY, rightEdge, topY + chipH)
        drawChip(canvas, exitRect, if (previewOnly) "BACK" else "EXIT", false, Color.rgb(47, 60, 82))

        val netRect = RectF(exitRect.left - netW - gap, topY, exitRect.left - gap, topY + chipH)
        drawChip(canvas, netRect, networkRtt, false, if (connected) Color.rgb(21, 39, 54) else Color.rgb(74, 42, 42))

        val modeRect = RectF(netRect.left - modeW - gap, topY, netRect.left - gap, topY + chipH)
        drawChip(
            canvas,
            modeRect,
            statusBadge,
            false,
            if (statusBadge == "USB") Color.rgb(38, 73, 84) else Color.rgb(31, 51, 74)
        )

        specsRect = RectF(modeRect.left - specsW - gap, topY, modeRect.left - gap, topY + chipH)
        drawChip(canvas, specsRect, "SPECS", false, Color.rgb(34, 50, 76))

        placeRect = RectF(specsRect.left - placeW - gap, topY, specsRect.left - gap, topY + chipH)
        drawChip(canvas, placeRect, if (editMode) "DONE" else "PLACE", editMode, Color.rgb(34, 50, 76))

        profileNinRect = RectF(placeRect.left - profW - gap, topY, placeRect.left - gap, topY + chipH)
        profilePsRect = RectF(profileNinRect.left - profW - 4f, topY, profileNinRect.left - 4f, topY + chipH)
        profilePcRect = RectF(profilePsRect.left - profW - 4f, topY, profilePsRect.left - 4f, topY + chipH)

        drawChip(canvas, profilePcRect, "PC", profile == "pc", Color.rgb(37, 53, 77))
        drawChip(canvas, profilePsRect, "PS1", profile == "duckstation", Color.rgb(37, 53, 77))
        drawChip(canvas, profileNinRect, "NIN", profile == "nintendo", Color.rgb(37, 53, 77))
    }

    private fun drawEditorGrid(canvas: Canvas) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.8f
        paint.color = Color.argb(32, 170, 185, 211)
        for (i in 1 until 20) {
            val gx = playRect.left + playRect.width() * (i / 20f)
            canvas.drawLine(gx, playRect.top, gx, playRect.bottom, paint)
        }
        for (j in 1 until 10) {
            val gy = playRect.top + playRect.height() * (j / 10f)
            canvas.drawLine(playRect.left, gy, playRect.right, gy, paint)
        }
        paint.color = Color.argb(65, 255, 214, 83)
        canvas.drawLine(playRect.centerX(), playRect.top, playRect.centerX(), playRect.bottom, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawSubtleZones(canvas: Canvas) {
        val gap = 10f
        val half = (playRect.width() - gap) / 2f
        val left = RectF(playRect.left, playRect.top + 48f, playRect.left + half, playRect.bottom - 4f)
        val right = RectF(left.right + gap, left.top, playRect.right, left.bottom)
        drawPanelFrame(canvas, left)
        drawPanelFrame(canvas, right)
    }

    private fun drawPanelFrame(canvas: Canvas, rect: RectF) {
        paint.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(Color.argb(120, 20, 34, 57), Color.argb(120, 12, 23, 40)),
            null, Shader.TileMode.CLAMP
        )
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(rect, 17f, 17f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = Color.argb(110, 48, 65, 92)
        canvas.drawRoundRect(rect, 17f, 17f, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawAllPlacedControls(canvas: Canvas) {
        val unit = min(playRect.width() * 0.16f, playRect.height() * 0.25f).coerceIn(48f, 92f)
        val order = listOf(
            "l2", "l1", "r1", "r2",
            "leftStick", "dpad", "rightStick", "face",
            "l3", "r3", "select", "start"
        )
        for (id in order) {
            val cfg = placements[id] ?: continue
            if (!cfg.visible && !editMode) continue

            val cx = playRect.left + cfg.x * playRect.width()
            val cy = playRect.top + cfg.y * playRect.height()
            val s = cfg.scale
            val alpha = if (!cfg.visible && editMode) 75 else controlAlpha()

            val bounds: RectF = when (id) {
                "l2" -> {
                    val w = unit * 1.15f * s
                    val h = 38f * s
                    val r = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                    drawTriggerButton(canvas, "l2", "L2", "TRIGGER", r, alpha)
                    r
                }
                "l1" -> {
                    val w = unit * 1.15f * s
                    val h = 38f * s
                    val r = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                    drawButton(canvas, "l1", "L1", "BUMPER", r, alpha = alpha)
                    r
                }
                "r1" -> {
                    val w = unit * 1.15f * s
                    val h = 38f * s
                    val r = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                    drawButton(canvas, "r1", "R1", "BUMPER", r, alpha = alpha)
                    r
                }
                "r2" -> {
                    val w = unit * 1.15f * s
                    val h = 38f * s
                    val r = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                    drawTriggerButton(canvas, "r2", "R2", "TRIGGER", r, alpha)
                    r
                }
                "leftStick" -> {
                    val r = unit * 0.78f * s
                    drawStick(canvas, "left", cx, cy, r, "LEFT STICK", alpha)
                    RectF(cx - r, cy - r, cx + r, cy + r)
                }
                "rightStick" -> {
                    val r = unit * 0.72f * s
                    drawStick(canvas, "right", cx, cy, r, "RIGHT STICK", alpha)
                    RectF(cx - r, cy - r, cx + r, cy + r)
                }
                "dpad" -> {
                    val size = unit * 1.48f * s
                    drawDpad(canvas, cx, cy, size, alpha)
                    RectF(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
                }
                "face" -> {
                    val btnR = unit * 0.30f * s
                    val spread = btnR * 1.95f
                    drawFaceCluster(canvas, cx, cy, btnR, spread, alpha)
                    val half = spread + btnR
                    RectF(cx - half, cy - half, cx + half, cy + half)
                }
                "l3" -> {
                    val w = 64f * s
                    val h = 26f * s
                    val r = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                    drawButton(canvas, "l3", "L3", "CLICK", r, compact = true, alpha = alpha)
                    r
                }
                "r3" -> {
                    val w = 64f * s
                    val h = 26f * s
                    val r = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                    drawButton(canvas, "r3", "R3", "CLICK", r, compact = true, alpha = alpha)
                    r
                }
                "select" -> {
                    val w = 86f * s
                    val h = 30f * s
                    val r = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                    drawButton(canvas, "select", "SELECT", "", r, compact = true, alpha = alpha)
                    r
                }
                "start" -> {
                    val w = 86f * s
                    val h = 30f * s
                    val r = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                    drawButton(canvas, "start", "START", "", r, compact = true, alpha = alpha)
                    r
                }
                else -> RectF()
            }

            if (editMode) {
                val expanded = RectF(bounds.left - 6f, bounds.top - 6f, bounds.right + 6f, bounds.bottom + 6f)
                placeableHits.add(PlaceableHit(id, expanded))
                val isSelected = id == selectedPlaceId
                dashPaint.color = if (isSelected) yellow else Color.argb(120, 180, 200, 230)
                dashPaint.strokeWidth = if (isSelected) 2f else 1f
                canvas.drawRoundRect(expanded, 12f, 12f, dashPaint)
                if (isSelected || !cfg.visible) {
                    val tag = (ControllerConfigStore.controlTitles[id] ?: id) + if (!cfg.visible) " (HIDDEN)" else ""
                    drawText(canvas, tag, expanded.centerX(), expanded.top - 4f, 8.5f, if (isSelected) yellow else muted, true, Paint.Align.CENTER)
                }
            }
        }
    }

    private fun drawDpad(canvas: Canvas, cx: Float, cy: Float, size: Float, alpha: Int) {
        val cell = size / 3f
        val rect = RectF(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
        dpadArea = DpadArea(rect, cx, cy, size / 2f)

        val positions = listOf(
            Triple("dpadUp", "▲", 1 to 0),
            Triple("dpadLeft", "◀", 0 to 1),
            Triple("dpadRight", "▶", 2 to 1),
            Triple("dpadDown", "▼", 1 to 2)
        )
        for ((name, label, grid) in positions) {
            val col = grid.first
            val row = grid.second
            val btnRect = RectF(
                rect.left + col * cell + 2f,
                rect.top + row * cell + 2f,
                rect.left + (col + 1) * cell - 2f,
                rect.top + (row + 1) * cell - 2f
            )
            drawButton(canvas, name, label, "", btnRect, compact = true, alpha = alpha)
        }
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(alpha, 29, 44, 68)
        canvas.drawRoundRect(
            RectF(cx - cell / 2f + 2f, cy - cell / 2f + 2f, cx + cell / 2f - 2f, cy + cell / 2f - 2f),
            8f, 8f, paint
        )
        drawText(canvas, if (specs.dpadSlide) "8-WAY" else "DP", cx, cy + 3.5f, 8f, muted, true, Paint.Align.CENTER)
    }

    private fun drawFaceCluster(canvas: Canvas, cx: Float, cy: Float, radius: Float, spread: Float, alpha: Int) {
        val labels = when (profile) {
            "duckstation" -> mapOf("a" to "×", "b" to "○", "x" to "□", "y" to "△")
            "nintendo" -> mapOf("a" to "B", "b" to "A", "x" to "Y", "y" to "X")
            else -> mapOf("a" to "A", "b" to "B", "x" to "X", "y" to "Y")
        }
        drawFace(canvas, "y", labels["y"]!!, cx, cy - spread, radius, Color.rgb(218, 179, 67), alpha)
        drawFace(canvas, "x", labels["x"]!!, cx - spread, cy, radius, Color.rgb(83, 139, 208), alpha)
        drawFace(canvas, "b", labels["b"]!!, cx + spread, cy, radius, Color.rgb(192, 81, 96), alpha)
        drawFace(canvas, "a", labels["a"]!!, cx, cy + spread, radius, Color.rgb(68, 166, 128), alpha)
    }

    private fun drawStick(canvas: Canvas, name: String, cx: Float, cy: Float, radius: Float, label: String, alpha: Int) {
        sticks[name] = StickTarget(name, cx, cy, radius)
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(alpha, 31, 48, 75)
        canvas.drawCircle(cx, cy, radius, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f
        paint.color = Color.argb(alpha, 74, 94, 127)
        canvas.drawCircle(cx, cy, radius, paint)

        paint.color = Color.argb(min(alpha, 160), 72, 91, 121)
        canvas.drawLine(cx - radius * .72f, cy, cx + radius * .72f, cy, paint)
        canvas.drawLine(cx, cy - radius * .72f, cx, cy + radius * .72f, paint)

        val value = stickValues[name] ?: PointValue()
        val knobCx = cx + value.x * radius * .62f
        val knobCy = cy - value.y * radius * .62f
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            knobCx - radius, knobCy - radius, knobCx + radius, knobCy + radius,
            Color.argb(alpha, 255, 235, 153), Color.argb(alpha, 255, 214, 83), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(knobCx, knobCy, radius * .42f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = Color.argb(alpha, 255, 240, 184)
        canvas.drawCircle(knobCx, knobCy, radius * .42f, paint)
        paint.style = Paint.Style.FILL
        drawText(canvas, label, cx, cy + radius + 12f, 8f, muted, true, Paint.Align.CENTER)
    }

    private fun drawFace(canvas: Canvas, control: String, label: String, cx: Float, cy: Float, radius: Float, color: Int, alpha: Int) {
        val pressed = activeButtons.contains(control)
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(min(alpha, 180), 6, 13, 24)
        canvas.drawCircle(cx, cy + 2.5f, radius + 1f, paint)

        val topCol = if (pressed) Color.argb(alpha, 255, 255, 255) else Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
        val botCol = Color.argb(alpha, Color.red(darken(color)), Color.green(darken(color)), Color.blue(darken(color)))
        paint.shader = LinearGradient(cx - radius, cy - radius, cx + radius, cy + radius, topCol, botCol, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (pressed) 2f else 1f
        paint.color = if (pressed) yellow else Color.argb(min(alpha, 100), 255, 255, 255)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.style = Paint.Style.FILL
        drawText(
            canvas, label, cx, cy + radius * .35f, radius * 1.02f,
            if (control == "y" && !pressed) Color.rgb(35, 42, 57) else Color.WHITE,
            true, Paint.Align.CENTER
        )
        buttons.add(ButtonTarget(control, RectF(cx - radius * 1.2f, cy - radius * 1.2f, cx + radius * 1.2f, cy + radius * 1.2f), label))
    }

    private fun drawTriggerButton(canvas: Canvas, control: String, label: String, subtitle: String, rect: RectF, alpha: Int) {
        val pressure = triggerValues[control] ?: if (activeButtons.contains(control)) 1f else 0f
        drawButton(canvas, control, label, subtitle, rect, alpha = alpha)
        if (pressure > 0.02f) {
            val fillH = rect.height() * pressure.coerceIn(0f, 1f)
            paint.shader = null
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(95, 255, 214, 83)
            canvas.drawRoundRect(RectF(rect.left + 1f, rect.bottom - fillH, rect.right - 1f, rect.bottom - 1f), 10f, 10f, paint)
        }
    }

    private fun drawButton(
        canvas: Canvas,
        control: String,
        label: String,
        subtitle: String,
        rect: RectF,
        compact: Boolean = false,
        alpha: Int = 245
    ) {
        val pressed = activeButtons.contains(control)
        val topCol = if (pressed) Color.argb(alpha, 84, 114, 160) else Color.argb(alpha, 48, 70, 105)
        val botCol = if (pressed) Color.argb(alpha, 48, 70, 105) else Color.argb(alpha, 25, 42, 68)
        paint.shader = LinearGradient(rect.left, rect.top, rect.left, rect.bottom, topCol, botCol, Shader.TileMode.CLAMP)
        paint.style = Paint.Style.FILL
        val rad = if (compact) 9f else 12f
        canvas.drawRoundRect(rect, rad, rad, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (pressed) 1.8f else 1f
        paint.color = if (pressed) yellow else Color.argb(alpha, Color.red(border), Color.green(border), Color.blue(border))
        canvas.drawRoundRect(rect, rad, rad, paint)
        paint.style = Paint.Style.FILL

        val middleY = if (subtitle.isBlank()) rect.centerY() + 3.5f else rect.centerY() - 2.5f
        drawText(canvas, label, rect.centerX(), middleY, if (compact) 10f else 12.5f, ink, true, Paint.Align.CENTER)
        if (subtitle.isNotBlank()) {
            drawText(canvas, subtitle, rect.centerX(), rect.centerY() + 10.5f, 6.2f, muted, true, Paint.Align.CENTER)
        }
        buttons.add(ButtonTarget(control, rect, label))
    }

    private fun drawEditorBar(canvas: Canvas) {
        val barTop = heightDp - insetBottomDp - 46f
        val barBot = heightDp - insetBottomDp - 8f
        val left = insetLeftDp + 12f
        val right = widthDp - insetRightDp - 12f

        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(235, 14, 24, 42)
        canvas.drawRoundRect(RectF(left - 4f, barTop - 4f, right + 4f, barBot + 4f), 12f, 12f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = Color.argb(140, 255, 214, 83)
        canvas.drawRoundRect(RectF(left - 4f, barTop - 4f, right + 4f, barBot + 4f), 12f, 12f, paint)
        paint.style = Paint.Style.FILL

        val cfg = placements[selectedPlaceId]
        val presetName = ControllerConfigStore.presetTitles[activePreset] ?: activePreset
        var x = left + 4f

        edPresetRect = RectF(x, barTop, x + 124f, barBot)
        drawChip(canvas, edPresetRect, "PRESET: $presetName", false, Color.rgb(34, 51, 78))
        x = edPresetRect.right + 6f

        edGridRect = RectF(x, barTop, x + 76f, barBot)
        drawChip(canvas, edGridRect, if (gridSnap) "GRID: ON" else "GRID: OFF", gridSnap, Color.rgb(34, 51, 78))
        x = edGridRect.right + 10f

        edMinusRect = RectF(x, barTop, x + 36f, barBot)
        drawChip(canvas, edMinusRect, "−", false, Color.rgb(42, 60, 90))
        x = edMinusRect.right + 4f

        val scaleTxt = if (cfg != null) "SIZE ${String.format(java.util.Locale.US, "%.2fx", cfg.scale)}" else "SIZE 1.0x"
        drawText(canvas, scaleTxt, x + 34f, barTop + 22f, 9f, ink, true, Paint.Align.CENTER)
        x += 68f

        edPlusRect = RectF(x, barTop, x + 36f, barBot)
        drawChip(canvas, edPlusRect, "+", false, Color.rgb(42, 60, 90))
        x = edPlusRect.right + 8f

        val visLabel = if (cfg?.visible == false) "HIDDEN" else "SHOWN"
        edVisRect = RectF(x, barTop, x + 68f, barBot)
        drawChip(canvas, edVisRect, visLabel, cfg?.visible != false, Color.rgb(34, 51, 78))

        edDoneRect = RectF(right - 68f, barTop, right - 2f, barBot)
        drawChip(canvas, edDoneRect, "DONE", true, yellow)

        edResetRect = RectF(edDoneRect.left - 68f, barTop, edDoneRect.left - 6f, barBot)
        drawChip(canvas, edResetRect, "RESET", false, Color.rgb(74, 42, 46))
    }

    private fun drawChip(canvas: Canvas, rect: RectF, label: String, selected: Boolean, fill: Int) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = if (selected) yellow else fill
        canvas.drawRoundRect(rect, 8f, 8f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = if (selected) yellow else border
        canvas.drawRoundRect(rect, 8f, 8f, paint)
        paint.style = Paint.Style.FILL
        drawText(
            canvas, label, rect.centerX(), rect.centerY() + 3f, 8f,
            if (selected) Color.rgb(28, 36, 51) else ink, true, Paint.Align.CENTER
        )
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
                handleDown(event.getPointerId(index), event.getX(index), event.getY(index))
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                for (index in 0 until event.pointerCount) {
                    val id = event.getPointerId(index)
                    if (editMode) {
                        val ds = dragState
                        if (ds != null && ds.pointerId == id && playRect.width() > 1f && playRect.height() > 1f) {
                            val dx = (event.getX(index) / density - ds.startX) / playRect.width()
                            val dy = (event.getY(index) / density - ds.startY) / playRect.height()
                            var nx = (ds.origX + dx).coerceIn(0.05f, 0.95f)
                            var ny = (ds.origY + dy).coerceIn(0.06f, 0.94f)
                            if (gridSnap) {
                                nx = round(nx * 40f) / 40f
                                ny = round(ny * 40f) / 40f
                            }
                            placements[ds.id]?.apply {
                                x = nx
                                y = ny
                            }
                            invalidate()
                        }
                        continue
                    }

                    val target = pointerTargets[id] ?: continue
                    when (target) {
                        "leftStick", "rightStick" -> updateStick(target, event.getX(index), event.getY(index))
                        "dpadSlide" -> updateDpadSlide(id, event.getX(index), event.getY(index))
                        "l2Trigger", "r2Trigger" -> {
                            val ctrl = if (target == "l2Trigger") "l2" else "r2"
                            updateAnalogTrigger(ctrl, event.getY(index))
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val id = event.getPointerId(event.actionIndex)
                if (editMode && dragState?.pointerId == id) {
                    dragState = null
                    ControllerConfigStore.savePlacements(context, activePreset, placements)
                } else {
                    releasePointer(id)
                }
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                dragState = null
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
        if (profileNinRect.contains(x, y)) {
            setProfile("nintendo")
            sendProfile("nintendo")
            return
        }
        if (placeRect.contains(x, y)) {
            toggleEditMode()
            return
        }
        if (specsRect.contains(x, y)) {
            releaseAll()
            onOpenSpecs()
            return
        }
        if (exitRect.contains(x, y)) {
            disconnect()
            return
        }

        if (editMode) {
            handleEditorDown(pointerId, x, y)
            return
        }

        if (previewOnly) return

        val stick = sticks.values.firstOrNull {
            hypot((x - it.cx).toDouble(), (y - it.cy).toDouble()) <= it.radius * 1.32f
        }
        if (stick != null) {
            val isLeft = stick.name == "left"
            val dynamic = if (isLeft) specs.leftDynamic else specs.rightDynamic
            stickOrigins[stick.name] = if (dynamic) PointValue(x, y) else PointValue(stick.cx, stick.cy)
            pointerTargets[pointerId] = stick.name + "Stick"
            updateStick(stick.name + "Stick", xPx, yPx)
            return
        }

        val dpad = dpadArea
        if (specs.dpadSlide && dpad != null && dpad.rect.contains(x, y)) {
            pointerTargets[pointerId] = "dpadSlide"
            updateDpadSlide(pointerId, xPx, yPx)
            return
        }

        val button = buttons.lastOrNull { it.rect.contains(x, y) } ?: return
        if ((button.name == "l2" || button.name == "r2") && specs.triggerMode == TriggerMode.ANALOG_SLIDE) {
            pointerTargets[pointerId] = button.name + "Trigger"
            updateAnalogTrigger(button.name, yPx)
            return
        }

        pointerTargets[pointerId] = button.name
        setButton(button.name, true)
    }

    private fun toggleEditMode() {
        editMode = !editMode
        if (editMode) {
            releaseAll()
        } else {
            dragState = null
            ControllerConfigStore.savePlacements(context, activePreset, placements)
        }
        invalidate()
    }

    private fun handleEditorDown(pointerId: Int, x: Float, y: Float) {
        when {
            edDoneRect.contains(x, y) -> {
                toggleEditMode()
                return
            }
            edResetRect.contains(x, y) -> {
                placements = ControllerConfigStore.resetPlacements(context, activePreset)
                invalidate()
                return
            }
            edGridRect.contains(x, y) -> {
                gridSnap = !gridSnap
                invalidate()
                return
            }
            edPresetRect.contains(x, y) -> {
                val keys = ControllerConfigStore.presetTitles.keys.toList()
                val nextIdx = (keys.indexOf(activePreset) + 1) % keys.size
                activePreset = keys[nextIdx]
                ControllerConfigStore.saveActivePreset(context, activePreset)
                placements = ControllerConfigStore.loadPlacements(context, activePreset)
                invalidate()
                return
            }
            edMinusRect.contains(x, y) -> {
                placements[selectedPlaceId]?.let {
                    it.scale = (it.scale - 0.05f).coerceIn(0.6f, 1.6f)
                    ControllerConfigStore.savePlacements(context, activePreset, placements)
                    invalidate()
                }
                return
            }
            edPlusRect.contains(x, y) -> {
                placements[selectedPlaceId]?.let {
                    it.scale = (it.scale + 0.05f).coerceIn(0.6f, 1.6f)
                    ControllerConfigStore.savePlacements(context, activePreset, placements)
                    invalidate()
                }
                return
            }
            edVisRect.contains(x, y) -> {
                placements[selectedPlaceId]?.let {
                    it.visible = !it.visible
                    ControllerConfigStore.savePlacements(context, activePreset, placements)
                    invalidate()
                }
                return
            }
        }

        val hit = placeableHits.lastOrNull { it.rect.contains(x, y) } ?: return
        selectedPlaceId = hit.id
        val cfg = placements[hit.id] ?: return
        dragState = DragState(hit.id, pointerId, x, y, cfg.x, cfg.y)
        invalidate()
    }

    private fun updateDpadSlide(pointerId: Int, xPx: Float, yPx: Float) {
        val area = dpadArea ?: return
        val nx = (xPx / density - area.cx) / area.halfSize
        val ny = (yPx / density - area.cy) / area.halfSize
        val next = mutableSetOf<String>()
        if (hypot(nx.toDouble(), ny.toDouble()) >= 0.22) {
            if (ny < -0.28f) next.add("dpadUp")
            if (ny > 0.28f) next.add("dpadDown")
            if (nx < -0.28f) next.add("dpadLeft")
            if (nx > 0.28f) next.add("dpadRight")
        }
        dpadSlidePointers[pointerId] = next
        syncDpadAggregate()
    }

    private fun syncDpadAggregate() {
        val active = mutableSetOf<String>()
        dpadSlidePointers.values.forEach { active.addAll(it) }
        for (dir in listOf("dpadUp", "dpadDown", "dpadLeft", "dpadRight")) {
            val shouldBeDown = active.contains(dir)
            val isCurrentlyDown = activeButtons.contains(dir)
            if (shouldBeDown != isCurrentlyDown) {
                setButton(dir, shouldBeDown)
            }
        }
    }

    private fun updateAnalogTrigger(control: String, yPx: Float) {
        val target = buttons.firstOrNull { it.name == control } ?: return
        val y = yPx / density
        val pct = (1f - ((y - target.rect.top) / max(1f, target.rect.height()))).coerceIn(0f, 1f)
        val old = triggerValues[control] ?: 0f
        if (abs(old - pct) < 0.02f && pct > 0.05f && pct < 0.98f) return
        if (old == 0f && pct > 0.05f) triggerHaptic()
        triggerValues[control] = pct
        if (pct > 0.04f) activeButtons.add(control) else activeButtons.remove(control)
        sendMessage(JSONObject().put("type", "trigger").put("control", control).put("value", pct.toDouble()))
        invalidate()
    }

    private fun shapeAxis(raw: Float, deadzone: Float, sens: Float, curve: StickCurve): Float {
        val a = abs(raw)
        if (a <= deadzone) return 0f
        var norm = (a - deadzone) / max(0.01f, 1f - deadzone)
        norm = when (curve) {
            StickCurve.LINEAR -> norm
            StickCurve.SMOOTH -> norm * norm
            StickCurve.AGGRESSIVE -> sqrt(norm)
        }
        val scaled = min(1f, norm * sens)
        return if (raw < 0f) -scaled else scaled
    }

    private fun updateStick(name: String, xPx: Float, yPx: Float) {
        val stickName = if (name == "leftStick") "left" else "right"
        val area = sticks[stickName] ?: return
        val origin = stickOrigins[stickName] ?: PointValue(area.cx, area.cy)
        val isLeft = stickName == "left"
        val dz = if (isLeft) specs.leftDeadzone else specs.rightDeadzone
        val sens = if (isLeft) specs.leftSensitivity else specs.rightSensitivity
        val curve = if (isLeft) specs.leftCurve else specs.rightCurve
        val invY = if (isLeft) specs.leftInvertY else specs.rightInvertY

        var rx = (xPx / density - origin.x) / (area.radius * .78f)
        var ry = (origin.y - yPx / density) / (area.radius * .78f)
        val mag = hypot(rx.toDouble(), ry.toDouble()).toFloat()
        if (mag > 1f) {
            rx /= mag
            ry /= mag
        }

        var outX = 0f
        var outY = 0f
        if (mag > dz) {
            val shaped = shapeAxis(mag, dz, sens, curve)
            outX = (rx / mag) * shaped
            outY = (ry / mag) * shaped * (if (invY) -1f else 1f)
        }

        val old = stickValues[stickName] ?: PointValue()
        if (abs(old.x - outX) < .005f && abs(old.y - outY) < .005f) {
            return
        }
        stickValues[stickName] = PointValue(outX, outY)
        sendMessage(JSONObject().put("type", "stick").put("stick", stickName).put("x", outX.toDouble()).put("y", outY.toDouble()))
        invalidate()
    }

    private fun setButton(name: String, down: Boolean) {
        val wasDown = activeButtons.contains(name)
        if (down == wasDown) return
        if (down) {
            activeButtons.add(name)
            triggerHaptic()
        } else {
            activeButtons.remove(name)
        }
        if (name == "l2" || name == "r2") {
            triggerValues[name] = if (down) 1f else 0f
            sendMessage(JSONObject().put("type", "trigger").put("control", name).put("value", if (down) 1 else 0))
        } else {
            sendMessage(JSONObject().put("type", "button").put("control", name).put("down", down))
        }
        invalidate()
    }

    private fun triggerHaptic() {
        if (specs.hapticLevel <= 0) return
        onPulseHaptic(specs.hapticLevel)
        try {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        } catch (_: Exception) {
        }
    }

    private fun releasePointer(pointerId: Int) {
        val target = pointerTargets.remove(pointerId) ?: return
        when (target) {
            "leftStick" -> resetStick("left")
            "rightStick" -> resetStick("right")
            "dpadSlide" -> {
                dpadSlidePointers.remove(pointerId)
                syncDpadAggregate()
            }
            "l2Trigger", "r2Trigger" -> {
                val ctrl = if (target == "l2Trigger") "l2" else "r2"
                triggerValues[ctrl] = 0f
                activeButtons.remove(ctrl)
                sendMessage(JSONObject().put("type", "trigger").put("control", ctrl).put("value", 0))
                invalidate()
            }
            else -> {
                if (!pointerTargets.values.contains(target)) setButton(target, false)
            }
        }
    }

    private fun resetStick(name: String) {
        stickOrigins.remove(name)
        stickValues[name] = PointValue()
        sendMessage(JSONObject().put("type", "stick").put("stick", name).put("x", 0).put("y", 0))
        invalidate()
    }

    fun releaseAll() {
        pointerTargets.values.toSet().forEach { target ->
            when (target) {
                "leftStick" -> resetStick("left")
                "rightStick" -> resetStick("right")
                "l2Trigger", "r2Trigger" -> {
                    val ctrl = if (target == "l2Trigger") "l2" else "r2"
                    triggerValues[ctrl] = 0f
                    sendMessage(JSONObject().put("type", "trigger").put("control", ctrl).put("value", 0))
                }
                else -> if (target != "dpadSlide") setButton(target, false)
            }
        }
        pointerTargets.clear()
        dpadSlidePointers.clear()
        for (dir in listOf("dpadUp", "dpadDown", "dpadLeft", "dpadRight")) {
            if (activeButtons.contains(dir)) setButton(dir, false)
        }
        activeButtons.clear()
        triggerValues["l2"] = 0f
        triggerValues["r2"] = 0f
        invalidate()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun darken(color: Int): Int = Color.rgb(
        (Color.red(color) * .68f).toInt(),
        (Color.green(color) * .68f).toInt(),
        (Color.blue(color) * .68f).toInt()
    )
}
