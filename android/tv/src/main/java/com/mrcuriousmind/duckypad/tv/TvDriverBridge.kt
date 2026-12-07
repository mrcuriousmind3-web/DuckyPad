package com.mrcuriousmind.duckypad.tv

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Build
import android.os.IBinder
import rikka.shizuku.Shizuku
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.Executors

/**
 * Coordinates the native Linux kernel USB HID/uinput virtual gamepads across:
 *   1) Shizuku UserService (rootless shell UID 2000 — works on stock Android TV 11+ via Wireless Debugging)
 *   2) Direct UNIX socket daemon (@duckypad.tv.usbpad) started by Root (`su`) or 1-line `adb shell`
 *   3) Direct in-process kernel access (for custom permissive ROMs)
 */
object TvDriverBridge {
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val SHIZUKU_REQ_CODE = 47821

    private const val CMD_HELLO = 1
    private const val CMD_ENSURE_SLOT = 2
    private const val CMD_DESTROY_SLOT = 3
    private const val CMD_SEND_STATE = 4

    enum class TransportKind {
        NONE,
        DIRECT,
        SHIZUKU,
        SOCKET_DAEMON
    }

    data class ShizukuStatus(
        val installed: Boolean,
        val running: Boolean,
        val permissionGranted: Boolean
    )

