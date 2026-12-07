package com.mrcuriousmind.duckypad.tv

import android.content.Context
import android.os.Build
import android.util.Base64
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * Pure Kotlin HTTP + RFC 6455 WebSocket host for Android TV (Wi-Fi only, 2-Player Dual USB Controller).
 * Mirrors the desktop Windows protocol (`player`/`preferredPlayer`, `switch_player`, `slot_assigned`, full analog sticks & triggers).
 */
class TvWebSocketServer(
    private val context: Context,
    private val port: Int = 47821
) {
    private val wsGuid = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

    private class ActiveSession(
        val socket: Socket,
        val output: OutputStream,
        val writeLock: Any,
        val clientLabel: String,
        val deviceId: String,
        @Volatile var playerSlot: Int,
        @Volatile var profile: String = "pc"
    )

    @Volatile
    private var running = false
    private var serverSocket: ServerSocket? = null

    private val sessionLock = Any()
    private var slot1Session: ActiveSession? = null
    private var slot2Session: ActiveSession? = null

    fun start() {
        if (running) return
        running = true
        thread(isDaemon = true, name = "DuckyPadTvServer") {
            try {
                val server = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress("0.0.0.0", port))
                }
                serverSocket = server
                while (running) {
                    try {
                        val client = server.accept()
                        client.tcpNoDelay = true
                        thread(isDaemon = true, name = "DuckyPadTvClient") {
                            handleClient(client)
                        }
                    } catch (_: Exception) {
                        if (!running) break
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    fun disconnectAllClients() {
        val toClose = mutableListOf<ActiveSession>()
        synchronized(sessionLock) {
            slot1Session?.let { toClose.add(it); slot1Session = null }
            slot2Session?.let { toClose.add(it); slot2Session = null }
        }
        for (s in toClose) closeSessionSocket(s)
        TvHostState.setConnection(1, false)
        TvHostState.setConnection(2, false)
    }

    fun disconnectSlot(slot: Int) {
        val target: ActiveSession?
        synchronized(sessionLock) {
            target = if (slot == 2) {
                slot2Session.also { slot2Session = null }
            } else {
                slot1Session.also { slot1Session = null }
            }
        }
        target?.let { closeSessionSocket(it) }
        TvHostState.setConnection(slot, false)
    }

    fun swapPlayers() {
        val s1: ActiveSession?
        val s2: ActiveSession?
        synchronized(sessionLock) {
            if (!TvHostState.multiPlayerEnabled) return
            s1 = slot1Session
            s2 = slot2Session
            if (s1 == null && s2 == null) return
            slot1Session = s2
            slot2Session = s1
            slot1Session?.playerSlot = 1
            slot2Session?.playerSlot = 2
        }
        TvHostState.swapPlayerVisuals()
        s2?.let { notifySlotAssigned(it, 1) }
        s1?.let { notifySlotAssigned(it, 2) }
    }

    fun stop() {
        running = false
        disconnectAllClients()
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        val input = BufferedInputStream(socket.getInputStream())
        val output = socket.getOutputStream()
        val writeLock = Any()
        var session: ActiveSession? = null

        try {
            val requestHeaders = readHttpHeaders(input) ?: return
            val requestLine = requestHeaders.firstOrNull() ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val path = parts[1].substringBefore('?')

            val headersMap = mutableMapOf<String, String>()
            for (i in 1 until requestHeaders.size) {
                val line = requestHeaders[i]
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headersMap[line.substring(0, idx).trim().lowercase()] =
                        line.substring(idx + 1).trim()
                }
            }

            if (path == "/ws" && headersMap["upgrade"]?.equals("websocket", ignoreCase = true) == true) {
                val key = headersMap["sec-websocket-key"] ?: return
                val accept = Base64.encodeToString(
                    MessageDigest.getInstance("SHA-1")
                        .digest((key + wsGuid).toByteArray(StandardCharsets.UTF_8)),
                    Base64.NO_WRAP
                )
                val handshake = "HTTP/1.1 101 Switching Protocols\r\n" +
                    "Upgrade: websocket\r\n" +
                    "Connection: Upgrade\r\n" +
                    "Sec-WebSocket-Accept: $accept\r\n\r\n"
                synchronized(writeLock) {
                    output.write(handshake.toByteArray(StandardCharsets.US_ASCII))
                    output.flush()
                }

                socket.soTimeout = 6000
                val pairFrame = readFrame(input) ?: return
                if (pairFrame.opcode != 1) return
                val pairJson = try {
                    JSONObject(String(pairFrame.payload, StandardCharsets.UTF_8))
                } catch (_: Exception) {
                    return
                }

                if (pairJson.optString("type") != "pair" || pairJson.optString("pin") != TvHostState.pin) {
                    sendTextFrame(
                        output,
                        writeLock,
                        JSONObject().put("type", "error").put("message", "That PIN is not correct.").toString()
                    )
                    sendCloseFrame(output, writeLock)
                    return
                }

                val clientLabel = when (pairJson.optString("client")) {
                    "android" -> "Android app"
                    "web" -> "Web / Safari"
                    else -> "Phone"
                }
                val deviceId = pairJson.optString("deviceId", "").take(64).ifBlank {
                    socket.inetAddress?.hostAddress ?: System.nanoTime().toString()
                }
                val requestedSlot = when {
                    pairJson.has("player") -> pairJson.optInt("player", 0)
                    pairJson.has("preferredPlayer") -> pairJson.optInt("preferredPlayer", 0)
                    else -> 0
                }

                val toReplace = mutableListOf<ActiveSession>()
                var rejection: String? = null
                var assignedSlot = 1

                synchronized(sessionLock) {
                    if (requestedSlot == 2 && !TvHostState.multiPlayerEnabled) {
                        rejection = "TV host is in 1-Player mode. Enable 2P Dual on TV first."
                    } else {
                        val resolved = resolveTargetSlotLocked(requestedSlot, deviceId)
                        if (resolved <= 0) {
                            rejection = "Player 1 and Player 2 slots are both active. Pick P1 or P2 explicitly to take over."
                        } else {
                            assignedSlot = resolved
                            if (assignedSlot == 1 && slot2Session?.deviceId == deviceId) {
                                slot2Session?.let { toReplace.add(it) }
                                slot2Session = null
                                TvHostState.setConnection(2, false)
                            } else if (assignedSlot == 2 && slot1Session?.deviceId == deviceId) {
                                slot1Session?.let { toReplace.add(it) }
                                slot1Session = null
                                TvHostState.setConnection(1, false)
                            }

                            val newSess = ActiveSession(socket, output, writeLock, clientLabel, deviceId, assignedSlot)
                            if (assignedSlot == 2) {
                                slot2Session?.let { toReplace.add(it) }
                                slot2Session = newSess
                            } else {
                                slot1Session?.let { toReplace.add(it) }
                                slot1Session = newSess
                            }
                            session = newSess
                        }
                    }
                }

                if (rejection != null) {
                    sendTextFrame(
                        output,
                        writeLock,
                        JSONObject().put("type", "error").put("message", rejection).toString()
                    )
                    sendCloseFrame(output, writeLock)
                    return
                }

                val active = session ?: return
                for (old in toReplace) closeSessionSocket(old)

                socket.soTimeout = 30000
                TvHostState.setConnection(active.playerSlot, true, clientLabel)

                val maxPlayers = if (TvHostState.multiPlayerEnabled) 2 else 1
                val pairedPayload = JSONObject()
                    .put("type", "paired")
                    .put("host", "tv")
                    .put("hostName", Build.MODEL ?: "Android TV")
                    .put("wifiOnly", true)
                    .put("player", active.playerSlot)
                    .put("maxPlayers", maxPlayers)
                    .put("p1Connected", TvHostState.player1.connected)
                    .put("p2Connected", TvHostState.player2.connected)
                    .put("profile", active.profile)
                    .put("gamepadReady", TvHostState.driverReady)
                    .put("gamepadStatus", TvHostState.driverMode)
                    .put("supportsRumble", false)
                    .put("supportsAnalog", true)
                    .toString()
                sendTextFrame(output, writeLock, pairedPayload)

                while (running && !socket.isClosed) {
                    val frame = readFrame(input) ?: break
                    when (frame.opcode) {
                        0x8 -> {
                            sendCloseFrame(output, writeLock)
                            break
                        }
                        0x9 -> sendPongFrame(output, writeLock, frame.payload)
                        0x1 -> handleWsMessage(active, String(frame.payload, StandardCharsets.UTF_8))
                    }
                }
            } else {
                serveHttpRequest(path, output)
            }
        } catch (_: Exception) {
        } finally {
            val active = session
            if (active != null) {
                var clearedSlot = 0
                synchronized(sessionLock) {
                    if (slot1Session === active) {
                        slot1Session = null
                        clearedSlot = 1
                    } else if (slot2Session === active) {
                        slot2Session = null
                        clearedSlot = 2
                    }
                }
                if (clearedSlot > 0) {
                    TvHostState.setConnection(clearedSlot, false)
                }
            }
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private fun resolveTargetSlotLocked(requestedSlot: Int, deviceId: String): Int {
        if (requestedSlot == 1 || requestedSlot == 2) return requestedSlot
        if (!TvHostState.multiPlayerEnabled) return 1
        if (slot1Session?.deviceId == deviceId) return 1
        if (slot2Session?.deviceId == deviceId) return 2
        if (slot1Session == null) return 1
        if (slot2Session == null) return 2
        return -1
    }

    private fun handleWsMessage(session: ActiveSession, text: String) {
        val json = try { JSONObject(text) } catch (_: Exception) { return }
        when (json.optString("type")) {
            "ping" -> {
                if (json.has("id")) {
                    val pong = JSONObject().put("type", "pong").put("id", json.get("id")).toString()
                    try { sendTextFrame(session.output, session.writeLock, pong) } catch (_: Exception) {}
                }
            }
            "switch_player" -> {
                val target = if (json.has("player")) {
                    json.optInt("player", session.playerSlot)
                } else {
                    if (session.playerSlot == 1) 2 else 1
                }
                handleSwitchPlayerRequest(session, target)
            }
            "profile" -> {
                val p = json.optString("profile", "pc")
                session.profile = p
                TvHostState.setProfile(session.playerSlot, p)
            }
            "reset" -> TvHostState.resetControls(session.playerSlot)
            "button" -> {
                val control = json.optString("control")
                if (control.isNotBlank() && json.has("down")) {
                    TvHostState.updateButton(session.playerSlot, control, json.optBoolean("down", false))
                }
            }
            "trigger" -> {
                val control = json.optString("control")
                if (control.isNotBlank() && json.has("value")) {
                    TvHostState.updateTrigger(session.playerSlot, control, json.optDouble("value", 0.0).toFloat())
                }
            }
            "stick" -> {
                val stick = json.optString("stick")
                if (stick == "left" || stick == "right") {
                    val x = json.optDouble("x", 0.0).toFloat()
                    val y = json.optDouble("y", 0.0).toFloat()
                    TvHostState.updateStick(session.playerSlot, stick, x, y)
                }
            }
        }
    }

    private fun handleSwitchPlayerRequest(requester: ActiveSession, targetSlot: Int) {
        if (!TvHostState.multiPlayerEnabled || (targetSlot != 1 && targetSlot != 2)) {
            notifySlotAssigned(requester, requester.playerSlot)
            return
        }
        var otherSession: ActiveSession? = null
        var otherNewSlot = 0
        var changed = false

        synchronized(sessionLock) {
            val cur = when {
                slot1Session === requester -> 1
                slot2Session === requester -> 2
                else -> 0
            }
            if (cur == 0 || cur == targetSlot) {
                notifySlotAssigned(requester, requester.playerSlot)
                return
            }

            changed = true
            if (targetSlot == 2) {
                otherSession = slot2Session
                slot2Session = requester
                slot1Session = otherSession
                requester.playerSlot = 2
                otherSession?.let {
                    it.playerSlot = 1
                    otherNewSlot = 1
                }
            } else {
                otherSession = slot1Session
                slot1Session = requester
                slot2Session = otherSession
                requester.playerSlot = 1
                otherSession?.let {
                    it.playerSlot = 2
                    otherNewSlot = 2
                }
            }
        }

        if (changed) {
            TvHostState.swapPlayerVisuals()
            notifySlotAssigned(requester, targetSlot)
            val targetOther = otherSession
            if (targetOther != null && otherNewSlot != 0) {
                notifySlotAssigned(targetOther, otherNewSlot)
            }
        }
    }

    private fun notifySlotAssigned(session: ActiveSession, slot: Int) {
        val payload = JSONObject()
            .put("type", "slot_assigned")
            .put("player", slot)
            .put("maxPlayers", if (TvHostState.multiPlayerEnabled) 2 else 1)
            .toString()
        thread(isDaemon = true) {
            try {
                sendTextFrame(session.output, session.writeLock, payload)
            } catch (_: Exception) {
            }
        }
    }

    private fun closeSessionSocket(session: ActiveSession) {
        try {
            sendCloseFrame(session.output, session.writeLock)
        } catch (_: Exception) {
        }
        try {
            session.socket.close()
        } catch (_: Exception) {
        }
    }

    private fun serveHttpRequest(rawPath: String, output: OutputStream) {
        if (rawPath == "/api/status") {
            val maxP = if (TvHostState.multiPlayerEnabled) 2 else 1
            val statusJson = JSONObject()
                .put("app", "DuckyPad")
                .put("host", "tv")
                .put("hostName", Build.MODEL ?: "Android TV")
                .put("wifiOnly", true)
                .put("maxPlayers", maxP)
                .put("p1Connected", TvHostState.player1.connected)
                .put("p2Connected", TvHostState.player2.connected)
                .put("phoneConnected", TvHostState.isAnyPhoneConnected)
                .put("gamepadReady", TvHostState.driverReady)
                .put("gamepadMode", TvHostState.driverMode)
                .put("profile", TvHostState.player1.profile)
                .toString()
                .toByteArray(StandardCharsets.UTF_8)
            writeHttpResponse(output, "200 OK", "application/json; charset=utf-8", statusJson)
            return
        }

        val assetName = when (rawPath) {
            "/", "/index.html" -> "index.html"
            "/duck.svg" -> "duck.svg"
            "/app-icon.svg" -> "app-icon.svg"
            "/apple-touch-icon.png" -> "apple-touch-icon.png"
            "/site.webmanifest" -> "site.webmanifest"
            else -> null
        }
        if (assetName == null) {
            writeHttpResponse(output, "404 Not Found", "text/plain; charset=utf-8", "Not found".toByteArray())
            return
        }

        val contentType = when {
            assetName.endsWith(".html") -> "text/html; charset=utf-8"
            assetName.endsWith(".svg") -> "image/svg+xml"
            assetName.endsWith(".png") -> "image/png"
            assetName.endsWith(".webmanifest") -> "application/manifest+json; charset=utf-8"
            else -> "application/octet-stream"
        }

        try {
            val bytes = context.assets.open(assetName).use { it.readBytes() }
            writeHttpResponse(output, "200 OK", contentType, bytes)
        } catch (_: Exception) {
            writeHttpResponse(output, "404 Not Found", "text/plain; charset=utf-8", "Asset missing".toByteArray())
        }
    }

    private fun writeHttpResponse(output: OutputStream, status: String, contentType: String, body: ByteArray) {
        val header = "HTTP/1.1 $status\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
        output.write(body)
        output.flush()
    }

    private fun readHttpHeaders(input: InputStream): List<String>? {
        val lines = mutableListOf<String>()
        val lineBuf = ByteArrayOutputStream()
        var prev = -1
        var totalBytes = 0
        while (totalBytes < 16384) {
            val b = input.read()
            if (b == -1) return null
            totalBytes++
            if (prev == '\r'.code && b == '\n'.code) {
                val raw = lineBuf.toByteArray()
                val line = String(raw, 0, (raw.size - 1).coerceAtLeast(0), StandardCharsets.US_ASCII)
                lineBuf.reset()
                if (line.isEmpty()) return lines
                lines.add(line)
            } else {
                lineBuf.write(b)
            }
            prev = b
        }
        return null
    }

    private class WsFrame(val opcode: Int, val payload: ByteArray)

    private fun readFrame(input: InputStream): WsFrame? {
        val b1 = input.read()
        val b2 = input.read()
        if (b1 == -1 || b2 == -1) return null

        val opcode = b1 and 0x0F
        val masked = (b2 and 0x80) != 0
        var length = (b2 and 0x7F).toLong()

        if (length == 126L) {
            val hi = input.read()
            val lo = input.read()
            if (hi == -1 || lo == -1) return null
            length = ((hi shl 8) or lo).toLong()
        } else if (length == 127L) {
            var v = 0L
            for (i in 0 until 8) {
                val byteVal = input.read()
                if (byteVal == -1) return null
                v = (v shl 8) or byteVal.toLong()
            }
            length = v
        }

        if (length < 0 || length > 65536) return null

        val mask = if (masked) ByteArray(4).also { readFully(input, it) } else null
        val payload = ByteArray(length.toInt()).also { readFully(input, it) }
        if (mask != null) {
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            }
        }
        return WsFrame(opcode, payload)
    }

    private fun readFully(input: InputStream, dest: ByteArray) {
        var offset = 0
        while (offset < dest.size) {
            val read = input.read(dest, offset, dest.size - offset)
            if (read == -1) throw EOFException()
            offset += read
        }
    }

    private fun sendTextFrame(output: OutputStream, writeLock: Any, text: String) {
        sendRawFrame(output, writeLock, 0x81, text.toByteArray(StandardCharsets.UTF_8))
    }

    private fun sendPongFrame(output: OutputStream, writeLock: Any, payload: ByteArray) {
        sendRawFrame(output, writeLock, 0x8A, payload)
    }

    private fun sendCloseFrame(output: OutputStream, writeLock: Any) {
        sendRawFrame(output, writeLock, 0x88, ByteArray(0))
    }

    private fun sendRawFrame(output: OutputStream, writeLock: Any, firstByte: Int, payload: ByteArray) {
        synchronized(writeLock) {
            output.write(firstByte)
            val len = payload.size
            when {
                len < 126 -> output.write(len)
                len <= 65535 -> {
                    output.write(126)
                    output.write((len shr 8) and 0xFF)
                    output.write(len and 0xFF)
                }
                else -> {
                    output.write(127)
                    for (shift in 56 downTo 0 step 8) {
                        output.write(((len.toLong() shr shift) and 0xFF).toInt())
                    }
                }
            }
            if (len > 0) output.write(payload)
            output.flush()
        }
    }
}
