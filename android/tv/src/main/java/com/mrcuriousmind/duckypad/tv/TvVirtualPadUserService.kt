package com.mrcuriousmind.duckypad.tv

import android.content.Context
import android.os.Process
import androidx.annotation.Keep
import kotlin.system.exitProcess

/**
 * Privileged Shizuku UserService running with shell/root UID so /dev/uhid and /dev/uinput
 * can expose DuckyPad as real plugged-in USB controllers to the Android TV OS.
 */
class TvVirtualPadUserService : ITvGamepadDriver.Stub {
    private val nativeLibDir: String?

    @Keep
    constructor() : super() {
        nativeLibDir = null
        NativePadDriver.ensureLoaded(null)
    }

    @Keep
    constructor(context: Context) : super() {
        nativeLibDir = context.applicationInfo?.nativeLibraryDir
        NativePadDriver.ensureLoaded(nativeLibDir)
    }

    override fun destroy() {
        NativePadDriver.nativeDestroySlot(1)
        NativePadDriver.nativeDestroySlot(2)
        exitProcess(0)
    }

    override fun getUid(): Int = Process.myUid()

    override fun probeAccess(): Int {
        if (!NativePadDriver.ensureLoaded(nativeLibDir)) return 0
        return NativePadDriver.nativeProbeAccess()
    }

    override fun ensureSlot(slot: Int): Int {
        if (!NativePadDriver.ensureLoaded(nativeLibDir)) return -1
        return NativePadDriver.nativeEnsureSlot(slot)
    }

    override fun destroySlot(slot: Int) {
        if (NativePadDriver.ensureLoaded(nativeLibDir)) {
            NativePadDriver.nativeDestroySlot(slot)
        }
    }

    override fun sendState(
        slot: Int,
        buttonsMask: Int,
        hat: Int,
        lx: Int,
        ly: Int,
        rx: Int,
        ry: Int,
        l2: Int,
        r2: Int
    ) {
        if (!NativePadDriver.ensureLoaded(nativeLibDir)) return
        NativePadDriver.nativeSendState(slot, buttonsMask, hat, lx, ly, rx, ry, l2, r2)
    }

    override fun resetSlot(slot: Int) {
        sendState(slot, 0, 0, 0, 0, 0, 0, 0, 0)
    }
}
