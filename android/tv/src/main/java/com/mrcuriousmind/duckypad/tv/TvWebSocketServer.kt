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
 * Pure Kotlin HTTP + RFC 6455 WebSocket host for Android TV (Wi-Fi only).
 * Serves both Web/iOS controller assets and native Android Mobile WebSocket sessions.
 */
class TvWebSocketServer(
    private val context: Context,
    private val port: Int = 47821
) {
    private val wsGuid = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

    @Volatile
    private var running = false
    private var serverSocket: ServerSocket? = null

    private val clientLock = Any()
    private var activeClientSocket: Socket? = null
    private var activeWriteLock: Any? = null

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

    fun disconnectCurrentClient(reason: String) {
        val sock: Socket?
        synchronized(clientLock) {
            sock = activeClientSocket
            activeClientSocket = null
            activeWriteLock = null
        }
        try { sock?.close() } catch (_: Exception) {}
        TvHostState.setConnection(false)
    }

    fun stop() {
        running = false
        disconnectCurrentClient("Server stopping")
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        val input = BufferedInputStream(socket.getInputStream())
        val output = socket.getOutputStream()
        val writeLock = Any()
        var registeredAsActive = false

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
                val pairJson = try { JSONObject(String(pairFrame.payload, StandardCharsets.UTF_8)) } catch (_: Exception) { return }
                if (pairJson.optString("type") != "pair" || pairJson.optString("pin") != TvHostState.pin) {
                    sendTextFrame(output, writeLock, JSONObject().put("type", "error").put("message", "That PIN is not correct.").toString())
                    sendCloseFrame(output, writeLock)
                    return
                }

                val clientLabel = when (pairJson.optString("client")) {
                    "android" -> "Android app"
                    "web" -> "Web / Safari"
                    else -> "Phone"
                }

                var previousSocket: Socket? = null
                synchronized(clientLock) {
                    previousSocket = activeClientSocket
                    activeClientSocket = socket
                    activeWriteLock = writeLock
                    registeredAsActive = true
                }
                try { previousSocket?.close() } catch (_: Exception) {}

                socket.soTimeout = 30000
                TvHostState.setConnection(true, clientLabel)

                val pairedPayload = JSONObject()
                    .put("type", "paired")
                    .put("host", "tv")
                    .put("hostName", Build.MODEL ?: "Android TV")
                    .put("wifiOnly", true)
                    .put("player", 1)
                    .put("maxPlayers", 1)
                    .put("profile", TvHostState.activeProfile)
                    .put("gamepadReady", true)
                    .put("gamepadStatus", if (TvHostState.imeReady) "DuckyPad TV Gamepad active" else "Enable DuckyPad TV Keyboard in TV settings")
                    .put("supportsRumble", false)
                    .put("supportsAnalog", false)
                    .toString()
                sendTextFrame(output, writeLock, pairedPayload)

                while (running && !socket.isClosed) {
                    val frame = readFrame(input) ?: break
                    when (frame.opcode) {
                        0x8 -> {
                            sendCloseFrame(output, writeLock)
                            break
                        }
                        0x9 -> {
                            sendPongFrame(output, writeLock, frame.payload)
                        }
                        0x1 -> {
                            val msg = String(frame.payload, StandardCharsets.UTF_8)
                            handleWsMessage(msg, output, writeLock)
                        }
                    }
                }
            } else {
                serveHttpRequest(path, output)
            }
        } catch (_: Exception) {
        } finally {
            if (registeredAsActive) {
                var wasActive = false
                synchronized(clientLock) {
                    if (activeClientSocket === socket) {
                        activeClientSocket = null
                        activeWriteLock = null
                        wasActive = true
                    }
                }
                if (wasActive) {
                    TvHostState.setConnection(false)
                }
            }
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private fun handleWsMessage(text: String, output: OutputStream, writeLock: Any) {
        val json = try { JSONObject(text) } catch (_: Exception) { return }
        when (json.optString("type")) {
            "ping" -> {
                if (json.has("id")) {
                    val pong = JSONObject().put("type", "pong").put("id", json.get("id")).toString()
                    sendTextFrame(output, writeLock, pong)
                }
            }
            "profile" -> TvHostState.setProfile(json.optString("profile", "pc"))
            "reset" -> TvHostState.resetControls()
            "button" -> {
                val control = json.optString("control")
                if (control.isNotBlank() && json.has("down")) {
                    TvHostState.updateButton(control, json.optBoolean("down", false))
                }
            }
            "trigger" -> {
                val control = json.optString("control")
                if (control.isNotBlank() && json.has("value")) {
                    TvHostState.updateTrigger(control, json.optDouble("value", 0.0).toFloat())
                }
            }
            "stick" -> {
                val stick = json.optString("stick")
                if (stick == "left" || stick == "right") {
                    val x = json.optDouble("x", 0.0).toFloat()
                    val y = json.optDouble("y", 0.0).toFloat()
                    TvHostState.updateStick(stick, x, y)
                }
            }
        }
    }

    private fun serveHttpRequest(rawPath: String, output: OutputStream) {
        if (rawPath == "/api/status") {
            val statusJson = JSONObject()
                .put("app", "DuckyPad")
                .put("host", "tv")
                .put("hostName", Build.MODEL ?: "Android TV")
                .put("wifiOnly", true)
                .put("maxPlayers", 1)
                .put("p1Connected", TvHostState.isPhoneConnected)
                .put("p2Connected", false)
                .put("phoneConnected", TvHostState.isPhoneConnected)
                .put("gamepadReady", TvHostState.imeReady)
                .put("profile", TvHostState.activeProfile)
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