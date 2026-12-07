package com.mrcuriousmind.duckypad.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * 10-foot Android TV Host Dashboard (Wi-Fi Only, Dual Plugged-In USB Gamepad Architecture).
 * Completely replaces the old keyboard/IME approach with genuine kernel /dev/uhid + /dev/uinput USB gamepads.
 */
class TvMainActivity : Activity() {
    private val bgTop = Color.rgb(14, 24, 48)
    private val bgBot = Color.rgb(5, 10, 22)
    private val card = Color.rgb(16, 27, 49)
    private val well = Color.rgb(9, 16, 32)
    private val yellow = Color.rgb(255, 214, 83)
    private val sky = Color.rgb(96, 206, 255)
    private val green = Color.rgb(114, 230, 164)
    private val coral = Color.rgb(255, 124, 148)
    private val brightInk = Color.rgb(244, 247, 255)
    private val muted = Color.rgb(154, 172, 204)

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var driverStatusView: TextView
    private lateinit var driverDetailView: TextView
    private lateinit var osDeviceListView: TextView
    private lateinit var addressView: TextView
    private lateinit var pinView: TextView
    private lateinit var squadStatusView: TextView
    private lateinit var primaryDriverBtn: Button
    private lateinit var rootDriverBtn: Button
    private lateinit var multiModeBtn: Button
    private lateinit var previewView: TvLivePreviewView

    private val stateListener: () -> Unit = {
        handler.post { refreshUi() }
    }

