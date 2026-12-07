package com.mrcuriousmind.duckypad.tv

import android.content.Context
import android.content.Intent
import android.os.Build
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList

data class TvGamepadSnapshot(
    val dpadUp: Boolean = false,
    val dpadDown: Boolean = false,
    val dpadLeft: Boolean = false,
    val dpadRight: Boolean = false,
    val a: Boolean = false,
    val b: Boolean = false,
    val x: Boolean = false,
    val y: Boolean = false,
    val l1: Boolean = false,
    val r1: Boolean = false,
    val l3: Boolean = false,
    val r3: Boolean = false,
    val select: Boolean = false,
    val start: Boolean = false,
    val mode: Boolean = false,
    val l2: Float = 0f,
    val r2: Float = 0f,
    val leftX: Float = 0f,
    val leftY: Float = 0f,
    val rightX: Float = 0f,
    val rightY: Float = 0f
)

data class TvPlayerConnection(
    val connected: Boolean = false,
    val label: String = "Open Slot",
    val profile: String = "pc"
)

object TvHostState {
    private val random = SecureRandom()
    private val lock = Any()
    private val stateListeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile
    var pin: String = generatePin()
        private set

    @Volatile
    var multiPlayerEnabled: Boolean = true
        private set

    @Volatile
    var driverReady: Boolean = false
        private set

    @Volatile
    var driverMode: String = "Initializing…"
        private set

    @Volatile
    var driverDetail: String = "Checking USB HID driver status…"
        private set

    @Volatile
    var osRegisteredDevices: List<String> = emptyList()
        private set

    @Volatile
    var lastOsVerifiedEvent: String = "Waiting for OS USB hardware input…"
        private set

    @Volatile
    var player1: TvPlayerConnection = TvPlayerConnection()
        private set

    @Volatile
    var player2: TvPlayerConnection = TvPlayerConnection()
        private set

    private var slot1Snap = TvGamepadSnapshot()
    private var slot2Snap = TvGamepadSnapshot()

    val isAnyPhoneConnected: Boolean
        get() = player1.connected || player2.connected

    fun regeneratePin(): String {
        val next = generatePin()
        pin = next
        notifyListeners()
        return next
    }

    private fun generatePin(): String =
        (100000 + random.nextInt(900000)).toString()

    fun setMultiPlayerMode(enabled: Boolean) {
        multiPlayerEnabled = enabled
        TvDriverBridge.syncDualModeSlots()
        notifyListeners()
    }

    fun updateDriverStatus(ready: Boolean, mode: String, detail: String) {
        driverReady = ready
        driverMode = mode
        driverDetail = detail
        notifyListeners()
    }

    fun updateOsDevices(devices: List<String>) {
        osRegisteredDevices = devices
        notifyListeners()
    }

    fun recordOsVerifiedEvent(summary: String) {
        lastOsVerifiedEvent = summary
        notifyListeners()
    }

    fun setConnection(slot: Int, connected: Boolean, clientLabel: String = "Mobile") {
        val conn = if (connected) {
            val prevProf = if (slot == 2) player2.profile else player1.profile
            TvPlayerConnection(true, clientLabel, prevProf)
        } else {
            TvPlayerConnection(false, "Open Slot", "pc")
        }
        if (slot == 2) {
            player2 = conn
            if (!connected) resetControls(2)
        } else {
            player1 = conn
            if (!connected) resetControls(1)
        }
        notifyListeners()
    }

    fun setProfile(slot: Int, profile: String) {
        val clean = when (profile) {
            "duckstation" -> "duckstation"
            "nintendo" -> "nintendo"
            else -> "pc"
        }
        if (slot == 2) {
            player2 = player2.copy(profile = clean)
        } else {
            player1 = player1.copy(profile = clean)
        }
        notifyListeners()
    }

    fun swapPlayerVisuals() {
        val p1 = player1
        val p2 = player2
        player1 = p2
        player2 = p1
        synchronized(lock) {
            val tmp = slot1Snap
            slot1Snap = slot2Snap
            slot2Snap = tmp
        }
        TvDriverBridge.sendSnapshot(1, getSnapshot(1))
        TvDriverBridge.sendSnapshot(2, getSnapshot(2))
        notifyListeners()
    }

