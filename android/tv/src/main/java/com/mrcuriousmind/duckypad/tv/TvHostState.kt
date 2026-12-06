package com.mrcuriousmind.duckypad.tv

import android.content.Context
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
    val l2: Float = 0f,
    val r2: Float = 0f,
    val leftX: Float = 0f,
    val leftY: Float = 0f,
    val rightX: Float = 0f,
    val rightY: Float = 0f
)

interface TvImeDispatchListener {
    fun onControlButton(control: String, down: Boolean)
    fun onControlTrigger(control: String, value: Float)
    fun onControlStick(stick: String, x: Float, y: Float)
    fun onReleaseAll()
}

object TvHostState {
    private val random = SecureRandom()
    private val lock = Any()
    private val stateListeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile
    var imeDispatcher: TvImeDispatchListener? = null

    @Volatile
    var pin: String = generatePin()
        private set

    @Volatile
    var isPhoneConnected: Boolean = false
        private set

    @Volatile
    var connectedClientLabel: String = "Mobile"
        private set

    @Volatile
    var activeProfile: String = "pc"
        private set

    @Volatile
    var tvMenuMode: Boolean = false

    @Volatile
    var stickToDpad: Boolean = true

    @Volatile
    var imeReady: Boolean = false

    private var snapshot = TvGamepadSnapshot()

    fun regeneratePin(): String {
        val next = generatePin()
        pin = next
        notifyListeners()
        return next
    }

    private fun generatePin(): String =
        (100000 + random.nextInt(900000)).toString()

    fun setConnection(connected: Boolean, clientLabel: String = "Mobile") {
        isPhoneConnected = connected
        connectedClientLabel = clientLabel
        if (!connected) resetControls()
        else notifyListeners()
    }

    fun setProfile(profile: String) {
        activeProfile = when (profile) {
            "duckstation" -> "duckstation"
            "nintendo" -> "nintendo"
            else -> "pc"
        }
        notifyListeners()
    }

    fun updateButton(control: String, down: Boolean) {
        synchronized(lock) {
            snapshot = when (control) {
                "dpadUp" -> snapshot.copy(dpadUp = down)
                "dpadDown" -> snapshot.copy(dpadDown = down)
                "dpadLeft" -> snapshot.copy(dpadLeft = down)
                "dpadRight" -> snapshot.copy(dpadRight = down)
                "a" -> snapshot.copy(a = down)
                "b" -> snapshot.copy(b = down)
                "x" -> snapshot.copy(x = down)
                "y" -> snapshot.copy(y = down)
                "l1" -> snapshot.copy(l1 = down)
                "r1" -> snapshot.copy(r1 = down)
                "l3" -> snapshot.copy(l3 = down)
                "r3" -> snapshot.copy(r3 = down)
                "select" -> snapshot.copy(select = down)
                "start" -> snapshot.copy(start = down)
                "l2" -> snapshot.copy(l2 = if (down) 1f else 0f)
                "r2" -> snapshot.copy(r2 = if (down) 1f else 0f)
                else -> snapshot
            }
        }
        imeDispatcher?.onControlButton(control, down)
        notifyListeners()
    }

    fun updateTrigger(control: String, value: Float) {
        val v = value.coerceIn(0f, 1f)
        synchronized(lock) {
            snapshot = when (control) {
                "l2" -> snapshot.copy(l2 = v)
                "r2" -> snapshot.copy(r2 = v)
                else -> snapshot
            }
        }
        imeDispatcher?.onControlTrigger(control, v)
        notifyListeners()
    }

    fun updateStick(stick: String, x: Float, y: Float) {
        val cx = x.coerceIn(-1f, 1f)
        val cy = y.coerceIn(-1f, 1f)
        synchronized(lock) {
            snapshot = when (stick) {
                "left" -> snapshot.copy(leftX = cx, leftY = cy)
                "right" -> snapshot.copy(rightX = cx, rightY = cy)
                else -> snapshot
            }
        }
        imeDispatcher?.onControlStick(stick, cx, cy)
        notifyListeners()
    }

    fun resetControls() {
        synchronized(lock) {
            snapshot = TvGamepadSnapshot()
        }
        imeDispatcher?.onReleaseAll()
        notifyListeners()
    }

    fun getSnapshot(): TvGamepadSnapshot = synchronized(lock) { snapshot }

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
        synchronized(lock) {
            val appCtx = context.applicationContext
            if (wsServer == null) {
                wsServer = TvWebSocketServer(appCtx, 47821).also { it.start() }
            }
            if (beacon == null) {
                beacon = TvDiscoveryBeacon(47821).also { it.start() }
            }
        }
    }

    fun regeneratePinAndDropClient(): String {
        val next = TvHostState.regeneratePin()
        wsServer?.disconnectCurrentClient("Pairing PIN regenerated.")
        return next
    }
}
