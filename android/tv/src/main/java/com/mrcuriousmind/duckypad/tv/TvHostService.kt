package com.mrcuriousmind.duckypad.tv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.input.InputManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.InputDevice

/**
 * Keeps DuckyPad TV's Wi-Fi host, UDP discovery beacon, and virtual USB HID/uinput controllers
 * active in the background while games and emulators run fullscreen on Android TV.
 */
class TvHostService : Service() {
    companion object {
        private const val CHANNEL_ID = "duckypad_tv_host"
        private const val NOTIF_ID = 47821
    }

    private var inputManager: InputManager? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val inputListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshOsDevices()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshOsDevices()
        override fun onInputDeviceChanged(deviceId: Int) = refreshOsDevices()
    }

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        acquireWifiLock()
        TvServerManager.ensureServersRunningDirectly(applicationContext)

        val im = getSystemService(Context.INPUT_SERVICE) as? InputManager
        inputManager = im
        im?.registerInputDeviceListener(inputListener, mainHandler)
        refreshOsDevices()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        TvServerManager.ensureServersRunningDirectly(applicationContext)
        refreshOsDevices()
        return START_STICKY
    }

    override fun onDestroy() {
        try {
            inputManager?.unregisterInputDeviceListener(inputListener)
        } catch (_: Exception) {
        }
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {
        }
        TvServerManager.stopAll()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startAsForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val chan = NotificationChannel(
                CHANNEL_ID,
                "DuckyPad USB Controller Host",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps Wi-Fi virtual USB controllers active during TV games."
                setShowBadge(false)
            }
            nm.createNotificationChannel(chan)
        }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, TvMainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val notif = builder
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("DuckyPad TV · USB Controller Active")
            .setContentText("Wi-Fi :47821 · Play up to 2 Players in any TV game or emulator")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun acquireWifiLock() {
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            @Suppress("DEPRECATION")
            val lockType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(lockType, "DuckyPadTvWifi").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
        }
    }

    private fun refreshOsDevices() {
        val im = inputManager ?: return
        val out = mutableListOf<String>()
        for (id in im.inputDeviceIds) {
            val dev = im.getInputDevice(id) ?: continue
            val isPad = (dev.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (dev.sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            if (!isPad) continue
            val isDucky = dev.name.contains("DuckyPad", ignoreCase = true) ||
                (dev.vendorId == 0x045E && dev.productId == 0x02FD)
            val tag = if (isDucky) "USB VIRTUAL" else "SYSTEM PAD"
            out.add("#$id · ${dev.name} [$tag · VID:${dev.vendorId.toString(16).uppercase()} PID:${dev.productId.toString(16).uppercase()}]")
        }
        TvHostState.updateOsDevices(out)
    }
}