    fun updateButton(slot: Int, control: String, down: Boolean) {
        val updated: TvGamepadSnapshot
        synchronized(lock) {
            val cur = if (slot == 2) slot2Snap else slot1Snap
            updated = when (control) {
                "dpadUp" -> cur.copy(dpadUp = down)
                "dpadDown" -> cur.copy(dpadDown = down)
                "dpadLeft" -> cur.copy(dpadLeft = down)
                "dpadRight" -> cur.copy(dpadRight = down)
                "a" -> cur.copy(a = down)
                "b" -> cur.copy(b = down)
                "x" -> cur.copy(x = down)
                "y" -> cur.copy(y = down)
                "l1" -> cur.copy(l1 = down)
                "r1" -> cur.copy(r1 = down)
                "l3" -> cur.copy(l3 = down)
                "r3" -> cur.copy(r3 = down)
                "select" -> cur.copy(select = down)
                "start" -> cur.copy(start = down)
                "mode", "guide" -> cur.copy(mode = down)
                "l2" -> cur.copy(l2 = if (down) 1f else 0f)
                "r2" -> cur.copy(r2 = if (down) 1f else 0f)
                else -> cur
            }
            if (slot == 2) slot2Snap = updated else slot1Snap = updated
        }
        TvDriverBridge.sendSnapshot(slot, updated)
        notifyListeners()
    }

    fun updateTrigger(slot: Int, control: String, value: Float) {
        val v = value.coerceIn(0f, 1f)
        val updated: TvGamepadSnapshot
        synchronized(lock) {
            val cur = if (slot == 2) slot2Snap else slot1Snap
            updated = when (control) {
                "l2" -> cur.copy(l2 = v)
                "r2" -> cur.copy(r2 = v)
                else -> cur
            }
            if (slot == 2) slot2Snap = updated else slot1Snap = updated
        }
        TvDriverBridge.sendSnapshot(slot, updated)
        notifyListeners()
    }

    fun updateStick(slot: Int, stick: String, x: Float, y: Float) {
        val cx = x.coerceIn(-1f, 1f)
        val cy = y.coerceIn(-1f, 1f)
        val updated: TvGamepadSnapshot
        synchronized(lock) {
            val cur = if (slot == 2) slot2Snap else slot1Snap
            updated = when (stick) {
                "left" -> cur.copy(leftX = cx, leftY = cy)
                "right" -> cur.copy(rightX = cx, rightY = cy)
                else -> cur
            }
            if (slot == 2) slot2Snap = updated else slot1Snap = updated
        }
        TvDriverBridge.sendSnapshot(slot, updated)
        notifyListeners()
    }

    fun resetControls(slot: Int) {
        synchronized(lock) {
            if (slot == 2) slot2Snap = TvGamepadSnapshot() else slot1Snap = TvGamepadSnapshot()
        }
        TvDriverBridge.resetSlot(slot)
        notifyListeners()
    }

    fun getSnapshot(slot: Int = 1): TvGamepadSnapshot = synchronized(lock) {
        if (slot == 2) slot2Snap else slot1Snap
    }

    fun addListener(listener: () -> Unit) {
        stateListeners.addIfAbsent(listener)
    }

    fun removeListener(listener: () -> Unit) {
        stateListeners.remove(listener)
    }

    fun notifyListeners() {
        for (l in stateListeners) {
            try { l() } catch (_: Exception) {}
        }
    }
}

object TvServerManager {
    private val lock = Any()
    private var wsServer: TvWebSocketServer? = null
    private var beacon: TvDiscoveryBeacon? = null

    fun ensureStarted(context: Context) {
        val appCtx = context.applicationContext
        val svcIntent = Intent(appCtx, TvHostService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                appCtx.startForegroundService(svcIntent)
            } else {
                appCtx.startService(svcIntent)
            }
        } catch (_: Exception) {
            ensureServersRunningDirectly(appCtx)
        }
    }

    fun ensureServersRunningDirectly(context: Context) {
        synchronized(lock) {
            val appCtx = context.applicationContext
            TvDriverBridge.init(appCtx)
            if (wsServer == null) {
                wsServer = TvWebSocketServer(appCtx, 47821).also { it.start() }
            }
            if (beacon == null) {
                beacon = TvDiscoveryBeacon(47821).also { it.start() }
            }
        }
    }

    fun swapConnectedPlayers() {
        wsServer?.swapPlayers()
    }

    fun regeneratePinAndDropClients(): String {
        val next = TvHostState.regeneratePin()
        wsServer?.disconnectAllClients()
        return next
    }

    fun setMultiPlayerMode(enabled: Boolean) {
        TvHostState.setMultiPlayerMode(enabled)
        if (!enabled) {
            wsServer?.disconnectSlot(2)
        }
    }

    fun stopAll() {
        synchronized(lock) {
            wsServer?.stop()
            wsServer = null
            beacon?.stop()
            beacon = null
        }
        TvDriverBridge.shutdown()
    }
}
