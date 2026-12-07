package com.mrcuriousmind.duckypad.tv

import android.os.Build
import java.io.File
import kotlin.math.roundToInt

/**
 * Low-level JNI wrapper around libduckypad_tv.so (/dev/uhid and /dev/uinput USB HID gamepads).
 */
object NativePadDriver {
    const val BACKEND_NONE = 0
    const val BACKEND_UHID = 1
    const val BACKEND_UINPUT = 2

    const val BIT_A = 1 shl 0
    const val BIT_B = 1 shl 1
    const val BIT_X = 1 shl 2
    const val BIT_Y = 1 shl 3
    const val BIT_L1 = 1 shl 4
    const val BIT_R1 = 1 shl 5
    const val BIT_L2 = 1 shl 6
    const val BIT_R2 = 1 shl 7
    const val BIT_SELECT = 1 shl 8
    const val BIT_START = 1 shl 9
    const val BIT_MODE = 1 shl 10
    const val BIT_L3 = 1 shl 11
    const val BIT_R3 = 1 shl 12

    @Volatile
    private var loaded = false

    @Synchronized
    fun ensureLoaded(nativeLibDir: String? = null): Boolean {
        if (loaded) return true
        if (!nativeLibDir.isNullOrBlank()) {
            val direct = File(nativeLibDir, "libduckypad_tv.so")
            if (direct.exists()) {
                try {
                    System.load(direct.absolutePath)
                    loaded = true
                    return true
                } catch (_: UnsatisfiedLinkError) {
                }
            }
        }
        try {
            System.loadLibrary("duckypad_tv")
            loaded = true
            return true
        } catch (_: UnsatisfiedLinkError) {
        }

        val apkPath = System.getenv("CLASSPATH")
        if (!apkPath.isNullOrBlank()) {
            val baseDir = File(apkPath).parentFile
            if (baseDir != null) {
                val abiDirs = mutableListOf<String>()
                for (abi in Build.SUPPORTED_ABIS) {
                    abiDirs.add(abi)
                    when {
                        abi.startsWith("arm64") -> abiDirs.add("arm64")
                        abi.startsWith("armeabi") -> abiDirs.add("arm")
                        abi == "x86_64" -> abiDirs.add("x86_64")
                        abi == "x86" -> abiDirs.add("x86")
                    }
                }
                for (sub in abiDirs.distinct()) {
                    val f = File(baseDir, "lib/$sub/libduckypad_tv.so")
                    if (f.exists()) {
                        try {
                            System.load(f.absolutePath)
                            loaded = true
                            return true
                        } catch (_: UnsatisfiedLinkError) {
                        }
                    }
                }
            }
        }
        return false
    }

    fun backendName(code: Int): String = when (code) {
        BACKEND_UHID -> "USB HID (/dev/uhid)"
        BACKEND_UINPUT -> "USB Input (/dev/uinput)"
        else -> "Not Ready"
    }

    data class EncodedState(
        val buttonsMask: Int,
        val hat: Int,
        val lx: Int,
        val ly: Int,
        val rx: Int,
        val ry: Int,
        val l2: Int,
        val r2: Int
    )

    fun encodeSnapshot(snap: TvGamepadSnapshot): EncodedState {
        var buttons = 0
        if (snap.a) buttons = buttons or BIT_A
        if (snap.b) buttons = buttons or BIT_B
        if (snap.x) buttons = buttons or BIT_X
        if (snap.y) buttons = buttons or BIT_Y
        if (snap.l1) buttons = buttons or BIT_L1
        if (snap.r1) buttons = buttons or BIT_R1
        if (snap.l2 >= 0.45f) buttons = buttons or BIT_L2
        if (snap.r2 >= 0.45f) buttons = buttons or BIT_R2
        if (snap.select) buttons = buttons or BIT_SELECT
        if (snap.start) buttons = buttons or BIT_START
        if (snap.mode) buttons = buttons or BIT_MODE
        if (snap.l3) buttons = buttons or BIT_L3
        if (snap.r3) buttons = buttons or BIT_R3

        val dy = (if (snap.dpadDown) 1 else 0) - (if (snap.dpadUp) 1 else 0)
        val dx = (if (snap.dpadRight) 1 else 0) - (if (snap.dpadLeft) 1 else 0)
        val hat = when {
            dy == -1 && dx == 0 -> 1
            dy == -1 && dx == 1 -> 2
            dy == 0 && dx == 1 -> 3
            dy == 1 && dx == 1 -> 4
            dy == 1 && dx == 0 -> 5
            dy == 1 && dx == -1 -> 6
            dy == 0 && dx == -1 -> 7
            dy == -1 && dx == -1 -> 8
            else -> 0
        }

        val lx = (snap.leftX.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32767, 32767)
        val ly = (-snap.leftY.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32767, 32767)
        val rx = (snap.rightX.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32767, 32767)
        val ry = (-snap.rightY.coerceIn(-1f, 1f) * 32767f).roundToInt().coerceIn(-32767, 32767)
        val l2 = (snap.l2.coerceIn(0f, 1f) * 1023f).roundToInt().coerceIn(0, 1023)
        val r2 = (snap.r2.coerceIn(0f, 1f) * 1023f).roundToInt().coerceIn(0, 1023)

        return EncodedState(buttons, hat, lx, ly, rx, ry, l2, r2)
    }

    @JvmStatic
    external fun nativeProbeAccess(): Int

    @JvmStatic
    external fun nativeEnsureSlot(slotNum: Int): Int

    @JvmStatic
    external fun nativeDestroySlot(slotNum: Int)

    @JvmStatic
    external fun nativeSendState(
        slotNum: Int,
        buttonsMask: Int,
        hat: Int,
        lx: Int,
        ly: Int,
        rx: Int,
        ry: Int,
        l2: Int,
        r2: Int
    )
}
