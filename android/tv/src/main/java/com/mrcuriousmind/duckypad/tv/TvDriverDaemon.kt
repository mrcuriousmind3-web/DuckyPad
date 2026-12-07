package com.mrcuriousmind.duckypad.tv

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import kotlin.concurrent.thread

/**
 * Standalone privileged daemon runnable via Root (`su`) or a 1-line `adb shell` command.
 * Listens on abstract UNIX socket `@duckypad.tv.usbpad` and exposes /dev/uhid & /dev/uinput USB gamepads
 * without requiring a keyboard/IME or even Shizuku if started over ADB/Root.
 */
object TvDriverDaemon {
    const val SOCKET_NAME = "duckypad.tv.usbpad"

    private const val CMD_HELLO = 1
    private const val CMD_ENSURE_SLOT = 2
    private const val CMD_DESTROY_SLOT = 3
    private const val CMD_SEND_STATE = 4
    private const val CMD_STOP = 5

    @JvmStatic
    fun main(args: Array<String>) {
        val libDir = args.firstOrNull()
        val loaded = NativePadDriver.ensureLoaded(libDir)
        if (!loaded) {
            System.err.println("DuckyPad TvDriverDaemon: unable to load libduckypad_tv.so")
            return
        }

        val server = LocalServerSocket(SOCKET_NAME)
        while (true) {
            val client = try {
                server.accept()
            } catch (_: Exception) {
                break
            }
            thread(isDaemon = true, name = "DuckyPadDaemonClient") {
                handleClient(client)
            }
        }
    }

    private fun handleClient(socket: LocalSocket) {
        try {
            val input = DataInputStream(socket.inputStream)
            val output = DataOutputStream(socket.outputStream)
            while (true) {
                val cmd = input.readByte().toInt()
                when (cmd) {
                    CMD_HELLO -> {
                        output.writeInt(Process.myUid())
                        output.writeInt(NativePadDriver.nativeProbeAccess())
                        output.flush()
                    }
                    CMD_ENSURE_SLOT -> {
                        val slot = input.readInt()
                        val res = NativePadDriver.nativeEnsureSlot(slot)
                        output.writeInt(res)
                        output.flush()
                    }
                    CMD_DESTROY_SLOT -> {
                        val slot = input.readInt()
                        NativePadDriver.nativeDestroySlot(slot)
                    }
                    CMD_SEND_STATE -> {
                        val slot = input.readByte().toInt()
                        val buttonsMask = input.readInt()
                        val hat = input.readByte().toInt()
                        val lx = input.readShort().toInt()
                        val ly = input.readShort().toInt()
                        val rx = input.readShort().toInt()
                        val ry = input.readShort().toInt()
                        val l2 = input.readShort().toInt()
                        val r2 = input.readShort().toInt()
                        NativePadDriver.nativeSendState(slot, buttonsMask, hat, lx, ly, rx, ry, l2, r2)
                    }
                    CMD_STOP -> {
                        NativePadDriver.nativeDestroySlot(1)
                        NativePadDriver.nativeDestroySlot(2)
                        break
                    }
                }
            }
        } catch (_: EOFException) {
        } catch (_: Exception) {
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }
}
