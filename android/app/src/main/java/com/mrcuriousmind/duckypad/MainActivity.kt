package com.mrcuriousmind.duckypad

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val client by lazy {
        OkHttpClient.Builder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private var socket: WebSocket? = null
    private var controllerView: NativeGamepadView? = null
    private var connected = false
    private var hasPairedCurrentSession = false
    private var connectionMode = "wifi"
    private var preferredSlot = 0
    private var currentAssignedSlot = 1
    private var currentMaxPlayers = 2
    private var manualDisconnect = false
    private var activeAddress = ""
    private var activePin = ""
    private var activeHostName = ""
    private var activeHostPlatform = "windows"
    private var reconnectAttempt = 0
    private var lastPingId = 0L

    private val heartbeat = object : Runnable {
        override fun run() {
            val activeSocket = socket
            if (connected && activeSocket != null) {
                lastPingId = SystemClock.elapsedRealtime()
                send(JSONObject().put("type", "ping").put("id", lastPingId))
                handler.postDelayed(this, 1000L)
            }
        }
    }

    private val reconnectRunnable = Runnable {
        if (!manualDisconnect && activeAddress.isNotBlank() && activePin.isNotBlank()) {
            openWebSocket(activeAddress, activePin, connectionMode, isRetry = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        showConnectScreen()
    }

    private fun showConnectScreen(message: String? = null) {
        connected = false
        hasPairedCurrentSession = false
        controllerView = null
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        handler.removeCallbacks(heartbeat)
        handler.removeCallbacks(reconnectRunnable)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE

        val specs = ControllerConfigStore.loadSpecs(this)
        val theme = specs.theme
        window.statusBarColor = theme.bgBottom
        window.navigationBarColor = theme.bgBottom

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(14), dp(18), dp(24))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(theme.bgTop, theme.bgBottom)
            )
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(theme.bgBottom)
            addView(
                root,
                android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }

        // Top Brand Strip
        val topStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brandTitle = TextView(this).apply {
            text = "🦆  DuckyPad"
            textSize = 23f
            setTextColor(theme.accent)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        }
        val themeTag = TextView(this).apply {
            text = theme.title.uppercase()
            textSize = 10f
            letterSpacing = 0.08f
            setTextColor(theme.ink)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = rounded(theme.controlBottom, 99, theme.chassisRim)
        }
        topStrip.addView(brandTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        topStrip.addView(themeTag)
        root.addView(topStrip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Illustrated Mascot Hero Card
        val heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(14))
            background = rounded(theme.chassisFill, 20, theme.chassisRim)
        }
        val heroArt = DuckHeroView(this).apply { setTheme(theme) }
        heroCard.addView(heroArt, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(152)))

        val heroHeading = TextView(this).apply {
            text = "Your phone. Your custom gamepad."
            textSize = 17f
            setTextColor(theme.ink)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        val heroSub = TextView(this).apply {
            text = "Play Windows PC & Android TV games over Wi-Fi or PC USB cable.\nTune curves, themes, turbo & button placement freely."
            textSize = 11.5f
            setTextColor(theme.muted)
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(4), dp(6), 0)
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        heroCard.addView(heroHeading)
        heroCard.addView(heroSub)
        root.addView(
            heroCard,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12)
                bottomMargin = dp(12)
            }
        )

        // Two Illustrated Quick Studio Action Tiles
        val studioRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val layoutStudioBtn = Button(this).apply {
            text = "📐  Layout Studio\nMove, resize & presets"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.ink)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = rounded(theme.controlBottom, 14, theme.chassisRim)
            setOnClickListener { showOfflineCustomEditor() }
        }
        val controlsStudioBtn = Button(this).apply {
            text = "🎛️  Controls Settings\nCurves, themes & turbo"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.ink)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = rounded(theme.controlBottom, 14, theme.chassisRim)
            setOnClickListener {
                openControlsSettings { showConnectScreen(message) }
            }
        }
        studioRow.addView(layoutStudioBtn, LinearLayout.LayoutParams(0, dp(64), 1f).apply { rightMargin = dp(5) })
        studioRow.addView(controlsStudioBtn, LinearLayout.LayoutParams(0, dp(64), 1f).apply { leftMargin = dp(5) })
        root.addView(
            studioRow,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        )

        // Status / Error Banner (if any)
        if (message != null) {
            val alertBanner = TextView(this).apply {
                text = "⚠  $message"
                textSize = 12f
                setTextColor(Color.rgb(255, 198, 172))
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = rounded(Color.rgb(66, 30, 38), 12, Color.rgb(185, 88, 98))
            }
            root.addView(
                alertBanner,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(12)
                }
            )
        }

        // Main Pairing Card
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = rounded(theme.chassisFill, 18, theme.chassisRim)
        }
        root.addView(
            panel,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        )

        panel.addView(TextView(this).apply {
            text = "PAIR WITH YOUR PC OR TV"
            textSize = 11f
            letterSpacing = .12f
            setTextColor(theme.accent)
            typeface = Typeface.DEFAULT_BOLD
        })

        val prefs = getSharedPreferences("duckypad", Context.MODE_PRIVATE)
        connectionMode = prefs.getString("connectionMode", "wifi") ?: "wifi"

        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val wifiButton = Button(this).apply {
            text = "📶  WI-FI (PC & TV)"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        }
        val usbButton = Button(this).apply {
            text = "🔌  USB CABLE (PC)"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        }
        modeRow.addView(wifiButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply { rightMargin = dp(5) })
        modeRow.addView(usbButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(5) })
        panel.addView(modeRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(10) })

        val addrRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val addressInput = EditText(this).apply {
            setSingleLine(true)
            hint = "192.168.1.2:47821"
            setText(prefs.getString("address_$connectionMode", if (connectionMode == "wifi") prefs.getString("address", "") else ""))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_NEXT
            textSize = 14f
            setTextColor(theme.ink)
            setHintTextColor(Color.rgb(112, 130, 158))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(theme.bgBottom, 11, theme.chassisRim)
        }
        val pasteBtn = Button(this).apply {
            text = "Paste"
            isAllCaps = false
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.ink)
            background = rounded(theme.controlTop, 11, theme.chassisRim)
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString()?.trim()
                if (!clip.isNullOrBlank()) {
                    addressInput.setText(clip)
                    Toast.makeText(this@MainActivity, "Pasted address", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@MainActivity, "Clipboard is empty", Toast.LENGTH_SHORT).show()
                }
            }
        }
        addrRow.addView(addressInput, LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(6) })
        addrRow.addView(pasteBtn, LinearLayout.LayoutParams(dp(66), dp(48)))
        panel.addView(addrRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50)).apply { topMargin = dp(12) })

        val modeHelp = TextView(this).apply {
            textSize = 11f
            setTextColor(theme.muted)
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(8), dp(4), dp(2))
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        panel.addView(modeHelp)

        fun selectMode(mode: String, saveCurrent: Boolean = true) {
            if (saveCurrent) {
                prefs.edit().putString("address_$connectionMode", addressInput.text.toString().trim()).apply()
            }
            connectionMode = if (mode == "usb") "usb" else "wifi"
            prefs.edit().putString("connectionMode", connectionMode).apply()
            addressInput.setText(
                prefs.getString("address_$connectionMode", if (connectionMode == "wifi") prefs.getString("address", "") else "")
            )
            addressInput.hint = if (connectionMode == "usb")
                "USB tether IP  •  192.168.42.x:47821"
            else
                "PC or TV IP  •  192.168.1.2:47821"

            val selected = rounded(theme.accent, 11, theme.accent)
            val unselected = rounded(theme.controlBottom, 11, theme.chassisRim)
            wifiButton.background = if (connectionMode == "wifi") selected else unselected
            usbButton.background = if (connectionMode == "usb") selected else unselected
            wifiButton.setTextColor(if (connectionMode == "wifi") Color.rgb(24, 30, 44) else theme.ink)
            usbButton.setTextColor(if (connectionMode == "usb") Color.rgb(24, 30, 44) else theme.ink)
            modeHelp.text = if (connectionMode == "usb") {
                "USB cable mode works with Windows PC via Android USB tethering (TV uses Wi-Fi only)."
            } else {
                "Wi-Fi mode works with both Windows PC and Android TV on the same Wi-Fi network."
            }
        }
        wifiButton.setOnClickListener { selectMode("wifi") }
        usbButton.setOnClickListener { selectMode("usb") }
        selectMode(connectionMode, saveCurrent = false)

        val pinInput = EditText(this).apply {
            setSingleLine(true)
            hint = "000000  (6-Digit PIN)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_DONE
            setText(prefs.getString("pin", ""))
            textSize = 18f
            letterSpacing = .22f
            gravity = Gravity.CENTER
            setTextColor(theme.accent)
            setHintTextColor(Color.rgb(112, 130, 158))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(theme.bgBottom, 11, theme.chassisRim)
        }
        panel.addView(pinInput, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50)).apply { topMargin = dp(10) })

        preferredSlot = ControllerConfigStore.loadPreferredSlot(this)
        val slotRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val autoSlotBtn = Button(this).apply {
            text = "AUTO SLOT"
            isAllCaps = false
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
        }
        val p1SlotBtn = Button(this).apply {
            text = "PLAYER 1"
            isAllCaps = false
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
        }
        val p2SlotBtn = Button(this).apply {
            text = "PLAYER 2"
            isAllCaps = false
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
        }
        fun selectPreferredSlot(slot: Int) {
            preferredSlot = slot.coerceIn(0, 2)
            ControllerConfigStore.savePreferredSlot(this, preferredSlot)
            val p2Accent = Color.rgb(96, 206, 255)
            autoSlotBtn.background = rounded(if (preferredSlot == 0) theme.accent else theme.controlBottom, 10, if (preferredSlot == 0) theme.accent else theme.chassisRim)
            p1SlotBtn.background = rounded(if (preferredSlot == 1) theme.accent else theme.controlBottom, 10, if (preferredSlot == 1) theme.accent else theme.chassisRim)
            p2SlotBtn.background = rounded(if (preferredSlot == 2) p2Accent else theme.controlBottom, 10, if (preferredSlot == 2) p2Accent else theme.chassisRim)
            autoSlotBtn.setTextColor(if (preferredSlot == 0) Color.rgb(24, 30, 44) else theme.ink)
            p1SlotBtn.setTextColor(if (preferredSlot == 1) Color.rgb(24, 30, 44) else theme.ink)
            p2SlotBtn.setTextColor(if (preferredSlot == 2) Color.rgb(24, 30, 44) else p2Accent)
        }
        autoSlotBtn.setOnClickListener { selectPreferredSlot(0) }
        p1SlotBtn.setOnClickListener { selectPreferredSlot(1) }
        p2SlotBtn.setOnClickListener { selectPreferredSlot(2) }
        slotRow.addView(autoSlotBtn, LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(4) })
        slotRow.addView(p1SlotBtn, LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(4) })
        slotRow.addView(p2SlotBtn, LinearLayout.LayoutParams(0, dp(38), 1f))
        panel.addView(slotRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40)).apply { topMargin = dp(10) })
        selectPreferredSlot(preferredSlot)

        val connectButton = Button(this).apply {
            text = "CONNECT & PLAY"
            isAllCaps = false
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(24, 30, 44))
            background = rounded(theme.accent, 13)
            setOnClickListener {
                connectToHost(addressInput.text.toString(), pinInput.text.toString(), connectionMode)
            }
        }
        panel.addView(connectButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply { topMargin = dp(14) })
        pinInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                connectToHost(addressInput.text.toString(), pinInput.text.toString(), connectionMode)
                true
            } else false
        }

        // Nearby Auto-Discovered Devices Card + Recent Hosts
        val discoverPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rounded(theme.chassisFill, 18, theme.chassisRim)
        }
        root.addView(
            discoverPanel,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        )

        val discoverHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val discoverTitle = TextView(this).apply {
            text = "📡  NEARBY PC & TV RADAR"
            textSize = 11f
            letterSpacing = .12f
            setTextColor(theme.accent)
            typeface = Typeface.DEFAULT_BOLD
        }
        val scanBtn = Button(this).apply {
            text = "Rescan"
            isAllCaps = false
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.ink)
            background = rounded(theme.controlTop, 9, theme.chassisRim)
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        discoverHeader.addView(discoverTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        discoverHeader.addView(scanBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(34)))
        discoverPanel.addView(discoverHeader)

        val scanStatus = TextView(this).apply {
            text = "Scanning Wi-Fi & local links for DuckyPad hosts…"
            textSize = 11f
            setTextColor(theme.muted)
            setPadding(0, dp(6), 0, dp(4))
        }
        discoverPanel.addView(scanStatus)

        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        discoverPanel.addView(listBox)

        fun addHostTile(icon: String, titleStr: String, subtitleStr: String, targetAddr: String, targetMode: String, targetName: String, targetPlatform: String) {
            val btn = Button(this).apply {
                text = "$icon  $titleStr\n$subtitleStr"
                isAllCaps = false
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                textSize = 12f
                setTextColor(theme.ink)
                setPadding(dp(12), dp(9), dp(12), dp(9))
                background = rounded(theme.bgBottom, 11, theme.chassisRim)
                setOnClickListener {
                    activeHostName = targetName
                    activeHostPlatform = targetPlatform
                    selectMode(targetMode, saveCurrent = false)
                    addressInput.setText(targetAddr)
                    pinInput.requestFocus()
                    Toast.makeText(this@MainActivity, "Selected $titleStr — enter 6-digit PIN", Toast.LENGTH_SHORT).show()
                }
            }
            listBox.addView(
                btn,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(6)
                }
            )
        }

        val recents = ControllerConfigStore.loadRecentHosts(this)

        fun triggerScan() {
            scanBtn.isEnabled = false
            scanStatus.text = "Scanning Wi-Fi for PC & Android TV hosts…"
            listBox.removeAllViews()
            thread(name = "DuckyPadLanScan") {
                val hosts = LanScanner.scan(1050)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    scanBtn.isEnabled = true
                    listBox.removeAllViews()
                    if (hosts.isEmpty()) {
                        scanStatus.text = if (recents.isNotEmpty()) {
                            "No active broadcast found yet. Recent devices:"
                        } else {
                            "No host detected yet. Open DuckyPad on PC or TV on the same Wi-Fi, then tap Rescan."
                        }
                        for (r in recents) {
                            val icon = if (r.platform == "tv") "📺" else "🖥️"
                            addHostTile(icon, "${r.name} (Recent)", "${r.mode.uppercase()} · ${r.address}", r.address, r.mode, r.name, r.platform)
                        }
                    } else {
                        scanStatus.text = "Tap any discovered host below to auto-fill:"
                        for (host in hosts) {
                            val icon = if (host.platform == "tv") "📺" else "🖥️"
                            val slots = buildList<String> {
                                if (host.p1Connected) add("P1")
                                if (host.p2Connected) add("P2")
                            }
                            val slotNote = if (host.maxPlayers > 1) {
                                if (slots.isEmpty()) "0/2 open" else "${slots.size}/2 (${slots.joinToString("+")})"
                            } else {
                                if (host.p1Connected) "1P Busy" else "1P Open"
                            }
                            val desc = if (host.platform == "tv") {
                                "Android TV · Wi-Fi only · $slotNote · ${host.ip}:${host.port}"
                            } else {
                                "Windows PC · ${host.label} · $slotNote · ${host.ip}:${host.port}"
                            }
                            val mode = if (host.usb && !host.wifiOnly) "usb" else "wifi"
                            addHostTile(icon, host.name, desc, "${host.ip}:${host.port}", mode, host.name, host.platform)
                        }
                    }
                }
            }
        }
        scanBtn.setOnClickListener { triggerScan() }
        triggerScan()

        val footerNote = TextView(this).apply {
            text = "DuckyPad Mobile v2.2 · Zero telemetry · 2P Multi-Control"
            textSize = 11f
            setTextColor(theme.muted)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(8), dp(6))
        }
        root.addView(footerNote)

        setContentView(scroll)
    }

    private fun openControlsSettings(onSaved: ((ControllerSpecs) -> Unit)? = null) {
        val current = controllerView?.getSpecs() ?: ControllerConfigStore.loadSpecs(this)
        ControlsSettingsDialog.show(this, current) { updated ->
            controllerView?.updateSpecs(updated)
            if (controllerView != null) {
                if (updated.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            onSaved?.invoke(updated)
        }
    }

    private fun showOfflineCustomEditor() {
        enterFullscreenLandscape(ControllerConfigStore.loadSpecs(this).keepScreenOn)
        val view = NativeGamepadView(
            context = this,
            connectionMode = connectionMode,
            sendMessage = {},
            sendProfile = {},
            onOpenSpecs = { openControlsSettings() },
            onPulseHaptic = {},
            disconnect = { showConnectScreen() }
        ).apply {
            setPreviewOnly(true)
        }
        attachInsets(view)
        controllerView = view
        setContentView(view)
    }

    private fun connectToHost(rawAddress: String, rawPin: String, mode: String) {
        val pin = rawPin.trim()
        if (!Regex("^\\d{6}$").matches(pin)) {
            Toast.makeText(this, "Enter the six-digit PIN shown on your PC or TV.", Toast.LENGTH_LONG).show()
            return
        }

        val addressLines = rawAddress.lines().map { it.trim() }.filter { it.isNotBlank() }
        val expectedLabel = if (mode == "usb") "USB tethering:" else "Wi-Fi:"
        val containsAddressLabels = addressLines.any {
            it.startsWith("Wi-Fi:", ignoreCase = true) ||
                it.startsWith("USB tethering:", ignoreCase = true) ||
                it.startsWith("Ethernet:", ignoreCase = true)
        }
        val matchingAddress = addressLines.firstOrNull {
            it.startsWith(expectedLabel, ignoreCase = true)
        }
        if (containsAddressLabels && matchingAddress == null) {
            val message = if (mode == "usb")
                "No USB tethering address is listed yet. Enable USB tethering, then wait for the Windows address list to refresh."
            else
                "No Wi-Fi address is listed by the host. Connect both devices to the same Wi-Fi network."
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            return
        }
        var address = (matchingAddress ?: addressLines.firstOrNull() ?: "").trim()
        address = when {
            address.contains("http://", ignoreCase = true) -> address.substringAfter("http://", address).trim()
            address.contains("https://", ignoreCase = true) -> address.substringAfter("https://", address).trim()
            else -> address
        }.trimEnd('/')
        if (address.isBlank()) {
            Toast.makeText(this, "Enter or tap a host address first.", Toast.LENGTH_LONG).show()
            return
        }
        if (!address.contains(":")) address += ":47821"
        if (!Regex("^[A-Za-z0-9.-]+:[0-9]{1,5}$").matches(address)) {
            Toast.makeText(this, "Use an address like 192.168.1.2:47821", Toast.LENGTH_LONG).show()
            return
        }

        val port = address.substringAfterLast(':').toIntOrNull()
        if (port == null || port !in 1..65535) {
            Toast.makeText(this, "The server port is invalid.", Toast.LENGTH_LONG).show()
            return
        }

        getSharedPreferences("duckypad", Context.MODE_PRIVATE).edit()
            .putString("address", address)
            .putString("address_$mode", address)
            .putString("pin", pin)
            .putString("connectionMode", mode)
            .apply()

        activeAddress = address
        activePin = pin
        reconnectAttempt = 0
        hasPairedCurrentSession = false
        manualDisconnect = false

        openWebSocket(address, pin, mode, isRetry = false)
        Toast.makeText(this, "Connecting to $address…", Toast.LENGTH_SHORT).show()
    }

    private fun openWebSocket(address: String, pin: String, mode: String, isRetry: Boolean) {
        socket?.close(1000, "Reconnecting")
        socket = null
        connected = false

        val request = Request.Builder().url("ws://$address/ws").build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (socket !== webSocket) return
                val deviceId = ControllerConfigStore.getOrCreateDeviceId(this@MainActivity)
                webSocket.send(
                    JSONObject()
                        .put("type", "pair")
                        .put("pin", pin)
                        .put("client", "android")
                        .put("player", preferredSlot)
                        .put("deviceId", deviceId)
                        .toString()
                )
            }

            override fun onMessage(webSocket: WebSocket, textMessage: String) {
                if (socket !== webSocket) return
                val message = try { JSONObject(textMessage) } catch (_: Exception) { return }
                when (message.optString("type")) {
                    "paired" -> runOnUiThread {
                        if (socket !== webSocket) return@runOnUiThread
                        connected = true
                        hasPairedCurrentSession = true
                        reconnectAttempt = 0
                        val host = message.optString("host", activeHostPlatform)
                        val hostName = message.optString("hostName", activeHostName.ifBlank { address })
                        val wifiOnly = message.optBoolean("wifiOnly", false)
                        val assignedSlot = message.optInt("player", 1).coerceIn(1, 2)
                        val maxPlayers = message.optInt("maxPlayers", if (wifiOnly) 1 else 2).coerceIn(1, 2)
                        currentAssignedSlot = assignedSlot
                        currentMaxPlayers = maxPlayers
                        ControllerConfigStore.recordRecentHost(
                            this@MainActivity,
                            RecentHost(hostName, address, host, if (wifiOnly) "wifi" else mode)
                        )
                        if (controllerView == null) {
                            showController(ControllerConfigStore.loadProfile(this@MainActivity), host, wifiOnly, assignedSlot, maxPlayers)
                        } else {
                            controllerView?.setHostInfo(host, wifiOnly)
                            controllerView?.setPlayerSlot(assignedSlot, maxPlayers)
                            controllerView?.setConnectionState(true, "CONNECTED")
                        }
                        send(JSONObject().put("type", "profile").put("profile", ControllerConfigStore.loadProfile(this@MainActivity)))
                        handler.removeCallbacks(heartbeat)
                        handler.postDelayed(heartbeat, 1000L)
                    }
                    "slot_assigned" -> runOnUiThread {
                        if (socket !== webSocket) return@runOnUiThread
                        val assignedSlot = message.optInt("player", currentAssignedSlot).coerceIn(1, 2)
                        val maxPlayers = message.optInt("maxPlayers", currentMaxPlayers).coerceIn(1, 2)
                        val changed = assignedSlot != currentAssignedSlot
                        currentAssignedSlot = assignedSlot
                        currentMaxPlayers = maxPlayers
                        controllerView?.setPlayerSlot(assignedSlot, maxPlayers)
                        if (changed) {
                            Toast.makeText(this@MainActivity, "Now controlling Player $assignedSlot", Toast.LENGTH_SHORT).show()
                        }
                    }
                    "pong" -> {
                        val id = message.optLong("id", -1L)
                        if (id > 0L) {
                            val elapsed = (SystemClock.elapsedRealtime() - id).coerceAtLeast(0L)
                            runOnUiThread { controllerView?.setNetworkRtt(elapsed) }
                        }
                    }
                    "rumble" -> {
                        val large = message.optInt("large", 0)
                        val small = message.optInt("small", 0)
                        runOnUiThread { handleRumble(large, small) }
                    }
                    "error" -> runOnUiThread {
                        disconnectSocket()
                        showConnectScreen(message.optString("message", "Pairing was rejected."))
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (socket !== webSocket) return
                runOnUiThread {
                    if (manualDisconnect) return@runOnUiThread
                    connected = false
                    socket = null
                    handler.removeCallbacks(heartbeat)
                    if (hasPairedCurrentSession && reconnectAttempt < 6) {
                        scheduleReconnect()
                    } else {
                        val route = if (mode == "usb") "USB tethering cable" else "Wi-Fi"
                        showConnectScreen("Could not connect over $route. Check the host address, PIN, and Windows Firewall.")
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (socket !== webSocket) return
                runOnUiThread {
                    if (manualDisconnect) return@runOnUiThread
                    connected = false
                    socket = null
                    handler.removeCallbacks(heartbeat)
                    if (hasPairedCurrentSession && reconnectAttempt < 6) {
                        scheduleReconnect()
                    } else {
                        showConnectScreen("Disconnected from host.")
                    }
                }
            }
        })
        if (isRetry) {
            controllerView?.setConnectionState(false, "RETRY…")
        }
    }

    private fun scheduleReconnect() {
        reconnectAttempt++
        val delayMs = minOf(4000L, 500L shl (reconnectAttempt - 1))
        controllerView?.setConnectionState(false, "RETRY #$reconnectAttempt")
        handler.removeCallbacks(reconnectRunnable)
        handler.postDelayed(reconnectRunnable, delayMs)
    }

    private fun enterFullscreenLandscape(keepAwake: Boolean) {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        if (keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            )
    }

    private fun attachInsets(view: NativeGamepadView) {
        view.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val cutout = insets.displayCutout
                if (cutout != null) {
                    view.setSafeInsets(
                        cutout.safeInsetLeft,
                        cutout.safeInsetTop,
                        cutout.safeInsetRight,
                        cutout.safeInsetBottom
                    )
                }
            }
            insets
        }
        view.requestApplyInsets()
    }

    private fun showController(
        initialProfile: String,
        hostPlatform: String,
        wifiOnly: Boolean,
        assignedSlot: Int = 1,
        maxPlayers: Int = 2
    ) {
        val specs = ControllerConfigStore.loadSpecs(this)
        enterFullscreenLandscape(specs.keepScreenOn)
        val view = NativeGamepadView(
            context = this,
            connectionMode = connectionMode,
            sendMessage = ::send,
            sendProfile = { profile ->
                send(JSONObject().put("type", "profile").put("profile", profile))
            },
            onOpenSpecs = { openControlsSettings() },
            onPulseHaptic = { level ->
                val dur = when (level) {
                    3 -> 22L
                    2 -> 14L
                    else -> 7L
                }
                val amp = when (level) {
                    3 -> 145
                    2 -> 95
                    else -> 55
                }
                pulseVibration(dur, amp)
            },
            disconnect = {
                disconnectSocket()
                showConnectScreen()
            },
            onSwitchPlayer = {
                val target = if (currentAssignedSlot == 1) 2 else 1
                send(JSONObject().put("type", "switch_player").put("player", target))
            }
        ).also {
            it.setProfile(initialProfile)
            it.setHostInfo(hostPlatform, wifiOnly)
            it.setPlayerSlot(assignedSlot, maxPlayers)
            it.setConnectionState(true, "CONNECTED")
        }
        attachInsets(view)
        controllerView = view
        setContentView(view)
    }

    private fun handleRumble(large: Int, small: Int) {
        val specs = controllerView?.getSpecs() ?: return
        if (!specs.rumbleSync) return
        val strength = max(large, small)
        if (strength < 16) return
        val scaled = ((strength / 255f) * 235f * specs.rumbleIntensity).roundToInt().coerceIn(24, 255)
        controllerView?.pulseRumbleGlow(strength / 255f)
        pulseVibration(45L, scaled)
    }

    private fun pulseVibration(durationMs: Long, amplitude: Int) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, amplitude.coerceIn(1, 255)))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        } catch (_: Exception) {
        }
    }

    private fun send(message: JSONObject) {
        if (connected) socket?.send(message.toString())
    }

    private fun disconnectSocket() {
        manualDisconnect = true
        connected = false
        hasPairedCurrentSession = false
        activeAddress = ""
        activePin = ""
        handler.removeCallbacks(heartbeat)
        handler.removeCallbacks(reconnectRunnable)
        controllerView?.releaseAll()
        controllerView = null
        socket?.close(1000, "Disconnected by user")
        socket = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun rounded(color: Int, radius: Int, stroke: Int? = null) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onPause() {
        controllerView?.releaseAll()
        super.onPause()
    }

    @Deprecated("Use the system back gesture")
    override fun onBackPressed() {
        if (connected || controllerView != null) {
            disconnectSocket()
            showConnectScreen()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        disconnectSocket()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
        super.onDestroy()
    }
}