    private val lock = Any()
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "DuckyPadDriverIO").apply { isDaemon = true }
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var shizukuBinder: ITvGamepadDriver? = null

    @Volatile
    private var socketClient: LocalSocket? = null

    @Volatile
    private var socketIn: DataInputStream? = null

    @Volatile
    private var socketOut: DataOutputStream? = null

    @Volatile
    private var activeTransport: TransportKind = TransportKind.NONE

    @Volatile
    private var activeBackendCode: Int = NativePadDriver.BACKEND_NONE

    @Volatile
    private var bindingShizuku = false

    @Volatile
    private var shizukuHooksRegistered = false

    private val shizukuServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            bindingShizuku = false
            if (service == null || !service.pingBinder()) return
            val stub = ITvGamepadDriver.Stub.asInterface(service)
            synchronized(lock) {
                shizukuBinder = stub
                activeTransport = TransportKind.SHIZUKU
            }
            ioExecutor.execute { activateSlotsOnBackend() }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            bindingShizuku = false
            synchronized(lock) {
                shizukuBinder = null
                if (activeTransport == TransportKind.SHIZUKU) {
                    activeTransport = TransportKind.NONE
                    activeBackendCode = NativePadDriver.BACKEND_NONE
                }
            }
            TvHostState.updateDriverStatus(
                ready = false,
                mode = "Shizuku Disconnected",
                detail = "Re-open Shizuku or tap Reconnect USB Driver"
            )
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        appContext?.let { refreshAuto(it) }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        synchronized(lock) {
            shizukuBinder = null
            if (activeTransport == TransportKind.SHIZUKU) {
                activeTransport = TransportKind.NONE
                activeBackendCode = NativePadDriver.BACKEND_NONE
            }
        }
        TvHostState.updateDriverStatus(
            ready = false,
            mode = "Shizuku Stopped",
            detail = "Start Shizuku or run Root / ADB driver"
        )
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == SHIZUKU_REQ_CODE && grantResult == PackageManager.PERMISSION_GRANTED) {
            appContext?.let { refreshAuto(it) }
        } else {
            TvHostState.updateDriverStatus(
                ready = false,
                mode = "Shizuku Permission Needed",
                detail = "Grant DuckyPad TV access in Shizuku to register the USB controller"
            )
        }
    }

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (!shizukuHooksRegistered) {
            shizukuHooksRegistered = true
            try {
                Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
                Shizuku.addBinderDeadListener(binderDeadListener)
                Shizuku.addRequestPermissionResultListener(permissionListener)
            } catch (_: Exception) {
            }
        }
        refreshAuto(ctx)
    }

    fun getShizukuStatus(context: Context): ShizukuStatus {
        val installed = isShizukuInstalled(context)
        val running = try { Shizuku.pingBinder() } catch (_: Exception) { false }
        val granted = running && try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }
        return ShizukuStatus(installed, running, granted)
    }

    fun isShizukuInstalled(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= 33) {
                context.packageManager.getPackageInfo(
                    SHIZUKU_PACKAGE,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun isRootAvailable(): Boolean {
        val paths = listOf("/system/bin/su", "/system/xbin/su", "/sbin/su", "/vendor/bin/su", "/su/bin/su")
        return paths.any { File(it).exists() }
    }

    fun refreshAuto(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        ioExecutor.execute {
            if (activeTransport == TransportKind.SHIZUKU && shizukuBinder?.asBinder()?.pingBinder() == true) {
                activateSlotsOnBackend()
                return@execute
            }

            if (tryAttachSocketDaemon()) {
                activateSlotsOnBackend()
                return@execute
            }

            val st = getShizukuStatus(ctx)
            if (st.running && st.permissionGranted) {
                bindShizukuService(ctx)
                return@execute
            }

            if (NativePadDriver.ensureLoaded(ctx.applicationInfo?.nativeLibraryDir) &&
                NativePadDriver.nativeProbeAccess() != 0
            ) {
                synchronized(lock) { activeTransport = TransportKind.DIRECT }
                activateSlotsOnBackend()
                return@execute
            }

            val detail = when {
                st.running && !st.permissionGranted -> "Shizuku is running — click 'Authorize USB Controller' on TV"
                st.installed -> "Open Shizuku and start via Wireless Debugging, or use Root / ADB below"
                isRootAvailable() -> "Root detected — click 'Activate via Root (su)' or install Shizuku"
                else -> "Install Shizuku (Android TV Wireless Debugging) OR run 1-line ADB starter below"
            }
            TvHostState.updateDriverStatus(
                ready = false,
                mode = "Driver Activation Needed",
                detail = detail
            )
        }
    }

    fun requestShizukuOrBind(context: Context): String {
        val ctx = context.applicationContext
        appContext = ctx
        val st = getShizukuStatus(ctx)
        return when {
            !st.running -> {
                if (st.installed) "Shizuku is installed but stopped — launch Shizuku and start it first."
                else "Shizuku is not installed yet. Install Shizuku OR use the 1-line ADB command."
            }
            !st.permissionGranted -> {
                try {
                    Shizuku.requestPermission(SHIZUKU_REQ_CODE)
                    "Approve DuckyPad TV in the Shizuku prompt…"
                } catch (e: Exception) {
                    "Shizuku permission error: ${e.message}"
                }
            }
            else -> {
                bindShizukuService(ctx)
                "Connecting virtual USB controller via Shizuku…"
            }
        }
    }

    fun tryStartWithRoot(context: Context, onResult: (Boolean, String) -> Unit) {
        val ctx = context.applicationContext
        appContext = ctx
        ioExecutor.execute {
            if (tryAttachSocketDaemon()) {
                activateSlotsOnBackend()
                onResult(true, "Root USB driver already active.")
                return@execute
            }
            val apkPath = ctx.applicationInfo.sourceDir
            val libDir = ctx.applicationInfo.nativeLibraryDir
            val cmd = "nohup env CLASSPATH='$apkPath' app_process /system/bin ${TvDriverDaemon::class.java.name} '$libDir' >/dev/null 2>&1 &"
            val spawned = try {
                val proc = ProcessBuilder("su", "-c", cmd).start()
                proc.waitFor() == 0
            } catch (_: Exception) {
                false
            }
            if (!spawned) {
                onResult(false, "Root (su) denied or unavailable on this TV.")
                return@execute
            }
            Thread.sleep(450)
            if (tryAttachSocketDaemon()) {
                activateSlotsOnBackend()
                onResult(true, "USB Gamepad activated via Root.")
            } else {
                onResult(false, "su started but kernel /dev/uhid & /dev/uinput did not open.")
            }
        }
    }

    fun buildAdbStarterCommand(context: Context): String {
        val pkg = context.packageName
        val cls = TvDriverDaemon::class.java.name
        val d = '$'
        return "adb shell 'P=${d}(pm path $pkg | head -n1 | cut -d: -f2); nohup env CLASSPATH=\"${d}P\" app_process /system/bin $cls >/dev/null 2>&1 &'"
    }

    fun syncDualModeSlots() {
        ioExecutor.execute {
            if (activeTransport != TransportKind.NONE) {
                activateSlotsOnBackend()
            }
        }
    }

    fun sendSnapshot(slot: Int, snap: TvGamepadSnapshot) {
        val s = if (slot == 2) 2 else 1
        val enc = NativePadDriver.encodeSnapshot(snap)
        ioExecutor.execute {
            sendEncodedInternal(s, enc)
        }
    }

    fun resetSlot(slot: Int) {
        sendSnapshot(slot, TvGamepadSnapshot())
    }

    fun shutdown() {
        ioExecutor.execute {
            try { destroySlotOnBackend(1) } catch (_: Exception) {}
            try { destroySlotOnBackend(2) } catch (_: Exception) {}
            appContext?.let { ctx ->
                try {
                    Shizuku.unbindUserService(shizukuArgs(ctx), shizukuServiceConnection, true)
                } catch (_: Exception) {}
            }
            closeSocketLocked()
            synchronized(lock) {
                shizukuBinder = null
                activeTransport = TransportKind.NONE
                activeBackendCode = NativePadDriver.BACKEND_NONE
            }
            TvHostState.updateDriverStatus(false, "Stopped", "Service stopped")
        }
    }

    private fun shizukuArgs(ctx: Context): Shizuku.UserServiceArgs =
        Shizuku.UserServiceArgs(ComponentName(ctx.packageName, TvVirtualPadUserService::class.java.name))
            .daemon(false)
            .processNameSuffix("usbpad")
            .tag("DuckyPadTvUsbPad")
            .version(2)

    private fun bindShizukuService(ctx: Context) {
        if (bindingShizuku) return
        bindingShizuku = true
        try {
            Shizuku.bindUserService(shizukuArgs(ctx), shizukuServiceConnection)
        } catch (e: Exception) {
            bindingShizuku = false
            TvHostState.updateDriverStatus(
                ready = false,
                mode = "Shizuku Bind Failed",
                detail = e.message ?: "Unable to bind Shizuku UserService"
            )
        }
    }

    private fun tryAttachSocketDaemon(): Boolean {
        synchronized(lock) {
            if (socketClient?.isConnected == true) return true
        }
        return try {
            val sock = LocalSocket()
            sock.connect(LocalSocketAddress(TvDriverDaemon.SOCKET_NAME, LocalSocketAddress.Namespace.ABSTRACT))
            val out = DataOutputStream(sock.outputStream)
            val inp = DataInputStream(sock.inputStream)
            out.writeByte(CMD_HELLO)
            out.flush()
            inp.readInt()
            inp.readInt()
            synchronized(lock) {
                socketClient = sock
                socketOut = out
                socketIn = inp
                activeTransport = TransportKind.SOCKET_DAEMON
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun closeSocketLocked() {
        synchronized(lock) {
            try { socketClient?.close() } catch (_: Exception) {}
            socketClient = null
            socketIn = null
            socketOut = null
        }
    }

    private fun activateSlotsOnBackend() {
        val res1 = ensureSlotOnBackend(1)
        if (res1 <= 0) {
            val errNum = -res1
            TvHostState.updateDriverStatus(
                ready = false,
                mode = "Kernel Node Blocked (err=$errNum)",
                detail = "OS denied /dev/uhid and /dev/uinput under current privilege (try Root su or Shizuku)."
            )
            return
        }

        if (TvHostState.multiPlayerEnabled) {
            ensureSlotOnBackend(2)
        } else {
            destroySlotOnBackend(2)
        }

        activeBackendCode = res1
        val via = when (activeTransport) {
            TransportKind.SHIZUKU -> "Shizuku"
            TransportKind.SOCKET_DAEMON -> "Daemon"
            TransportKind.DIRECT -> "Direct"
            TransportKind.NONE -> "None"
        }
        val backendStr = NativePadDriver.backendName(res1)
        TvHostState.updateDriverStatus(
            ready = true,
            mode = "$backendStr · $via",
            detail = "TV sees DuckyPad as a plugged-in Xbox USB Controller (VID 045E · PID 02FD)"
        )
    }

    private fun ensureSlotOnBackend(slot: Int): Int {
        return when (activeTransport) {
            TransportKind.SHIZUKU -> try {
                shizukuBinder?.ensureSlot(slot) ?: -1
            } catch (_: Exception) {
                -1
            }
            TransportKind.SOCKET_DAEMON -> synchronized(lock) {
                try {
                    val out = socketOut ?: return@synchronized -1
                    val inp = socketIn ?: return@synchronized -1
                    out.writeByte(CMD_ENSURE_SLOT)
                    out.writeInt(slot)
                    out.flush()
                    inp.readInt()
                } catch (_: Exception) {
                    closeSocketLocked()
                    activeTransport = TransportKind.NONE
                    -1
                }
            }
            TransportKind.DIRECT -> NativePadDriver.nativeEnsureSlot(slot)
            TransportKind.NONE -> -1
        }
    }

    private fun destroySlotOnBackend(slot: Int) {
        when (activeTransport) {
            TransportKind.SHIZUKU -> try {
                shizukuBinder?.destroySlot(slot)
            } catch (_: Exception) {}
            TransportKind.SOCKET_DAEMON -> synchronized(lock) {
                try {
                    val out = socketOut ?: return@synchronized
                    out.writeByte(CMD_DESTROY_SLOT)
                    out.writeInt(slot)
                    out.flush()
                } catch (_: Exception) {
                    closeSocketLocked()
                    activeTransport = TransportKind.NONE
                }
            }
            TransportKind.DIRECT -> NativePadDriver.nativeDestroySlot(slot)
            TransportKind.NONE -> {}
        }
    }

    private fun sendEncodedInternal(slot: Int, s: NativePadDriver.EncodedState) {
        when (activeTransport) {
            TransportKind.SHIZUKU -> try {
                shizukuBinder?.sendState(slot, s.buttonsMask, s.hat, s.lx, s.ly, s.rx, s.ry, s.l2, s.r2)
            } catch (_: Exception) {}
            TransportKind.SOCKET_DAEMON -> synchronized(lock) {
                try {
                    val out = socketOut ?: return@synchronized
                    out.writeByte(CMD_SEND_STATE)
                    out.writeByte(slot)
                    out.writeInt(s.buttonsMask)
                    out.writeByte(s.hat)
                    out.writeShort(s.lx)
                    out.writeShort(s.ly)
                    out.writeShort(s.rx)
                    out.writeShort(s.ry)
                    out.writeShort(s.l2)
                    out.writeShort(s.r2)
                    out.flush()
                } catch (_: Exception) {
                    closeSocketLocked()
                    activeTransport = TransportKind.NONE
                }
            }
            TransportKind.DIRECT -> NativePadDriver.nativeSendState(
                slot, s.buttonsMask, s.hat, s.lx, s.ly, s.rx, s.ry, s.l2, s.r2
            )
            TransportKind.NONE -> {}
        }
    }
}
