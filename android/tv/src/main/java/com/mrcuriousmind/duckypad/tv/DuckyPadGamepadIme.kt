package com.mrcuriousmind.duckypad.tv

import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View

/**
 * Android TV Input Method Service (IME) that forwards DuckyPad Wi-Fi controller inputs
 * into TV games, emulators (like DuckStation/RetroArch), and menus without extra permissions.
 */
class DuckyPadGamepadIme : InputMethodService(), TvImeDispatchListener {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val heldKeyCodes = mutableMapOf<Int, Long>()
    private val controlToActiveKeyCode = mutableMapOf<String, Int>()
    private val dpadButtonsHeld = mutableSetOf<String>()
    private val stickDpadHeld = mutableSetOf<String>()

    override fun onCreate() {
        super.onCreate()
        TvServerManager.ensureStarted(applicationContext)
        TvHostState.imeReady = true
        TvHostState.imeDispatcher = this
        TvHostState.notifyListeners()
    }

    override fun onEvaluateInputViewShown(): Boolean {
        // Keep the TV game or emulator screen completely unobstructed.
        return false
    }

    override fun onCreateInputView(): View = View(this)

    override fun onDestroy() {
        releaseAllKeysOnMain()
        if (TvHostState.imeDispatcher === this) {
            TvHostState.imeDispatcher = null
        }
        TvHostState.imeReady = false
        TvHostState.notifyListeners()
        super.onDestroy()
    }

    override fun onControlButton(control: String, down: Boolean) {
        mainHandler.post {
            if (isDpadControl(control)) {
                if (down) dpadButtonsHeld.add(control) else dpadButtonsHeld.remove(control)
                syncLogicalDpad()
                return@post
            }

            if (down) {
                val keyCode = mapButtonToKeyCode(control) ?: return@post
                if (!controlToActiveKeyCode.containsKey(control)) {
                    controlToActiveKeyCode[control] = keyCode
                    sendKey(keyCode, isDown = true)
                }
            } else {
                val keyCode = controlToActiveKeyCode.remove(control) ?: mapButtonToKeyCode(control) ?: return@post
                sendKey(keyCode, isDown = false)
            }
        }
    }

    override fun onControlTrigger(control: String, value: Float) {
        val pressed = value >= 0.45f
        onControlButton(control, pressed)
    }

    override fun onControlStick(stick: String, x: Float, y: Float) {
        if (stick != "left") return
        mainHandler.post {
            stickDpadHeld.clear()
            if (TvHostState.stickToDpad) {
                if (y > 0.38f) stickDpadHeld.add("dpadUp")
                if (y < -0.38f) stickDpadHeld.add("dpadDown")
                if (x < -0.38f) stickDpadHeld.add("dpadLeft")
                if (x > 0.38f) stickDpadHeld.add("dpadRight")
            }
            syncLogicalDpad()
        }
    }

    override fun onReleaseAll() {
        mainHandler.post { releaseAllKeysOnMain() }
    }

    private fun releaseAllKeysOnMain() {
        dpadButtonsHeld.clear()
        stickDpadHeld.clear()
        controlToActiveKeyCode.clear()
        val keys = heldKeyCodes.keys.toList()
        for (code in keys) {
            sendKey(code, isDown = false)
        }
        heldKeyCodes.clear()
    }

    private fun syncLogicalDpad() {
        val desired = dpadButtonsHeld union stickDpadHeld
        val mapping = listOf(
            "dpadUp" to KeyEvent.KEYCODE_DPAD_UP,
            "dpadDown" to KeyEvent.KEYCODE_DPAD_DOWN,
            "dpadLeft" to KeyEvent.KEYCODE_DPAD_LEFT,
            "dpadRight" to KeyEvent.KEYCODE_DPAD_RIGHT
        )
        for ((dir, keyCode) in mapping) {
            val shouldHold = desired.contains(dir)
            val isHeld = heldKeyCodes.containsKey(keyCode)
            if (shouldHold && !isHeld) {
                sendKey(keyCode, isDown = true)
            } else if (!shouldHold && isHeld) {
                sendKey(keyCode, isDown = false)
            }
        }
    }

    private fun isDpadControl(control: String): Boolean =
        control == "dpadUp" || control == "dpadDown" || control == "dpadLeft" || control == "dpadRight"

    private fun mapButtonToKeyCode(control: String): Int? = when (control) {
        "a" -> if (TvHostState.tvMenuMode) KeyEvent.KEYCODE_DPAD_CENTER else KeyEvent.KEYCODE_BUTTON_A
        "b" -> if (TvHostState.tvMenuMode) KeyEvent.KEYCODE_BACK else KeyEvent.KEYCODE_BUTTON_B
        "x" -> KeyEvent.KEYCODE_BUTTON_X
        "y" -> KeyEvent.KEYCODE_BUTTON_Y
        "l1" -> KeyEvent.KEYCODE_BUTTON_L1
        "r1" -> KeyEvent.KEYCODE_BUTTON_R1
        "l2" -> KeyEvent.KEYCODE_BUTTON_L2
        "r2" -> KeyEvent.KEYCODE_BUTTON_R2
        "l3" -> KeyEvent.KEYCODE_BUTTON_THUMBL
        "r3" -> KeyEvent.KEYCODE_BUTTON_THUMBR
        "start" -> KeyEvent.KEYCODE_BUTTON_START
        "select" -> KeyEvent.KEYCODE_BUTTON_SELECT
        else -> null
    }

    private fun sendKey(keyCode: Int, isDown: Boolean) {
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        val downTime = if (isDown) {
            heldKeyCodes[keyCode] = now
            now
        } else {
            heldKeyCodes.remove(keyCode) ?: now
        }
        val source = if (keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_BACK
        ) {
            InputDevice.SOURCE_DPAD or InputDevice.SOURCE_GAMEPAD
        } else {
            InputDevice.SOURCE_GAMEPAD
        }
        val event = KeyEvent(
            downTime,
            now,
            if (isDown) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,
            keyCode,
            0,
            0,
            KeyCharacterMap.VIRTUAL_KEYBOARD,
            0,
            KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,
            source
        )
        try {
            ic.sendKeyEvent(event)
        } catch (_: Exception) {
        }
    }
}
