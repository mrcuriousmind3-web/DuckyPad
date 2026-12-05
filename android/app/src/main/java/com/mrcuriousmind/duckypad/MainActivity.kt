package com.mrcuriousmind.duckypad

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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

class MainActivity : Activity() {
    private val background = Color.rgb(10, 16, 29)
    private val card = Color.rgb(20, 31, 51)
    private val yellow = Color.rgb(255, 214, 83)
    private val brightInk = Color.rgb(244, 247, 255)
    private val muted = Color.rgb(153, 170, 198)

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
    private var connectionMode = "wifi"
    private var manualDisconnect = false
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = background
        window.navigationBarColor = background
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        showConnectScreen()
    }

    private fun showConnectScreen(message: String? = null) {
        connected = false
        controllerView = null
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        handler.removeCallbacks(heartbeat)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(24), dp(24), dp(22))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(17, 29, 49), this@MainActivity.background)
            )
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(this@MainActivity.background)
            addView(root, android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
            ))
        }

        val brand = TextView(this).apply {
            text = "🦆  DuckyPad"
            textSize = 29f
            setTextColor(yellow)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        root.addView(brand, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(70)
        ))

        val subtitle = TextView(this).apply {
            text = "A real gamepad. No browser. No cloud."
            textSize = 14f
            setTextColor(muted)
            gravity = Gravity.CENTER
        }
        root.addView(subtitle, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(36)
        ))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(20))
            background = rounded(card, dp(20), Color.rgb(49, 67, 96))
        }
        val panelParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(22)
            bottomMargin = dp(12)
        }
        root.addView(panel, panelParams)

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
            text = "WI-FI"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        }
        val usbButton = Button(this).apply {
            text = "USB CABLE"
            isAllCaps = false
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        }
        modeRow.addView(wifiButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            rightMargin = dp(5)
        })
        modeRow.addView(usbButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
            leftMargin = dp(5)
        })
        panel.addView(modeRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(48)
        ).apply { topMargin = dp(12) })

        val addressInput = EditText(this).apply {
            setSingleLine(true)
            hint = "PC Wi-Fi address  •  192.168.1.2:47821"
            setText(prefs.getString("address_$connectionMode", if (connectionMode == "wifi") prefs.getString("address", "") else ""))
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_NEXT
            textSize = 15f
            setTextColor(brightInk)
            setHintTextColor(Color.rgb(112, 130, 158))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(Color.rgb(10, 19, 34), dp(12), Color.rgb(55, 75, 108))
        }
        panel.addView(addressInput, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(54)
        ).apply { topMargin = dp(13) })

        val modeHelp = TextView(this).apply {
            textSize = 11f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(9), dp(4), dp(2))
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        panel.addView(modeHelp)

        fun selectMode(mode: String, saveCurrent: Boolean = true) {
            if (saveCurrent) {
                prefs.edit()
                    .putString("address_$connectionMode", addressInput.text.toString().trim())
                    .apply()
            }
            connectionMode = if (mode == "usb") "usb" else "wifi"
            prefs.edit().putString("connectionMode", connectionMode).apply()
            addressInput.setText(prefs.getString(
                "address_$connectionMode",
                if (connectionMode == "wifi") prefs.getString("address", "") else ""
            ))
            addressInput.hint = if (connectionMode == "usb")
                "USB tether PC address  •  192.168.42.x:47821"
            else
                "PC Wi-Fi address  •  192.168.1.2:47821"

            val selected = rounded(yellow, dp(12), yellow)
            val unselected = rounded(Color.rgb(26, 42, 65), dp(12), Color.rgb(55, 75, 108))
            wifiButton.background = if (connectionMode == "wifi") selected else unselected
            usbButton.background = if (connectionMode == "usb") selected else unselected
            wifiButton.setTextColor(if (connectionMode == "wifi") Color.rgb(30, 37, 52) else brightInk)
            usbButton.setTextColor(if (connectionMode == "usb") Color.rgb(30, 37, 52) else brightInk)
            modeHelp.text = if (connectionMode == "usb") {
                "USB cable mode uses Android USB tethering. Plug in a data cable, enable Settings → Hotspot & tethering → USB tethering, then use the USB/RNDIS address listed by DuckyPad on Windows."
            } else {
                "Wi-Fi mode: connect your phone and PC to the same Wi-Fi network, then use the PC's Wi-Fi address shown in the Windows app."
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
        panel.addView(pinInput, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(54)
        ).apply { topMargin = dp(11) })

        val connectButton = Button(this).apply {
            this.text = "CONNECT"
            isAllCaps = false
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(30, 37, 52))
            background = rounded(yellow, dp(13))
            setOnClickListener {
                connectToPc(addressInput.text.toString(), pinInput.text.toString(), connectionMode)
            }
        }
        panel.addView(connectButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
        ).apply { topMargin = dp(17) })
        pinInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                connectToPc(addressInput.text.toString(), pinInput.text.toString(), connectionMode)
                true
            } else false
        }

        val info = TextView(this).apply {
            text = "Start DuckyPad on Windows and enter the matching address plus its six-digit PIN. USB mode requires a data-capable cable and USB tethering enabled on Android."
            textSize = 12f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(15), dp(8), dp(4))
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        panel.addView(info)

        val status = TextView(this).apply {
            text = message ?: "Free • Native Android controls • Wi-Fi or wired USB tethering"
            textSize = 12f
            setTextColor(if (message == null) muted else Color.rgb(255, 170, 140))
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(12), dp(8), dp(8))
        }
        root.addView(status, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        setContentView(scroll)
    }

    private fun connectToPc(rawAddress: String, rawPin: String, mode: String) {
        val pin = rawPin.trim()
        if (!Regex("^\\d{6}$").matches(pin)) {
            Toast.makeText(this, "Enter the six-digit PIN from the Windows app.", Toast.LENGTH_LONG).show()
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
                "No Wi-Fi address is listed by the Windows app. Connect both devices to the same Wi-Fi network."
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            return
        }
        var address = (matchingAddress ?: addressLines.firstOrNull() ?: "").trim()
        address = when {
            address.contains("http://", ignoreCase = true) ->
                address.substringAfter("http://", address).trim()
            address.contains("https://", ignoreCase = true) ->
                address.substringAfter("https://", address).trim()
            else -> address
        }.trimEnd('/')
        if (address.isBlank()) {
            Toast.makeText(this, "Enter the PC address shown in DuckyPad.", Toast.LENGTH_LONG).show()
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

        manualDisconnect = false
        socket?.close(1000, "Reconnecting")
        socket = null
        connected = false

        val url = "ws://$address/ws"
        val request = Request.Builder().url(url).build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (socket !== webSocket) return
                webSocket.send(JSONObject().put("type", "pair").put("pin", pin).toString())
            }

            override fun onMessage(webSocket: WebSocket, textMessage: String) {
                if (socket !== webSocket) return
                val message = try { JSONObject(textMessage) } catch (_: Exception) { return }
                when (message.optString("type")) {
                    "paired" -> runOnUiThread {
                        if (socket !== webSocket) return@runOnUiThread
                        connected = true
                        showController(message.optString("profile", "pc"))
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
                    "error" -> runOnUiThread {
                        disconnectSocket()
                        showConnectScreen(message.optString("message", "Pairing was rejected."))
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (socket !== webSocket) return
                runOnUiThread {
                    if (!manualDisconnect) {
                        connected = false
                        socket = null
                        handler.removeCallbacks(heartbeat)
                        val route = if (mode == "usb") "USB tethering cable" else "Wi-Fi"
                        showConnectScreen("Could not connect over $route. Check the matching PC address, PIN, link and Windows Firewall.")
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (socket !== webSocket) return
                runOnUiThread {
                    if (!manualDisconnect) {
                        connected = false
                        socket = null
                        handler.removeCallbacks(heartbeat)
                        showConnectScreen("Disconnected from your PC.")
                    }
                }
            }
        })

        Toast.makeText(this, "Connecting to $address…", Toast.LENGTH_SHORT).show()
    }

    private fun showController(initialProfile: String) {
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

        controllerView = NativeGamepadView(
            context = this,
            connectionMode = connectionMode,
            sendMessage = ::send,
            sendProfile = { profile ->
                send(JSONObject().put("type", "profile").put("profile", profile))
            },
            disconnect = {
                disconnectSocket()
                showConnectScreen()
            }
        ).also {
            it.setProfile(initialProfile)
            it.setConnectionState(true, "CONNECTED")
        }
        setContentView(controllerView)
    }

    private fun send(message: JSONObject) {
        if (connected) socket?.send(message.toString())
    }

    private fun disconnectSocket() {
        manualDisconnect = true
        connected = false
        handler.removeCallbacks(heartbeat)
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
        if (connected) {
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
