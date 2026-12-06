package com.mrcuriousmind.duckypad.tv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * 10-foot Android TV Host & Pairing UI (Wi-Fi only, no USB tethering).
 */
class TvMainActivity : Activity() {
    private val bg = Color.rgb(10, 16, 29)
    private val card = Color.rgb(20, 31, 51)
    private val yellow = Color.rgb(255, 214, 83)
    private val green = Color.rgb(114, 230, 164)
    private val brightInk = Color.rgb(244, 247, 255)
    private val muted = Color.rgb(153, 170, 198)

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var addressView: TextView
    private lateinit var pinView: TextView
    private lateinit var phoneStatusView: TextView
    private lateinit var imeStatusView: TextView
    private lateinit var modeToggleButton: Button
    private lateinit var stickDpadButton: Button
    private lateinit var previewView: TvLivePreviewView

    private val stateListener: () -> Unit = {
        handler.post { refreshUi() }
    }

    private val periodicRefresh = object : Runnable {
        override fun run() {
            refreshUi()
            handler.postDelayed(this, 2000L)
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
        refreshUi()
        handler.postDelayed(periodicRefresh, 2000L)
    }

    override fun onPause() {
        TvHostState.removeListener(stateListener)
        handler.removeCallbacks(periodicRefresh)
        super.onPause()
    }

    private fun buildLayout() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(28), dp(22), dp(28), dp(22))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(18, 30, 52), bg)
            )
        }

        // Left Control & Pairing Column
        val leftScroll = ScrollView(this).apply {
            isFillViewport = true
        }
        val leftCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, dp(14), 0)
        }
        leftScroll.addView(leftCol)

        val header = TextView(this).apply {
            text = "🦆  DuckyPad TV"
            textSize = 26f
            setTextColor(yellow)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        }
        leftCol.addView(header)

        val sub = TextView(this).apply {
            text = "Wi-Fi Only · Control Android TV games & emulators from your phone"
            textSize = 13f
            setTextColor(muted)
            setPadding(0, dp(2), 0, dp(12))
        }
        leftCol.addView(sub)

        val infoCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = boxDrawable(card, 16, Color.rgb(52, 72, 106))
        }
        leftCol.addView(infoCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        infoCard.addView(sectionLabel("TV WI-FI ADDRESS (AUTO-DISCOVERED ON SAME WI-FI)"))
        addressView = TextView(this).apply {
            textSize = 14f
            setTextColor(brightInk)
            typeface = Typeface.MONOSPACE
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = boxDrawable(Color.rgb(10, 19, 34), 10, Color.rgb(45, 64, 96))
        }
        infoCard.addView(addressView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
            bottomMargin = dp(10)
        })

        infoCard.addView(sectionLabel("SIX-DIGIT PAIRING PIN"))
        pinView = TextView(this).apply {
            textSize = 28f
            letterSpacing = 0.25f
            gravity = Gravity.CENTER
            setTextColor(yellow)
            typeface = Typeface.create("monospace", Typeface.BOLD)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = boxDrawable(Color.rgb(10, 19, 34), 10, Color.rgb(45, 64, 96))
        }
        infoCard.addView(pinView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })

        phoneStatusView = TextView(this).apply {
            textSize = 14f
            setTextColor(yellow)
            setPadding(0, dp(12), 0, dp(3))
        }
        leftCol.addView(phoneStatusView)

        imeStatusView = TextView(this).apply {
            textSize = 12f
            setTextColor(muted)
            setPadding(0, 0, 0, dp(10))
        }
        leftCol.addView(imeStatusView)

        val enableImeBtn = tvButton("1. Enable DuckyPad TV Keyboard", primary = true) {
            try {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            } catch (_: Exception) {
                Toast.makeText(this, "Open TV Settings → System → Keyboard to enable DuckyPad Wi-Fi Gamepad.", Toast.LENGTH_LONG).show()
            }
        }
        leftCol.addView(enableImeBtn, buttonParams())

        val pickImeBtn = tvButton("2. Set Active Keyboard (Gamepad IME)", primary = false) {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        }
        leftCol.addView(pickImeBtn, buttonParams())

        modeToggleButton = tvButton("", primary = false) {
            TvHostState.tvMenuMode = !TvHostState.tvMenuMode
            refreshUi()
        }
        leftCol.addView(modeToggleButton, buttonParams())

        stickDpadButton = tvButton("", primary = false) {
            TvHostState.stickToDpad = !TvHostState.stickToDpad
            refreshUi()
        }
        leftCol.addView(stickDpadButton, buttonParams())

        val newPinBtn = tvButton("Generate New Pairing PIN", primary = false) {
            TvServerManager.regeneratePinAndDropClient()
            refreshUi()
        }
        leftCol.addView(newPinBtn, buttonParams())

        // Right Column: Live Gamepad Tester & Tips
        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }

        previewView = TvLivePreviewView(this)
        rightCol.addView(previewView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val tips = TextView(this).apply {
            text = "How to play on Android TV:\n" +
                "1) Connect your TV and phone to the same Wi-Fi (Wi-Fi only — no USB tethering).\n" +
                "2) Enable & select 'DuckyPad Wi-Fi Gamepad' as your TV keyboard.\n" +
                "3) In the mobile app (or Safari at the TV address above), select '${Build.MODEL ?: "Android TV"}' and enter the 6-digit PIN.\n" +
                "4) Switch to DuckStation / RetroArch / TV game and map buttons!"
            textSize = 12f
            setTextColor(muted)
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = boxDrawable(card, 16, Color.rgb(48, 65, 94))
        }
        rightCol.addView(tips, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })

        root.addView(leftScroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.95f))
        root.addView(rightCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f))
        setContentView(root)
        enableImeBtn.requestFocus()
    }

    private fun refreshUi() {
        addressView.text = TvNetworkHelper.buildWifiAddressSummary(47821)
        pinView.text = TvHostState.pin

        if (TvHostState.isPhoneConnected) {
            phoneStatusView.text = "●  ${TvHostState.connectedClientLabel} connected over Wi-Fi"
            phoneStatusView.setTextColor(green)
        } else {
            phoneStatusView.text = "●  Waiting for mobile controller over Wi-Fi…"
            phoneStatusView.setTextColor(yellow)
        }

        val imeEnabled = isImeEnabled()
        val imeSelected = isImeActive()
        imeStatusView.text = when {
            imeSelected -> "●  DuckyPad Wi-Fi Gamepad keyboard is ACTIVE"
            imeEnabled -> "●  Keyboard enabled — tap step 2 above to set it active"
            else -> "●  Tap step 1 above to enable DuckyPad Wi-Fi Gamepad"
        }
        imeStatusView.setTextColor(if (imeSelected) green else muted)

        modeToggleButton.text = if (TvHostState.tvMenuMode) {
            "Input Mode: TV Remote (A=Select, B=Back)"
        } else {
            "Input Mode: Gamepad (Button A / B)"
        }
        stickDpadButton.text = if (TvHostState.stickToDpad) {
            "Left Stick → D-Pad Keys: ON"
        } else {
            "Left Stick → D-Pad Keys: OFF"
        }

        previewView.invalidate()
    }

    private fun isImeEnabled(): Boolean {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return false
        return imm.enabledInputMethodList.any { it.packageName == packageName }
    }

    private fun isImeActive(): Boolean {
        return try {
            val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            current?.contains(packageName) == true
        } catch (_: Exception) {
            TvHostState.imeReady
        }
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
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setTextColor(if (primary) Color.rgb(24, 30, 44) else brightInk)
            background = focusableButtonDrawable(
                normalColor = if (primary) yellow else Color.rgb(32, 48, 76),
                focusedColor = if (primary) Color.rgb(255, 232, 130) else Color.rgb(52, 76, 118)
            )
            setOnClickListener { onClick() }
        }

    private fun buttonParams() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        dp(42)
    ).apply { topMargin = dp(7) }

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
            setStroke(dp(1), Color.rgb(62, 85, 122))
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_pressed), focused)
            addState(intArrayOf(), normal)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