    private val periodicRefresh = object : Runnable {
        override fun run() {
            TvDriverBridge.refreshAuto(applicationContext)
            refreshUi()
            handler.postDelayed(this, 3000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        TvServerManager.ensureStarted(applicationContext)
        buildLayout()
    }

    override fun onResume() {
        super.onResume()
        TvHostState.addListener(stateListener)
        TvDriverBridge.refreshAuto(applicationContext)
        refreshUi()
        handler.postDelayed(periodicRefresh, 3000L)
    }

    override fun onPause() {
        TvHostState.removeListener(stateListener)
        handler.removeCallbacks(periodicRefresh)
        super.onPause()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (isDuckyPadHardwareDevice(event.device)) {
            val act = if (event.action == KeyEvent.ACTION_DOWN) "DOWN" else "UP"
            val name = KeyEvent.keyCodeToString(event.keyCode).removePrefix("KEYCODE_")
            TvHostState.recordOsVerifiedEvent(
                "OS USB INPUT · Dev#${event.deviceId} (${event.device?.name}) · $name $act"
            )
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (isDuckyPadHardwareDevice(ev.device)) {
            val lx = String.format("%.2f", ev.getAxisValue(MotionEvent.AXIS_X))
            val ly = String.format("%.2f", -ev.getAxisValue(MotionEvent.AXIS_Y))
            val rx = String.format("%.2f", ev.getAxisValue(MotionEvent.AXIS_Z))
            val ry = String.format("%.2f", -ev.getAxisValue(MotionEvent.AXIS_RZ))
            val lt = String.format("%.2f", ev.getAxisValue(MotionEvent.AXIS_LTRIGGER).coerceAtLeast(ev.getAxisValue(MotionEvent.AXIS_BRAKE)))
            val rt = String.format("%.2f", ev.getAxisValue(MotionEvent.AXIS_RTRIGGER).coerceAtLeast(ev.getAxisValue(MotionEvent.AXIS_GAS)))
            TvHostState.recordOsVerifiedEvent(
                "OS USB AXIS · Dev#${ev.deviceId} · LS($lx,$ly) RS($rx,$ry) LT=$lt RT=$rt"
            )
            return true
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    private fun isDuckyPadHardwareDevice(dev: InputDevice?): Boolean {
        if (dev == null) return false
        return dev.name.contains("DuckyPad", ignoreCase = true) ||
            (dev.vendorId == 0x045E && dev.productId == 0x02FD)
    }

    private fun buildLayout() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(24), dp(18), dp(24), dp(18))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(bgTop, bgBot)
            )
        }

        val leftScroll = ScrollView(this).apply { isFillViewport = true }
        val leftCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, dp(14), dp(8))
        }
        leftScroll.addView(leftCol)

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(this).apply {
            text = "🦆 DuckyPad TV"
            textSize = 24f
            setTextColor(yellow)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        })
        titleRow.addView(TextView(this).apply {
            text = "  USB HID · Wi-Fi"
            textSize = 11f
            setTextColor(sky)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), dp(4), dp(8), dp(4))
        })
        leftCol.addView(titleRow)

        leftCol.addView(TextView(this).apply {
            text = "Treats connected phones as plugged-in USB Xbox controllers — zero keyboard switching."
            textSize = 12f
            setTextColor(muted)
            setPadding(0, dp(2), 0, dp(10))
        })

        val driverCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = boxDrawable(card, 16, Color.rgb(54, 78, 120))
        }
        leftCol.addView(driverCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        driverCard.addView(sectionLabel("SYSTEM USB CONTROLLER DRIVER"))
        driverStatusView = TextView(this).apply {
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(4), 0, dp(2))
        }
        driverCard.addView(driverStatusView)

        driverDetailView = TextView(this).apply {
            textSize = 11.5f
            setTextColor(muted)
            setPadding(0, 0, 0, dp(6))
        }
        driverCard.addView(driverDetailView)

        osDeviceListView = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(brightInk)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = boxDrawable(well, 10, Color.rgb(42, 62, 96))
        }
        driverCard.addView(osDeviceListView)

        primaryDriverBtn = tvButton("⚡ Activate / Authorize USB Driver (Shizuku)", primary = true) {
            val st = TvDriverBridge.getShizukuStatus(this)
            if (st.installed && !st.running) {
                val launch = packageManager.getLaunchIntentForPackage(TvDriverBridge.SHIZUKU_PACKAGE)
                if (launch != null) {
                    startActivity(launch)
                    Toast.makeText(this, "Start Shizuku via Wireless Debugging, then return to DuckyPad TV.", Toast.LENGTH_LONG).show()
                    return@tvButton
                }
            }
            val msg = TvDriverBridge.requestShizukuOrBind(this)
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            refreshUi()
        }
        driverCard.addView(primaryDriverBtn, buttonParams(topDp = 8))

        val secondaryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        rootDriverBtn = tvButton("Try Root (su)", primary = false) {
            Toast.makeText(this, "Requesting root (su) USB driver…", Toast.LENGTH_SHORT).show()
            TvDriverBridge.tryStartWithRoot(this) { _, msg ->
                handler.post {
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    refreshUi()
                }
            }
        }
        val adbGuideBtn = tvButton("ADB / Setup Guide", primary = false) {
            showSetupGuideDialog()
        }
        secondaryRow.addView(rootDriverBtn, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(6) })
        secondaryRow.addView(adbGuideBtn, LinearLayout.LayoutParams(0, dp(40), 1f).apply { leftMargin = dp(6) })
        driverCard.addView(secondaryRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })

        val pairCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = boxDrawable(card, 16, Color.rgb(54, 78, 120))
        }
        leftCol.addView(pairCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })

        pairCard.addView(sectionLabel("WI-FI PAIR · AUTO-DISCOVERED ON SAME WI-FI"))
        addressView = TextView(this).apply {
            textSize = 12.5f
            setTextColor(brightInk)
            typeface = Typeface.MONOSPACE
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = boxDrawable(well, 10, Color.rgb(42, 62, 96))
        }
        pairCard.addView(addressView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(5)
            bottomMargin = dp(8)
        })

        val pinRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        pinView = TextView(this).apply {
            textSize = 24f
            letterSpacing = 0.22f
            gravity = Gravity.CENTER
            setTextColor(yellow)
            typeface = Typeface.create("monospace", Typeface.BOLD)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = boxDrawable(well, 10, Color.rgb(66, 92, 134))
        }
        squadStatusView = TextView(this).apply {
            textSize = 12f
            setTextColor(brightInk)
            setPadding(dp(10), 0, 0, 0)
        }
        pinRow.addView(pinView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        pinRow.addView(squadStatusView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.15f))
        pairCard.addView(pinRow)

        multiModeBtn = tvButton("", primary = false) {
            TvServerManager.setMultiPlayerMode(!TvHostState.multiPlayerEnabled)
            refreshUi()
        }
        pairCard.addView(multiModeBtn, buttonParams(topDp = 8))

        val squadBtns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val swapBtn = tvButton("⇄ Swap P1 ↔ P2", primary = false) {
            TvServerManager.swapConnectedPlayers()
            refreshUi()
        }
        val newPinBtn = tvButton("↻ New PIN", primary = false) {
            TvServerManager.regeneratePinAndDropClients()
            refreshUi()
        }
        squadBtns.addView(swapBtn, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(6) })
        squadBtns.addView(newPinBtn, LinearLayout.LayoutParams(0, dp(40), 1f).apply { leftMargin = dp(6) })
        pairCard.addView(squadBtns, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })

        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
        }
        previewView = TvLivePreviewView(this)
        rightCol.addView(previewView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(leftScroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.94f))
        root.addView(rightCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.18f))
        setContentView(root)
        primaryDriverBtn.requestFocus()
    }

    private fun refreshUi() {
        val ready = TvHostState.driverReady
        driverStatusView.text = if (ready) {
            "●  PLUGGED IN · ${TvHostState.driverMode}"
        } else {
            "●  ${TvHostState.driverMode}"
        }
        driverStatusView.setTextColor(if (ready) green else coral)
        driverDetailView.text = TvHostState.driverDetail

        val devs = TvHostState.osRegisteredDevices
        osDeviceListView.text = if (devs.isEmpty()) {
            "Android InputManager: No hardware gamepad mounted yet"
        } else {
            devs.joinToString("\n")
        }

        val shizuku = TvDriverBridge.getShizukuStatus(this)
        primaryDriverBtn.text = when {
            ready -> "✓ USB Controller Mounted (${if (TvHostState.multiPlayerEnabled) "P1 & P2" else "P1"})"
            shizuku.running && !shizuku.permissionGranted -> "⚡ Authorize Shizuku USB Driver"
            shizuku.installed && !shizuku.running -> "⚡ Open Shizuku to Start USB Driver"
            else -> "⚡ Activate USB Driver (Shizuku / ADB)"
        }
        rootDriverBtn.alpha = if (TvDriverBridge.isRootAvailable()) 1f else 0.72f

        addressView.text = TvNetworkHelper.buildWifiAddressSummary(47821)
        pinView.text = TvHostState.pin

        val p1 = TvHostState.player1
        val p2 = TvHostState.player2
        squadStatusView.text = buildString {
            append(if (p1.connected) "P1: ● ${p1.label}" else "P1: ○ Open")
            if (TvHostState.multiPlayerEnabled) {
                append("\n")
                append(if (p2.connected) "P2: ● ${p2.label}" else "P2: ○ Open")
            }
        }

        multiModeBtn.text = if (TvHostState.multiPlayerEnabled) {
            "Squad Mode: 2-Player Dual USB Pads (P1 + P2)"
        } else {
            "Squad Mode: 1-Player USB Pad (P1)"
        }

        previewView.invalidate()
    }

    private fun showSetupGuideDialog() {
        val ips = TvNetworkHelper.getWifiEndpoints().joinToString(", ") { it.ip }.ifBlank { "<TV_IP>" }
        val adbCmd = TvDriverBridge.buildAdbStarterCommand(this)
        val message = buildString {
            append("DuckyPad TV registers a genuine Linux/Android USB HID Xbox controller (no keyboard/IME hack). Pick either one-time setup method:\n\n")
            append("OPTION A — Shizuku (Zero PC needed on Android TV 11+):\n")
            append("1. Install Shizuku on your TV.\n")
            append("2. Enable Developer Options → Wireless Debugging, pair Shizuku, and start it.\n")
            append("3. Click 'Authorize Shizuku USB Driver' in DuckyPad TV.\n\n")
            append("OPTION B — 1-Line ADB Shell (No extra TV app):\n")
            append("From a computer/phone on the same Wi-Fi, connect to TV ($ips):\n")
            append("adb connect $ips:5555\n")
            append("$adbCmd\n\n")
            append("OPTION C — Rooted TV Box:\n")
            append("Click 'Try Root (su)' right inside DuckyPad TV.\n\n")
            append("Once mounted, DuckStation, RetroArch, PPSSPP & Android TV games detect 'DuckyPad USB Gamepad P1/P2' like a physical plugged-in controller!")
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("USB Controller Driver Setup")
            .setMessage(message)
            .setPositiveButton("Copy ADB Command") { _, _ ->
                try {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("DuckyPad ADB", adbCmd))
                    Toast.makeText(this, "ADB command copied to TV clipboard.", Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                }
            }
            .setNegativeButton("Refresh Status") { _, _ ->
                TvDriverBridge.refreshAuto(this)
                refreshUi()
            }
            .create()
        dialog.show()
    }

    private fun sectionLabel(title: String) = TextView(this).apply {
        text = title
        textSize = 10f
        letterSpacing = 0.12f
        setTextColor(yellow)
        typeface = Typeface.DEFAULT_BOLD
    }

    private fun tvButton(label: String, primary: Boolean, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            isFocusable = true
            isFocusableInTouchMode = false
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setTextColor(if (primary) Color.rgb(18, 24, 38) else brightInk)
            background = focusableButtonDrawable(
                normalColor = if (primary) yellow else Color.rgb(28, 44, 74),
                focusedColor = if (primary) Color.rgb(255, 232, 134) else Color.rgb(46, 72, 118)
            )
            setOnClickListener { onClick() }
        }

    private fun buttonParams(topDp: Int = 6) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        dp(40)
    ).apply { topMargin = dp(topDp) }

    private fun boxDrawable(color: Int, radiusDp: Int, strokeColor: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        setStroke(dp(1), strokeColor)
    }

    private fun focusableButtonDrawable(normalColor: Int, focusedColor: Int): StateListDrawable {
        val focused = GradientDrawable().apply {
            setColor(focusedColor)
            cornerRadius = dp(10).toFloat()
            setStroke(dp(3), yellow)
        }
        val normal = GradientDrawable().apply {
            setColor(normalColor)
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), Color.rgb(58, 82, 122))
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_pressed), focused)
            addState(intArrayOf(), normal)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
