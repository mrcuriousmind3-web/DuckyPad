package com.mrcuriousmind.duckypad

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
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import org.json.JSONObject
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Illustrated, theme-aware native canvas gamepad with ergonomic chassis silhouette,
 * 3D tactile domes, octagon/circle gates, turbo rapid-fire, toggle/analog triggers,
 * and a Placement Studio with smart alignment guides.
 */
class NativeGamepadView(
    context: Context,
    private val connectionMode: String,
    private val sendMessage: (JSONObject) -> Unit,
    private val sendProfile: (String) -> Unit,
    private val onOpenSpecs: () -> Unit,
    private val onPulseHaptic: (Int) -> Unit,
    private val disconnect: () -> Unit,
    private val onSwitchPlayer: (() -> Unit)? = null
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
    private val toggledTriggers = mutableSetOf<String>()
    private val activeButtons = mutableSetOf<String>()
    private val physicalHeldButtons = mutableSetOf<String>()

    private val turboHandler = Handler(Looper.getMainLooper())
    private var turboPhaseOn = true
    private val turboTicker = object : Runnable {
        override fun run() {
            if (!editMode && !previewOnly && specs.turboEnabled) {
                val activeTurbo = physicalHeldButtons.filter { specs.turboControls.contains(it) }
                if (activeTurbo.isNotEmpty()) {
                    turboPhaseOn = !turboPhaseOn
                    for (ctrl in activeTurbo) {
                        emitButtonState(ctrl, turboPhaseOn)
                    }
                    invalidate()
                } else {
                    turboPhaseOn = true
                }
            }
            val halfPeriodMs = (500L / specs.turboRateHz.coerceIn(4, 25)).coerceAtLeast(20L)
            turboHandler.postDelayed(this, halfPeriodMs)
        }
    }

    private var profile = ControllerConfigStore.loadProfile(context)
    private var activePreset = ControllerConfigStore.loadActivePreset(context)
    private var placements = ControllerConfigStore.loadPlacements(context, activePreset)
    private var specs = ControllerConfigStore.loadSpecs(context)

    private var connected = true
    private var statusBadge = if (connectionMode == "usb") "USB" else "WI-FI"
    private var networkRtt = "NET —"
    private var playerSlot = 1
    private var maxPlayers = 2
    private var previewOnly = false
    private var rumbleGlow = 0f

    private var editMode = false
    private var gridSnap = true
    private var selectedPlaceId = "leftStick"
    private var dragState: DragState? = null
    private var activeSnapGuideX: Float? = null
    private var activeSnapGuideY: Float? = null

    private var insetLeftDp = 0f
    private var insetTopDp = 0f
    private var insetRightDp = 0f
    private var insetBottomDp = 0f

    private var widthDp = 0f
    private var heightDp = 0f
    private var playRect = RectF()

    private var playerRect = RectF()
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
    private var edMirrorRect = RectF()
    private var edVisRect = RectF()
    private var edResetRect = RectF()
    private var edDoneRect = RectF()

    init {
        isFocusable = true
        isClickable = true
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        turboHandler.removeCallbacks(turboTicker)
        turboHandler.postDelayed(turboTicker, 50L)
    }

    override fun onDetachedFromWindow() {
        turboHandler.removeCallbacks(turboTicker)
        super.onDetachedFromWindow()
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
            statusBadge = "STUDIO"
            networkRtt = "OFFLINE"
            editMode = true
        }
        invalidate()
    }

    fun setHostInfo(platform: String, wifiOnly: Boolean) {
        statusBadge = when {
            previewOnly -> "STUDIO"
            platform == "tv" || wifiOnly -> "TV WI-FI"
            connectionMode == "usb" -> "USB"
            else -> "WI-FI"
        }
        invalidate()
    }

    fun setPlayerSlot(slot: Int, maxSlots: Int = 2) {
        playerSlot = slot.coerceIn(1, 2)
        maxPlayers = maxSlots.coerceIn(1, 2)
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
        specs = next.deepCopy()
        ControllerConfigStore.saveSpecs(context, specs)
        invalidate()
    }

    fun getSpecs(): ControllerSpecs = specs

    fun pulseRumbleGlow(strength: Float) {
        rumbleGlow = strength.coerceIn(0f, 1f)
        invalidate()
        postDelayed({
            rumbleGlow = 0f
            invalidate()
        }, 140L)
    }

    fun setConnectionState(active: Boolean, label: String) {
        connected = active
        if (!active) networkRtt = label
        invalidate()
    }

    fun setNetworkRtt(milliseconds: Long) {
        networkRtt = "NET ${milliseconds}ms"
        invalidate()
    }

    private fun controlAlpha(): Int =
        (specs.opacity.coerceIn(0.35f, 1.0f) * 255f).toInt()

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

        val theme = specs.theme
        drawThemedBackdrop(canvas, theme)
        drawTopHud(canvas, theme)

        val hudOffset = if (specs.compactHud && !editMode) 36f else 44f
        val leftBound = insetLeftDp + 8f
        val rightBound = widthDp - insetRightDp - 8f
        val topBound = insetTopDp + hudOffset
        val bottomBound = heightDp - insetBottomDp - (if (editMode) 56f else 6f)
        playRect = RectF(leftBound, topBound, max(leftBound + 100f, rightBound), max(topBound + 100f, bottomBound))

        if (editMode) {
            drawEditorGrid(canvas, theme)
        } else if (specs.showChassis) {
            drawErgonomicChassis(canvas, theme)
        }

        drawAllPlacedControls(canvas, theme)

        if (editMode) {
            drawSnapGuides(canvas, theme)
            drawEditorBar(canvas, theme)
        }

        canvas.restoreToCount(save)
    }

    private fun drawThemedBackdrop(canvas: Canvas, theme: ControllerTheme) {
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            0f, 0f, widthDp, heightDp,
            intArrayOf(theme.bgTop, theme.bgBottom, theme.bgTop),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, widthDp, heightDp, paint)
        paint.shader = null
    }

    private fun drawTopHud(canvas: Canvas, theme: ControllerTheme) {
        val topY = insetTopDp + 5f
        val chipH = if (specs.compactHud && !editMode) 24f else 29f
        val leftX = insetLeftDp + 12f
        val rightEdge = widthDp - insetRightDp - 12f

        // Cute illustrated duck badge
        paint.alpha = 255
        paint.style = Paint.Style.FILL
        paint.color = theme.accent
        canvas.drawCircle(leftX + 11f, topY + chipH * 0.5f, chipH * 0.34f, paint)
        paint.color = Color.rgb(255, 134, 58)
        val cy = topY + chipH * 0.5f
        val beak = Path().apply {
            moveTo(leftX + 17f, cy - 2f)
            lineTo(leftX + 25f, cy + 1f)
            lineTo(leftX + 17f, cy + 4f)
            close()
        }
        canvas.drawPath(beak, paint)

        val compact = widthDp < 650f || specs.compactHud
        if (!compact) {
            drawText(canvas, "DUCKYPAD", leftX + 32f, cy + 4.5f, 13f, theme.ink, true, Paint.Align.LEFT)
        }

        if (!previewOnly) {
            val badgeLeft = leftX + (if (compact) 30f else 112f)
            val badgeW = if (maxPlayers > 1) 44f else 34f
            playerRect = RectF(badgeLeft, topY + 1f, badgeLeft + badgeW, topY + chipH - 1f)
            val slotCol = if (playerSlot == 2) Color.rgb(96, 206, 255) else Color.rgb(255, 214, 83)
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(46, Color.red(slotCol), Color.green(slotCol), Color.blue(slotCol))
            canvas.drawRoundRect(playerRect, chipH / 2f, chipH / 2f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.2f
            paint.color = slotCol
            canvas.drawRoundRect(playerRect, chipH / 2f, chipH / 2f, paint)
            paint.style = Paint.Style.FILL
            val slotLabel = if (maxPlayers > 1) "P$playerSlot ⇄" else "P$playerSlot"
            drawText(canvas, slotLabel, playerRect.centerX(), playerRect.centerY() + 3.5f, 9.5f, slotCol, true, Paint.Align.CENTER)
        } else {
            playerRect = RectF()
        }

        val exitW = if (compact) 44f else 54f
        val netW = if (compact) 62f else 78f
        val modeW = if (compact) 52f else 64f
        val specsW = if (compact) 48f else 58f
        val placeW = if (compact) 48f else 56f
        val profW = if (compact) 34f else 42f
        val gap = if (compact) 4f else 6f

        exitRect = RectF(rightEdge - exitW, topY, rightEdge, topY + chipH)
        drawChip(canvas, exitRect, if (previewOnly) "BACK" else "EXIT", false, Color.rgb(48, 56, 76), theme)

        val netRect = RectF(exitRect.left - netW - gap, topY, exitRect.left - gap, topY + chipH)
        drawChip(canvas, netRect, networkRtt, false, if (connected) theme.chassisFill else Color.rgb(78, 36, 42), theme)

        val modeRect = RectF(netRect.left - modeW - gap, topY, netRect.left - gap, topY + chipH)
        drawChip(canvas, modeRect, statusBadge, false, theme.controlBottom, theme)

        specsRect = RectF(modeRect.left - specsW - gap, topY, modeRect.left - gap, topY + chipH)
        drawChip(canvas, specsRect, "SPECS", false, theme.controlTop, theme)

        placeRect = RectF(specsRect.left - placeW - gap, topY, specsRect.left - gap, topY + chipH)
        drawChip(canvas, placeRect, if (editMode) "DONE" else "PLACE", editMode, theme.controlTop, theme)

        profileNinRect = RectF(placeRect.left - profW - gap, topY, placeRect.left - gap, topY + chipH)
        profilePsRect = RectF(profileNinRect.left - profW - 4f, topY, profileNinRect.left - 4f, topY + chipH)
        profilePcRect = RectF(profilePsRect.left - profW - 4f, topY, profilePsRect.left - 4f, topY + chipH)

        drawChip(canvas, profilePcRect, "PC", profile == "pc", theme.controlBottom, theme)
        drawChip(canvas, profilePsRect, "PS1", profile == "duckstation", theme.controlBottom, theme)
        drawChip(canvas, profileNinRect, "NIN", profile == "nintendo", theme.controlBottom, theme)
    }

    private fun drawErgonomicChassis(canvas: Canvas, theme: ControllerTheme) {
        val l = playRect.left + 4f
        val r = playRect.right - 4f
        val t = playRect.top + 28f
        val b = playRect.bottom - 2f
        val w = r - l
        val h = b - t

        val chassisPath = Path().apply {
            moveTo(l + w * 0.14f, t)
            lineTo(r - w * 0.14f, t)
            cubicTo(r, t + h * 0.04f, r + w * 0.01f, t + h * 0.85f, r - w * 0.10f, b)
            cubicTo(r - w * 0.22f, b + 6f, r - w * 0.30f, t + h * 0.82f, r - w * 0.36f, t + h * 0.82f)
            lineTo(l + w * 0.36f, t + h * 0.82f)
            cubicTo(l + w * 0.30f, t + h * 0.82f, l + w * 0.22f, b + 6f, l + w * 0.10f, b)
            cubicTo(l - w * 0.01f, t + h * 0.85f, l, t + h * 0.04f, l + w * 0.14f, t)
            close()
        }

        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            l, t, l, b,
            Color.argb(190, Color.red(theme.chassisFill), Color.green(theme.chassisFill), Color.blue(theme.chassisFill)),
            Color.argb(145, Color.red(theme.bgBottom), Color.green(theme.bgBottom), Color.blue(theme.bgBottom)),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(chassisPath, paint)
        paint.shader = null

        // Outer metallic / neon rim + rumble reaction glow
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (rumbleGlow > 0.05f) 3f else 1.5f
        val rimCol = if (rumbleGlow > 0.05f) theme.accentGlow else theme.chassisRim
        paint.color = Color.argb(if (rumbleGlow > 0.05f) 220 else 135, Color.red(rimCol), Color.green(rimCol), Color.blue(rimCol))
        canvas.drawPath(chassisPath, paint)

        // Subtle center touchpad / emblem accent
        val emblemRect = RectF(playRect.centerX() - w * 0.12f, t + h * 0.14f, playRect.centerX() + w * 0.12f, t + h * 0.42f)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(70, 8, 14, 24)
        canvas.drawRoundRect(emblemRect, 14f, 14f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = Color.argb(80, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent))
        canvas.drawRoundRect(emblemRect, 14f, 14f, paint)

        if (specs.labelDensity == LabelDensity.FULL) {
            drawText(
                canvas,
                if (rumbleGlow > 0.05f) "RUMBLE" else "DUCKYPAD",
                emblemRect.centerX(),
                emblemRect.centerY() + 3f,
                8.5f,
                Color.argb(140, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent)),
                true,
                Paint.Align.CENTER
            )
        }
        paint.style = Paint.Style.FILL
    }

    private fun drawEditorGrid(canvas: Canvas, theme: ControllerTheme) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.8f
        paint.color = Color.argb(35, 170, 185, 211)
        for (i in 1 until 20) {
            val gx = playRect.left + playRect.width() * (i / 20f)
            canvas.drawLine(gx, playRect.top, gx, playRect.bottom, paint)
        }
        for (j in 1 until 10) {
            val gy = playRect.top + playRect.height() * (j / 10f)
            canvas.drawLine(playRect.left, gy, playRect.right, gy, paint)
        }
        paint.color = Color.argb(95, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent))
        canvas.drawLine(playRect.centerX(), playRect.top, playRect.centerX(), playRect.bottom, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawSnapGuides(canvas: Canvas, theme: ControllerTheme) {
        val sx = activeSnapGuideX
        val sy = activeSnapGuideY
        if (sx == null && sy == null) return
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.4f
        paint.color = theme.secondaryAccent
        if (sx != null) {
            val px = playRect.left + sx * playRect.width()
            canvas.drawLine(px, playRect.top, px, playRect.bottom, paint)
        }
        if (sy != null) {
            val py = playRect.top + sy * playRect.height()
            canvas.drawLine(playRect.left, py, playRect.right, py, paint)
        }
        paint.style = Paint.Style.FILL
    }

    private fun drawAllPlacedControls(canvas: Canvas, theme: ControllerTheme) {
        val unit = min(playRect.width() * 0.158f, playRect.height() * 0.25f).coerceIn(48f, 92f)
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
                "l2" -> drawShoulderControl(canvas, "l2", "L2", "TRIGGER", cx, cy, unit * 1.15f * s, 38f * s, isTrigger = true, alpha = alpha, theme = theme)
                "l1" -> drawShoulderControl(canvas, "l1", "L1", "BUMPER", cx, cy, unit * 1.15f * s, 38f * s, isTrigger = false, alpha = alpha, theme = theme)
                "r1" -> drawShoulderControl(canvas, "r1", "R1", "BUMPER", cx, cy, unit * 1.15f * s, 38f * s, isTrigger = false, alpha = alpha, theme = theme)
                "r2" -> drawShoulderControl(canvas, "r2", "R2", "TRIGGER", cx, cy, unit * 1.15f * s, 38f * s, isTrigger = true, alpha = alpha, theme = theme)
                "leftStick" -> {
                    val r = unit * 0.78f * s
                    drawStick(canvas, "left", cx, cy, r, "LEFT STICK", alpha, theme)
                    RectF(cx - r, cy - r, cx + r, cy + r)
                }
                "rightStick" -> {
                    val r = unit * 0.72f * s
                    drawStick(canvas, "right", cx, cy, r, "RIGHT STICK", alpha, theme)
                    RectF(cx - r, cy - r, cx + r, cy + r)
                }
                "dpad" -> {
                    val size = unit * 1.48f * s
                    drawDpad(canvas, cx, cy, size, alpha, theme)
                    RectF(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
                }
                "face" -> {
                    val btnR = unit * 0.295f * s
                    val spread = btnR * 1.95f * specs.faceSpread
                    drawFaceCluster(canvas, cx, cy, btnR, spread, alpha, theme)
                    val half = spread + btnR
                    RectF(cx - half, cy - half, cx + half, cy + half)
                }
                "l3" -> {
                    val w = 64f * s; val h = 26f * s
                    val r = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                    drawButton(canvas, "l3", "L3", "CLICK", r, compact = true, alpha = alpha, theme = theme)
                    r
                }
                "r3" -> {
                    val w = 64f * s; val h = 26f * s
                    val r = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                    drawButton(canvas, "r3", "R3", "CLICK", r, compact = true, alpha = alpha, theme = theme)
                    r
                }
                "select" -> {
                    val w = 86f * s; val h = 30f * s
                    val r = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                    drawButton(canvas, "select", "SELECT", "", r, compact = true, alpha = alpha, theme = theme)
                    r
                }
                "start" -> {
                    val w = 86f * s; val h = 30f * s
                    val r = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                    drawButton(canvas, "start", "START", "", r, compact = true, alpha = alpha, theme = theme)
                    r
                }
                else -> RectF()
            }

            if (editMode) {
                val expanded = RectF(bounds.left - 6f, bounds.top - 6f, bounds.right + 6f, bounds.bottom + 6f)
                placeableHits.add(PlaceableHit(id, expanded))
                val isSelected = id == selectedPlaceId
                dashPaint.color = if (isSelected) theme.accent else Color.argb(125, 180, 200, 230)
                dashPaint.strokeWidth = if (isSelected) 2.2f else 1f
                canvas.drawRoundRect(expanded, 12f, 12f, dashPaint)
                if (isSelected || !cfg.visible) {
                    val tag = (ControllerConfigStore.controlTitles[id] ?: id) + if (!cfg.visible) " (HIDDEN)" else ""
                    drawText(canvas, tag, expanded.centerX(), expanded.top - 4f, 8.5f, if (isSelected) theme.accent else theme.muted, true, Paint.Align.CENTER)
                }
            }
        }
    }

    private fun drawShoulderControl(
        canvas: Canvas,
        control: String,
        label: String,
        subtitle: String,
        cx: Float,
        cy: Float,
        w: Float,
        h: Float,
        isTrigger: Boolean,
        alpha: Int,
        theme: ControllerTheme
    ): RectF {
        val rect = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
        val sub = if (isTrigger && specs.triggerMode == TriggerMode.TOGGLE && toggledTriggers.contains(control)) {
            "HOLD ON"
        } else if (isTrigger && specs.triggerMode == TriggerMode.ANALOG_SLIDE) {
            "SLIDE"
        } else subtitle

        drawButton(canvas, control, label, sub, rect, compact = false, alpha = alpha, theme = theme)
        if (isTrigger) {
            val pressure = triggerValues[control] ?: if (activeButtons.contains(control)) 1f else 0f
            if (pressure > 0.02f) {
                val fillH = rect.height() * pressure.coerceIn(0f, 1f)
                paint.shader = null
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(105, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent))
                canvas.drawRoundRect(RectF(rect.left + 1.5f, rect.bottom - fillH, rect.right - 1.5f, rect.bottom - 1.5f), 11f, 11f, paint)
            }
        }
        return rect
    }

    private fun drawDpad(canvas: Canvas, cx: Float, cy: Float, size: Float, alpha: Int, theme: ControllerTheme) {
        val rect = RectF(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
        dpadArea = DpadArea(rect, cx, cy, size / 2f)

        if (specs.dpadStyle == DpadStyle.DISC) {
            val discR = size * 0.50f
            paint.style = Paint.Style.FILL
            paint.shader = RadialGradient(
                cx, cy - discR * 0.15f, discR,
                Color.argb(alpha, Color.red(theme.controlTop), Color.green(theme.controlTop), Color.blue(theme.controlTop)),
                Color.argb(alpha, Color.red(theme.controlBottom), Color.green(theme.controlBottom), Color.blue(theme.controlBottom)),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, discR, paint)
            paint.shader = null
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.4f
            paint.color = Color.argb(alpha, Color.red(theme.chassisRim), Color.green(theme.chassisRim), Color.blue(theme.chassisRim))
            canvas.drawCircle(cx, cy, discR, paint)
            paint.style = Paint.Style.FILL
        }

        val cell = size / 3f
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
            drawButton(canvas, name, label, "", btnRect, compact = true, alpha = alpha, theme = theme)
        }
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(alpha, Color.red(theme.chassisFill), Color.green(theme.chassisFill), Color.blue(theme.chassisFill))
        canvas.drawCircle(cx, cy, cell * 0.34f, paint)
        if (specs.labelDensity != LabelDensity.MINIMAL) {
            drawText(canvas, if (specs.dpadSlide) "8W" else "DP", cx, cy + 3f, 7.5f, theme.muted, true, Paint.Align.CENTER)
        }
    }

    private fun drawFaceCluster(canvas: Canvas, cx: Float, cy: Float, radius: Float, spread: Float, alpha: Int, theme: ControllerTheme) {
        val labels = when (profile) {
            "duckstation" -> mapOf("a" to "×", "b" to "○", "x" to "□", "y" to "△")
            "nintendo" -> mapOf("a" to "B", "b" to "A", "x" to "Y", "y" to "X")
            else -> mapOf("a" to "A", "b" to "B", "x" to "X", "y" to "Y")
        }
        val (yCol, xCol, bCol, aCol) = when (profile) {
            "duckstation" -> listOf(
                Color.rgb(74, 198, 166),
                Color.rgb(218, 128, 224),
                Color.rgb(232, 92, 108),
                Color.rgb(88, 152, 240)
            )
            else -> listOf(
                Color.rgb(228, 184, 62),
                Color.rgb(78, 146, 224),
                Color.rgb(212, 84, 98),
                Color.rgb(66, 178, 126)
            )
        }
        drawFace(canvas, "y", labels["y"]!!, cx, cy - spread, radius, yCol, alpha, theme)
        drawFace(canvas, "x", labels["x"]!!, cx - spread, cy, radius, xCol, alpha, theme)
        drawFace(canvas, "b", labels["b"]!!, cx + spread, cy, radius, bCol, alpha, theme)
        drawFace(canvas, "a", labels["a"]!!, cx, cy + spread, radius, aCol, alpha, theme)
    }

    private fun drawStick(canvas: Canvas, name: String, cx: Float, cy: Float, radius: Float, label: String, alpha: Int, theme: ControllerTheme) {
        sticks[name] = StickTarget(name, cx, cy, radius)
        val isLeft = name == "left"
        val gate = if (isLeft) specs.leftGate else specs.rightGate
        val value = stickValues[name] ?: PointValue()
        val tilt = hypot(value.x.toDouble(), value.y.toDouble()).toFloat().coerceIn(0f, 1f)

        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(alpha, Color.red(theme.chassisFill), Color.green(theme.chassisFill), Color.blue(theme.chassisFill))
        if (gate == StickGate.OCTAGON) {
            val oct = Path()
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0 + 22.5)
                val px = cx + (cos(a) * radius * 1.04f).toFloat()
                val py = cy + (sin(a) * radius * 1.04f).toFloat()
                if (i == 0) oct.moveTo(px, py) else oct.lineTo(px, py)
            }
            oct.close()
            canvas.drawPath(oct, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.4f + tilt * 1.5f
            paint.color = Color.argb(alpha, Color.red(theme.chassisRim), Color.green(theme.chassisRim), Color.blue(theme.chassisRim))
            canvas.drawPath(oct, paint)
        } else {
            canvas.drawCircle(cx, cy, radius, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.4f + tilt * 1.5f
            paint.color = if (tilt > 0.1f) {
                Color.argb(min(alpha, (120 + tilt * 135).toInt()), Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent))
            } else {
                Color.argb(alpha, Color.red(theme.chassisRim), Color.green(theme.chassisRim), Color.blue(theme.chassisRim))
            }
            canvas.drawCircle(cx, cy, radius, paint)
        }

        paint.strokeWidth = 1f
        paint.color = Color.argb(min(alpha, 130), Color.red(theme.muted), Color.green(theme.muted), Color.blue(theme.muted))
        canvas.drawLine(cx - radius * .70f, cy, cx + radius * .70f, cy, paint)
        canvas.drawLine(cx, cy - radius * .70f, cx, cy + radius * .70f, paint)

        val knobCx = cx + value.x * radius * .60f
        val knobCy = cy - value.y * radius * .60f
        val knobR = radius * .44f
        paint.style = Paint.Style.FILL
        if (tilt > 0.08f) {
            paint.color = Color.argb((tilt * 95f).toInt(), Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent))
            canvas.drawCircle(knobCx, knobCy, knobR * 1.32f, paint)
        }

        paint.shader = RadialGradient(
            knobCx - knobR * 0.25f, knobCy - knobR * 0.25f, knobR * 1.2f,
            intArrayOf(Color.argb(alpha, 255, 244, 188), Color.argb(alpha, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent))),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawCircle(knobCx, knobCy, knobR, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f
        paint.color = Color.argb(min(alpha, 160), 255, 255, 255)
        canvas.drawCircle(knobCx, knobCy, knobR * 0.70f, paint)
        paint.style = Paint.Style.FILL

        if (specs.labelDensity == LabelDensity.FULL) {
            drawText(canvas, label, cx, cy + radius + 12f, 7.8f, theme.muted, true, Paint.Align.CENTER)
        }
    }

    private fun drawFace(
        canvas: Canvas,
        control: String,
        label: String,
        cx: Float,
        cy: Float,
        radius: Float,
        color: Int,
        alpha: Int,
        theme: ControllerTheme
    ) {
        val pressed = activeButtons.contains(control)
        val isTurbo = specs.turboEnabled && specs.turboControls.contains(control)

        paint.shader = null
        paint.style = Paint.Style.FILL
        if (pressed) {
            paint.color = Color.argb(min(alpha, 125), Color.red(color), Color.green(color), Color.blue(color))
            canvas.drawCircle(cx, cy, radius * 1.26f, paint)
        }

        paint.color = Color.argb(min(alpha, 190), 5, 10, 20)
        canvas.drawCircle(cx, cy + 2.5f, radius + 1f, paint)

        val fillAlpha = if (specs.buttonStyle == ButtonStyle.GLASS) min(alpha, 135) else alpha
        val topCol = if (pressed) Color.argb(fillAlpha, 255, 255, 255)
        else Color.argb(fillAlpha, Color.red(color), Color.green(color), Color.blue(color))
        val botCol = Color.argb(fillAlpha, Color.red(darken(color)), Color.green(darken(color)), Color.blue(darken(color)))

        if (specs.buttonStyle == ButtonStyle.MODERN) {
            paint.color = if (pressed) topCol else Color.argb(fillAlpha, Color.red(color), Color.green(color), Color.blue(color))
        } else {
            paint.shader = LinearGradient(cx - radius, cy - radius, cx + radius, cy + radius, topCol, botCol, Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(cx, cy, radius, paint)
        paint.shader = null

        if (specs.buttonStyle == ButtonStyle.DOME && !pressed) {
            paint.color = Color.argb(min(alpha, 75), 255, 255, 255)
            canvas.drawOval(RectF(cx - radius * 0.62f, cy - radius * 0.78f, cx + radius * 0.62f, cy - radius * 0.25f), paint)
        }

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (pressed) 2.2f else 1.2f
        paint.color = if (pressed) theme.accent else Color.argb(min(alpha, 140), 255, 255, 255)
        canvas.drawCircle(cx, cy, radius, paint)

        if (isTurbo && specs.labelDensity != LabelDensity.MINIMAL) {
            paint.color = theme.accent
            paint.strokeWidth = 1.4f
            canvas.drawCircle(cx, cy, radius + 3.5f, paint)
        }
        paint.style = Paint.Style.FILL

        val inkColor = if ((control == "y" && profile != "duckstation") && !pressed) Color.rgb(30, 36, 52) else Color.WHITE
        drawText(canvas, label, cx, cy + radius * .35f, radius * 1.02f, inkColor, true, Paint.Align.CENTER)
        buttons.add(ButtonTarget(control, RectF(cx - radius * 1.2f, cy - radius * 1.2f, cx + radius * 1.2f, cy + radius * 1.2f), label))
    }

    private fun drawButton(
        canvas: Canvas,
        control: String,
        label: String,
        subtitle: String,
        rect: RectF,
        compact: Boolean = false,
        alpha: Int = 245,
        theme: ControllerTheme
    ) {
        val pressed = activeButtons.contains(control)
        val fillAlpha = if (specs.buttonStyle == ButtonStyle.GLASS) min(alpha, 150) else alpha

        val topCol = if (pressed) {
            Color.argb(fillAlpha, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent))
        } else {
            Color.argb(fillAlpha, Color.red(theme.controlTop), Color.green(theme.controlTop), Color.blue(theme.controlTop))
        }
        val botCol = if (pressed) {
            Color.argb(fillAlpha, Color.red(theme.accentGlow), Color.green(theme.accentGlow), Color.blue(theme.accentGlow))
        } else {
            Color.argb(fillAlpha, Color.red(theme.controlBottom), Color.green(theme.controlBottom), Color.blue(theme.controlBottom))
        }

        paint.shader = LinearGradient(rect.left, rect.top, rect.left, rect.bottom, topCol, botCol, Shader.TileMode.CLAMP)
        paint.style = Paint.Style.FILL
        val rad = if (compact) 9f else 12f
        canvas.drawRoundRect(rect, rad, rad, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (pressed) 2f else 1.1f
        paint.color = if (pressed) theme.accent else Color.argb(alpha, Color.red(theme.chassisRim), Color.green(theme.chassisRim), Color.blue(theme.chassisRim))
        canvas.drawRoundRect(rect, rad, rad, paint)
        paint.style = Paint.Style.FILL

        val showSub = subtitle.isNotBlank() && specs.labelDensity == LabelDensity.FULL
        val middleY = if (!showSub) rect.centerY() + 3.5f else rect.centerY() - 2.5f
        val textCol = if (pressed) Color.rgb(20, 26, 40) else theme.ink
        drawText(canvas, label, rect.centerX(), middleY, if (compact) 10f else 12.5f, textCol, true, Paint.Align.CENTER)
        if (showSub) {
            drawText(canvas, subtitle, rect.centerX(), rect.centerY() + 10.5f, 6.2f, if (pressed) Color.rgb(34, 42, 60) else theme.muted, true, Paint.Align.CENTER)
        }
        buttons.add(ButtonTarget(control, rect, label))
    }

    private fun drawEditorBar(canvas: Canvas, theme: ControllerTheme) {
        val barTop = heightDp - insetBottomDp - 46f
        val barBot = heightDp - insetBottomDp - 8f
        val left = insetLeftDp + 10f
        val right = widthDp - insetRightDp - 10f

        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(240, 12, 21, 38)
        canvas.drawRoundRect(RectF(left - 4f, barTop - 4f, right + 4f, barBot + 4f), 12f, 12f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f
        paint.color = theme.accent
        canvas.drawRoundRect(RectF(left - 4f, barTop - 4f, right + 4f, barBot + 4f), 12f, 12f, paint)
        paint.style = Paint.Style.FILL

        val cfg = placements[selectedPlaceId]
        val presetName = ControllerConfigStore.presetTitles[activePreset] ?: activePreset
        var x = left + 2f

        edPresetRect = RectF(x, barTop, x + 114f, barBot)
        drawChip(canvas, edPresetRect, "PRESET: $presetName", false, theme.controlBottom, theme)
        x = edPresetRect.right + 5f

        edGridRect = RectF(x, barTop, x + 68f, barBot)
        drawChip(canvas, edGridRect, if (gridSnap) "GRID ON" else "GRID OFF", gridSnap, theme.controlBottom, theme)
        x = edGridRect.right + 6f

        edMinusRect = RectF(x, barTop, x + 32f, barBot)
        drawChip(canvas, edMinusRect, "−", false, theme.controlTop, theme)
        x = edMinusRect.right + 2f

        val scaleTxt = if (cfg != null) String.format(Locale.US, "%.2fx", cfg.scale) else "1.0x"
        drawText(canvas, scaleTxt, x + 24f, barTop + 22f, 9f, theme.ink, true, Paint.Align.CENTER)
        x += 48f

        edPlusRect = RectF(x, barTop, x + 32f, barBot)
        drawChip(canvas, edPlusRect, "+", false, theme.controlTop, theme)
        x = edPlusRect.right + 6f

        edMirrorRect = RectF(x, barTop, x + 58f, barBot)
        drawChip(canvas, edMirrorRect, "MIRROR", false, theme.controlBottom, theme)
        x = edMirrorRect.right + 5f

        val visLabel = if (cfg?.visible == false) "HIDDEN" else "SHOWN"
        edVisRect = RectF(x, barTop, x + 58f, barBot)
        drawChip(canvas, edVisRect, visLabel, cfg?.visible != false, theme.controlBottom, theme)

        edDoneRect = RectF(right - 60f, barTop, right - 2f, barBot)
        drawChip(canvas, edDoneRect, "DONE", true, theme.accent, theme)

        edResetRect = RectF(edDoneRect.left - 60f, barTop, edDoneRect.left - 5f, barBot)
        drawChip(canvas, edResetRect, "RESET", false, Color.rgb(78, 36, 44), theme)
    }

    private fun drawChip(canvas: Canvas, rect: RectF, label: String, selected: Boolean, fill: Int, theme: ControllerTheme) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = if (selected) theme.accent else fill
        canvas.drawRoundRect(rect, 8f, 8f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = if (selected) theme.accent else theme.chassisRim
        canvas.drawRoundRect(rect, 8f, 8f, paint)
        paint.style = Paint.Style.FILL
        drawText(
            canvas, label, rect.centerX(), rect.centerY() + 3f, 7.8f,
            if (selected) Color.rgb(24, 30, 44) else theme.ink, true, Paint.Align.CENTER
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
                            activeSnapGuideX = null
                            activeSnapGuideY = null

                            if (abs(nx - 0.5f) < 0.015f) {
                                nx = 0.5f
                                activeSnapGuideX = 0.5f
                            }
                            val counterpart = ControllerConfigStore.symmetricPair[ds.id]?.let { placements[it] }
                            if (counterpart != null) {
                                if (abs(ny - counterpart.y) < 0.016f) {
                                    ny = counterpart.y
                                    activeSnapGuideY = counterpart.y
                                }
                                val mirrorX = 1f - counterpart.x
                                if (abs(nx - mirrorX) < 0.016f) {
                                    nx = mirrorX
                                    activeSnapGuideX = mirrorX
                                }
                            } else if (gridSnap) {
                                nx = round(nx * 40f) / 40f
                                ny = round(ny * 40f) / 40f
                            }

                            if (gridSnap && activeSnapGuideX == null) nx = round(nx * 40f) / 40f
                            if (gridSnap && activeSnapGuideY == null) ny = round(ny * 40f) / 40f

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
                    activeSnapGuideX = null
                    activeSnapGuideY = null
                    ControllerConfigStore.savePlacements(context, activePreset, placements)
                    invalidate()
                } else {
                    releasePointer(id)
                }
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                dragState = null
                activeSnapGuideX = null
                activeSnapGuideY = null
                releaseAll()
                return true
            }
        }
        return true
    }

    private fun handleDown(pointerId: Int, xPx: Float, yPx: Float) {
        val x = xPx / density
        val y = yPx / density

        if (!previewOnly && maxPlayers > 1 && playerRect.contains(x, y)) { onSwitchPlayer?.invoke(); return }
        if (profilePcRect.contains(x, y)) { setProfile("pc"); sendProfile("pc"); return }
        if (profilePsRect.contains(x, y)) { setProfile("duckstation"); sendProfile("duckstation"); return }
        if (profileNinRect.contains(x, y)) { setProfile("nintendo"); sendProfile("nintendo"); return }
        if (placeRect.contains(x, y)) { toggleEditMode(); return }
        if (specsRect.contains(x, y)) { releaseAll(); onOpenSpecs(); return }
        if (exitRect.contains(x, y)) { disconnect(); return }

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
        if (button.name == "l2" || button.name == "r2") {
            when (specs.triggerMode) {
                TriggerMode.ANALOG_SLIDE -> {
                    pointerTargets[pointerId] = button.name + "Trigger"
                    updateAnalogTrigger(button.name, yPx)
                    return
                }
                TriggerMode.TOGGLE -> {
                    pointerTargets[pointerId] = button.name + "Toggle"
                    val nowLatched = !toggledTriggers.contains(button.name)
                    if (nowLatched) toggledTriggers.add(button.name) else toggledTriggers.remove(button.name)
                    setButton(button.name, nowLatched)
                    return
                }
                TriggerMode.DIGITAL -> Unit
            }
        }

        pointerTargets[pointerId] = button.name
        physicalHeldButtons.add(button.name)
        setButton(button.name, true)
    }

    private fun toggleEditMode() {
        editMode = !editMode
        if (editMode) {
            releaseAll()
        } else {
            dragState = null
            activeSnapGuideX = null
            activeSnapGuideY = null
            ControllerConfigStore.savePlacements(context, activePreset, placements)
        }
        invalidate()
    }

    private fun handleEditorDown(pointerId: Int, x: Float, y: Float) {
        when {
            edDoneRect.contains(x, y) -> { toggleEditMode(); return }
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
                    it.scale = (it.scale - 0.05f).coerceIn(0.6f, 1.65f)
                    ControllerConfigStore.savePlacements(context, activePreset, placements)
                    invalidate()
                }
                return
            }
            edPlusRect.contains(x, y) -> {
                placements[selectedPlaceId]?.let {
                    it.scale = (it.scale + 0.05f).coerceIn(0.6f, 1.65f)
                    ControllerConfigStore.savePlacements(context, activePreset, placements)
                    invalidate()
                }
                return
            }
            edMirrorRect.contains(x, y) -> {
                val sel = placements[selectedPlaceId]
                val pairId = ControllerConfigStore.symmetricPair[selectedPlaceId]
                val counterpart = pairId?.let { placements[it] }
                if (sel != null && counterpart != null) {
                    counterpart.x = (1f - sel.x).coerceIn(0.05f, 0.95f)
                    counterpart.y = sel.y
                    counterpart.scale = sel.scale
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
        val bias = specs.dpadDiagonalBias.coerceIn(0.15f, 0.45f)
        val next = mutableSetOf<String>()
        if (hypot(nx.toDouble(), ny.toDouble()) >= 0.22) {
            if (ny < -bias) next.add("dpadUp")
            if (ny > bias) next.add("dpadDown")
            if (nx < -bias) next.add("dpadLeft")
            if (nx > bias) next.add("dpadRight")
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

    private fun shapeAxis(raw: Float, deadzone: Float, outer: Float, sens: Float, curve: StickCurve): Float {
        val a = abs(raw)
        if (a <= deadzone) return 0f
        val span = max(0.05f, outer - deadzone)
        var norm = ((a - deadzone) / span).coerceIn(0f, 1f)
        norm = when (curve) {
            StickCurve.LINEAR -> norm
            StickCurve.SMOOTH -> norm * norm
            StickCurve.AGGRESSIVE -> sqrt(norm)
            StickCurve.S_CURVE -> norm * norm * (3f - 2f * norm)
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
        val outer = if (isLeft) specs.leftOuterThreshold else specs.rightOuterThreshold
        val sens = if (isLeft) specs.leftSensitivity else specs.rightSensitivity
        val curve = if (isLeft) specs.leftCurve else specs.rightCurve
        val gate = if (isLeft) specs.leftGate else specs.rightGate
        val invX = if (isLeft) specs.leftInvertX else specs.rightInvertX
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
            val shaped = shapeAxis(mag, dz, outer, sens, curve)
            if (gate == StickGate.OCTAGON) {
                val angle = atan2(ry.toDouble(), rx.toDouble())
                val snappedAngle = round(angle / (PI / 4.0)) * (PI / 4.0)
                val blend = angle + (snappedAngle - angle) * 0.35
                outX = (cos(blend) * shaped).toFloat()
                outY = (sin(blend) * shaped).toFloat()
            } else {
                outX = (rx / mag) * shaped
                outY = (ry / mag) * shaped
            }
            if (invX) outX = -outX
            if (invY) outY = -outY
        }

        val old = stickValues[stickName] ?: PointValue()
        if (abs(old.x - outX) < .005f && abs(old.y - outY) < .005f) return

        stickValues[stickName] = PointValue(outX, outY)
        sendMessage(JSONObject().put("type", "stick").put("stick", stickName).put("x", outX.toDouble()).put("y", outY.toDouble()))
        invalidate()
    }

    private fun setButton(name: String, down: Boolean) {
        val wasDown = activeButtons.contains(name)
        if (down == wasDown) return
        if (down) triggerHaptic()
        emitButtonState(name, down)
        invalidate()
    }

    private fun emitButtonState(name: String, down: Boolean) {
        if (down) activeButtons.add(name) else activeButtons.remove(name)
        if (name == "l2" || name == "r2") {
            triggerValues[name] = if (down) 1f else 0f
            sendMessage(JSONObject().put("type", "trigger").put("control", name).put("value", if (down) 1 else 0))
        } else {
            sendMessage(JSONObject().put("type", "button").put("control", name).put("down", down))
        }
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
            "l2Toggle", "r2Toggle" -> Unit
            else -> {
                if (!pointerTargets.values.contains(target)) {
                    physicalHeldButtons.remove(target)
                    setButton(target, false)
                }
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
                else -> if (target != "dpadSlide" && !target.endsWith("Toggle")) setButton(target, false)
            }
        }
        pointerTargets.clear()
        dpadSlidePointers.clear()
        physicalHeldButtons.clear()
        toggledTriggers.clear()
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
        (Color.red(color) * .64f).toInt(),
        (Color.green(color) * .64f).toInt(),
        (Color.blue(color) * .64f).toInt()
    )
}