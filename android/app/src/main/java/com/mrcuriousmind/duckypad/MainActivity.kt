package com.mrcuriousmind.duckypad

import android.app.Activity
import android.app.AlertDialog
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
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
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
    private val background = Color.rgb(10, 16, 29)
    private val card = Color.rgb(20, 31, 51)
    private val yellow = Color.rgb(255, 214, 83)
    private val brightInk = Color.rgb(244, 247, 255)
    private val muted = Color.rgb(153, 170, 198)
    private val green = Color.rgb(114, 230, 164)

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
    private var manualDisconnect = false
    private var activeAddress = ""
    private var activePin = ""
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
        window.statusBarColor = background
        window.navigationBarColor = background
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

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(22), dp(20), dp(24))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(17, 29, 49), this@MainActivity.background)
            )
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(this@MainActivity.background)
            addView(
                root,
                android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val brand = TextView(this).apply {
            text = "🦆  DuckyPad"
            textSize = 28f
            setTextColor(yellow)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        root.addView(brand, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(58)))

        val subtitle = TextView(this).apply {
            text = "PC & Android TV wireless gamepad · Customizable layout & specs"
            textSize = 13f
            setTextColor(muted)
            gravity = Gravity.CENTER
        }
        root.addView(subtitle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(18))
            background = rounded(card, dp(18), Color.rgb(49, 67, 96))
        }
        root.addView(
            panel,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(18)
                bottomMargin = dp(12)
            }
        )

        val heading = TextView(this).apply {
            text = "CHOOSE HOW TO CONNECT"
            textSize = 11f
            letterSpacing = .12f
            setTextColor(yellow)
            typeface = Typeface.DEFAULT_BOLD
        }
        panel.addView(heading)

        val prefs = getSharedPreferences("duckypad", Context.MODE_PRIVATE)
        connectionMode = prefs.getString("connectionMode", "wifi") ?: "wifi"

        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val wifiButton = Button(this).apply {
            text = "WI-FI (PC & TV)"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        }
        val usbButton = Button(this).apply {
            text = "USB CABLE (PC)"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        }
        modeRow.addView(wifiButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply { rightMargin = dp(5) })
        modeRow.addView(usbButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(5) })
        panel.addView(modeRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(10) })

        val addressInput = EditText(this).apply {
            setSingleLine(true)
            hint = "PC or TV Wi-Fi address  •  192.168.1.2:47821"
            setText(prefs.getString("address_$connectionMode", if (connectionMode == "wifi") prefs.getString("address", "") else ""))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_NEXT
            textSize = 14f
            setTextColor(brightInk)
            setHintTextColor(Color.rgb(112, 130, 158))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(Color.rgb(10, 19, 34), dp(12), Color.rgb(55, 75, 108))
        }
        panel.addView(addressInput, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50)).apply { topMargin = dp(12) })

        val modeHelp = TextView(this).apply {
            textSize = 11f
            setTextColor(muted)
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
                "USB tether PC address  •  192.168.42.x:47821"
            else
                "PC or TV Wi-Fi address  •  192.168.1.2:47821"

            val selected = rounded(yellow, dp(12), yellow)
            val unselected = rounded(Color.rgb(26, 42, 65), dp(12), Color.rgb(55, 75, 108))
            wifiButton.background = if (connectionMode == "wifi") selected else unselected
            usbButton.background = if (connectionMode == "usb") selected else unselected
            wifiButton.setTextColor(if (connectionMode == "wifi") Color.rgb(30, 37, 52) else brightInk)
            usbButton.setTextColor(if (connectionMode == "usb") Color.rgb(30, 37, 52) else brightInk)
            modeHelp.text = if (connectionMode == "usb") {
                "USB cable mode works with Windows PC via Android USB tethering (not available for TV). Plug in a data cable and enable USB tethering."
            } else {
                "Wi-Fi mode connects to DuckyPad on Windows PC or Android TV on the same Wi-Fi network."
            }
        }
        wifiButton.setOnClickListener { selectMode("wifi") }
        usbButton.setOnClickListener { selectMode("usb") }
        selectMode(connectionMode, saveCurrent = false)

        val pinInput = EditText(this).apply {
            setSingleLine(true)
            hint = "Six-digit pairing PIN"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_DONE
            setText(prefs.getString("pin", ""))
            textSize = 17f
            letterSpacing = .18f
            gravity = Gravity.CENTER
            setTextColor(brightInk)
            setHintTextColor(Color.rgb(112, 130, 158))
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = rounded(Color.rgb(10, 19, 34), dp(12), Color.rgb(55, 75, 108))
        }
        panel.addView(pinInput, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50)).apply { topMargin = dp(10) })

        val connectButton = Button(this).apply {
            text = "CONNECT"
            isAllCaps = false
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(30, 37, 52))
            background = rounded(yellow, dp(13))
            setOnClickListener {
                connectToHost(addressInput.text.toString(), pinInput.text.toString(), connectionMode)
            }
        }
        panel.addView(connectButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50)).apply { topMargin = dp(14) })
        pinInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                connectToHost(addressInput.text.toString(), pinInput.text.toString(), connectionMode)
                true
            } else false
        }

        // Nearby Auto-Discovered Hosts Card
        val discoverPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = rounded(card, dp(18), Color.rgb(49, 67, 96))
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
            text = "NEARBY PC & TV ON WI-FI"
            textSize = 11f
            letterSpacing = .12f
            setTextColor(yellow)
            typeface = Typeface.DEFAULT_BOLD
        }
        val scanBtn = Button(this).apply {
            text = "Scan"
            isAllCaps = false
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(brightInk)
            background = rounded(Color.rgb(32, 50, 80), dp(9), Color.rgb(70, 92, 128))
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        discoverHeader.addView(discoverTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        discoverHeader.addView(scanBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(34)))
        discoverPanel.addView(discoverHeader)

        val scanStatus = TextView(this).apply {
            text = "Scanning local Wi-Fi for DuckyPad hosts…"
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(6), 0, dp(6))
        }
        discoverPanel.addView(scanStatus)

        val listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        discoverPanel.addView(listBox)

        fun triggerScan() {
            scanBtn.isEnabled = false
            scanStatus.text = "Scanning Wi-Fi & local adapters…"
            listBox.removeAllViews()
            thread(name = "DuckyPadLanScan") {
                val hosts = LanScanner.scan(1050)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    scanBtn.isEnabled = true
                    listBox.removeAllViews()
                    if (hosts.isEmpty()) {
                        scanStatus.text = "No host auto-detected yet. Make sure DuckyPad is open on your PC or TV, or type its IP above."
                    } else {
                        scanStatus.text = "Tap a device below to fill its address:"
                        for (host in hosts) {
                            val icon = if (host.platform == "tv") "📺" else "🖥️"
                            val platText = if (host.platform == "tv") "Android TV · Wi-Fi only" else "Windows PC · ${host.label}"
                            val btn = Button(this).apply {
                                text = "$icon  ${host.name}  ($platText)\n${host.ip}:${host.port}"
                                isAllCaps = false
                                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                                textSize = 12f
                                setTextColor(brightInk)
                                setPadding(dp(12), dp(8), dp(12), dp(8))
                                background = rounded(Color.rgb(12, 22, 38), dp(11), Color.rgb(55, 76, 112))
                                setOnClickListener {
                                    selectMode(if (host.usb && !host.wifiOnly) "usb" else "wifi", saveCurrent = false)
                                    addressInput.setText("${host.ip}:${host.port}")
                                    pinInput.requestFocus()
                                    Toast.makeText(this@MainActivity, "Selected ${host.name}. Enter PIN to connect.", Toast.LENGTH_SHORT).show()
                                }
                            }
                            listBox.addView(
                                btn,
                                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                                    topMargin = dp(6)
                                }
                            )
                        }
                    }
                }
            }
        }
        scanBtn.setOnClickListener { triggerScan() }
        triggerScan()

        // Customize Layout & Specs Offline Button
        val customizeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val layoutEditorBtn = Button(this).apply {
            text = "✎ Customize Placement"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(brightInk)
            background = rounded(Color.rgb(28, 43, 68), dp(11), Color.rgb(66, 88, 124))
            setOnClickListener { showOfflineCustomEditor() }
        }
        val specsEditorBtn = Button(this).apply {
            text = "⚙ Controller Specs"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(brightInk)
            background = rounded(Color.rgb(28, 43, 68), dp(11), Color.rgb(66, 88, 124))
            setOnClickListener { showSpecsDialog() }
        }
        customizeRow.addView(layoutEditorBtn, LinearLayout.LayoutParams(0, dp(44), 1f).apply { rightMargin = dp(5) })
        customizeRow.addView(specsEditorBtn, LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(5) })
        root.addView(customizeRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)))

        val status = TextView(this).apply {
            text = message ?: "Free • Native controls • Custom placement & specs • PC + TV"
            textSize = 12f
            setTextColor(if (message == null) muted else Color.rgb(255, 170, 140))
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(12), dp(8), dp(8))
        }
        root.addView(status, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        setContentView(scroll)
    }

    private fun showOfflineCustomEditor() {
        enterFullscreenLandscape()
        val view = NativeGamepadView(
            context = this,
            connectionMode = connectionMode,
            sendMessage = {},
            sendProfile = {},
            onOpenSpecs = { showSpecsDialog() },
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
                webSocket.send(JSONObject().put("type", "pair").put("pin", pin).put("client", "android").toString())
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
                        val host = message.optString("host", "windows")
                        val wifiOnly = message.optBoolean("wifiOnly", false)
                        if (controllerView == null) {
                            showController(ControllerConfigStore.loadProfile(this@MainActivity), host, wifiOnly)
                        } else {
                            controllerView?.setHostInfo(host, wifiOnly)
                            controllerView?.setConnectionState(true, "CONNECTED")
                        }
                        send(JSONObject().put("type", "profile").put("profile", ControllerConfigStore.loadProfile(this@MainActivity)))
                        handler.removeCallbacks(heartbeat)
                        handler.postDelayed(heartbeat, 1000L)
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
        controllerView?.setConnectionState(false, "RETRY #${reconnectAttempt}")
        handler.removeCallbacks(reconnectRunnable)
        handler.postDelayed(reconnectRunnable, delayMs)
    }

    private fun enterFullscreenLandscape() {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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

    private fun showController(initialProfile: String, hostPlatform: String, wifiOnly: Boolean) {
        enterFullscreenLandscape()
        val view = NativeGamepadView(
            context = this,
            connectionMode = connectionMode,
            sendMessage = ::send,
            sendProfile = { profile ->
                send(JSONObject().put("type", "profile").put("profile", profile))
            },
            onOpenSpecs = { showSpecsDialog() },
            onPulseHaptic = { level -> pulseVibration(if (level >= 2) 15L else 8L, 70) },
            disconnect = {
                disconnectSocket()
                showConnectScreen()
            }
        ).also {
            it.setProfile(initialProfile)
            it.setHostInfo(hostPlatform, wifiOnly)
            it.setConnectionState(true, "CONNECTED")
        }
        attachInsets(view)
        controllerView = view
        setContentView(view)
    }

    private fun showSpecsDialog() {
        val current = (controllerView?.getSpecs() ?: ControllerConfigStore.loadSpecs(this)).copy()

        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
            setBackgroundColor(Color.rgb(16, 26, 44))
        }
        val scroll = ScrollView(this).apply { addView(wrap) }

        fun sectionHeader(title: String) {
            wrap.addView(TextView(this).apply {
                text = title
                textSize = 12f
                letterSpacing = .1f
                setTextColor(yellow)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(10), 0, dp(4))
            })
        }

        fun sliderRow(label: String, maxProgress: Int, initialProgress: Int, formatter: (Int) -> String, onChange: (Int) -> Unit) {
            val tv = TextView(this).apply {
                text = "$label: ${formatter(initialProgress)}"
                textSize = 12f
                setTextColor(brightInk)
            }
            val bar = SeekBar(this).apply {
                max = maxProgress
                progress = initialProgress
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                        tv.text = "$label: ${formatter(p)}"
                        onChange(p)
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            }
            wrap.addView(tv)
            wrap.addView(bar)
        }

        fun spinnerRow(label: String, items: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) {
            wrap.addView(TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(brightInk)
                setPadding(0, dp(6), 0, dp(2))
            })
            val sp = Spinner(this).apply {
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items)
                setSelection(selectedIndex.coerceIn(0, items.lastIndex))
                onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, pos: Int, id: Long) {
                        (view as? TextView)?.setTextColor(brightInk)
                        onSelect(pos)
                    }
                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                }
            }
            wrap.addView(sp)
        }

        fun checkRow(label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
            val cb = CheckBox(this).apply {
                text = label
                isChecked = checked
                setTextColor(brightInk)
                setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
            }
            wrap.addView(cb)
        }

        sectionHeader("LEFT ANALOG STICK")
        sliderRow("Deadzone", 25, (current.leftDeadzone * 100f).roundToInt(), { "$it%" }) {
            current.leftDeadzone = it / 100f
        }
        sliderRow("Sensitivity", 24, ((current.leftSensitivity - 0.6f) / 0.05f).roundToInt(), {
            String.format(java.util.Locale.US, "%.2fx", 0.6f + it * 0.05f)
        }) { current.leftSensitivity = 0.6f + it * 0.05f }
        spinnerRow("Response curve", StickCurve.entries.map { it.label }, StickCurve.entries.indexOf(current.leftCurve)) {
            current.leftCurve = StickCurve.entries[it]
        }
        checkRow("Floating origin on touch", current.leftDynamic) { current.leftDynamic = it }
        checkRow("Invert Y axis", current.leftInvertY) { current.leftInvertY = it }

        sectionHeader("RIGHT ANALOG STICK")
        sliderRow("Deadzone", 25, (current.rightDeadzone * 100f).roundToInt(), { "$it%" }) {
            current.rightDeadzone = it / 100f
        }
        sliderRow("Sensitivity", 24, ((current.rightSensitivity - 0.6f) / 0.05f).roundToInt(), {
            String.format(java.util.Locale.US, "%.2fx", 0.6f + it * 0.05f)
        }) { current.rightSensitivity = 0.6f + it * 0.05f }
        spinnerRow("Response curve", StickCurve.entries.map { it.label }, StickCurve.entries.indexOf(current.rightCurve)) {
            current.rightCurve = StickCurve.entries[it]
        }
        checkRow("Floating origin on touch", current.rightDynamic) { current.rightDynamic = it }
        checkRow("Invert Y axis", current.rightInvertY) { current.rightInvertY = it }

        sectionHeader("D-PAD, TRIGGERS & FEEDBACK")
        checkRow("8-way slide across D-pad", current.dpadSlide) { current.dpadSlide = it }
        spinnerRow("L2 / R2 Trigger mode", TriggerMode.entries.map { it.label }, TriggerMode.entries.indexOf(current.triggerMode)) {
            current.triggerMode = TriggerMode.entries[it]
        }
        spinnerRow("Touch haptic strength", listOf("Off", "Light", "Medium"), current.hapticLevel) {
            current.hapticLevel = it
        }
        checkRow("Forward PC rumble vibration", current.rumbleSync) { current.rumbleSync = it }
        sliderRow("Controller opacity", 30, ((current.opacity - 0.4f) / 0.02f).roundToInt(), {
            "${(40 + it * 2)}%"
        }) { current.opacity = (0.4f + it * 0.02f).coerceIn(0.4f, 1.0f) }

        AlertDialog.Builder(this)
            .setTitle("Controller Specs & Tuning")
            .setView(scroll)
            .setNeutralButton("Reset Defaults") { _, _ ->
                val defaults = ControllerSpecs()
                ControllerConfigStore.saveSpecs(this, defaults)
                controllerView?.updateSpecs(defaults)
                Toast.makeText(this, "Reset specs to defaults", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                ControllerConfigStore.saveSpecs(this, current)
                controllerView?.updateSpecs(current)
            }
            .show()
    }

    private fun handleRumble(large: Int, small: Int) {
        val specs = controllerView?.getSpecs() ?: return
        if (!specs.rumbleSync) return
        val strength = max(large, small)
        if (strength < 16) return
        val amp = ((strength / 255f) * 235f).toInt().coerceIn(30, 255)
        pulseVibration(40L, amp)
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
            cornerRadius = radius.toFloat()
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
