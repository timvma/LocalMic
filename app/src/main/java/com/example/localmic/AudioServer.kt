package com.example.localmic

import android.content.Context
import android.util.Log
import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import java.io.IOException
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketException
import java.net.SocketTimeoutException

class AudioServer(
    private val context: Context,
    private val signalingServer: SignalingServer
) : NanoWSD(PORT) {

    @Volatile
    var isRunning = false
        private set

    private var serverUrl: String = ""

    val localUrl: String
        get() = if (isRunning) serverUrl else ""

    fun getLocalIpAddress(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                if (networkInterface.isLoopback || !networkInterface.isUp) continue
                val addresses = networkInterface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (!address.isLoopbackAddress && address is InetAddress && (address.hostAddress?.indexOf(':') ?: -1) < 0) {
                        return address.hostAddress ?: continue
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error getting IP address", e)
        }
        return "127.0.0.1"
    }

    fun startServer(): Result<Unit> {
        return try {
            if (isRunning) stopServer()
            super.start(0)
            isRunning = true
            val ip = getLocalIpAddress()
            serverUrl = "http://$ip:$PORT"
            Log.d(TAG, "Server started at $serverUrl")
            Result.success(Unit)
        } catch (e: IOException) {
            Log.e(TAG, "Failed to start server", e)
            isRunning = false
            serverUrl = ""
            Result.failure(e)
        }
    }

    fun stopServer() {
        if (isRunning) {
            super.stop()
            isRunning = false
            serverUrl = ""
            Log.d(TAG, "Server stopped")
        }
    }

    override fun serveHttp(session: IHTTPSession): Response {
        val uri = session.uri
        val response = when {
            uri == "/" || uri == "/index.html" -> serveAsset("index.html", MIME_HTML)
            uri == "/styles.css" -> serveAsset("styles.css", "text/css")
            uri.startsWith("/js/") -> serveAsset(uri.removePrefix("/"), "application/javascript")
            uri == "/audio-processor.js" -> serveAsset("audio-processor.js", "application/javascript")
            uri == "/keepalive" -> newFixedLengthResponse(Response.Status.OK, "text/plain", "ok")
            else -> newFixedLengthResponse(
                Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not Found"
            )
        }
        // Force keep-alive headers to help mobile browsers stay connected
        response.addHeader("Connection", "keep-alive")
        response.addHeader("Keep-Alive", "timeout=60")
        return response
    }

    private fun serveAsset(fileName: String, mimeType: String): Response {
        return try {
            val inputStream = context.assets.open(fileName)
            newChunkedResponse(Response.Status.OK, mimeType, inputStream)
        } catch (e: IOException) {
            Log.e(TAG, "Error reading asset $fileName", e)
            newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not Found")
        }
    }

    override fun openWebSocket(session: IHTTPSession): NanoWSD.WebSocket {
        val path = session.uri
        if (path != "/signaling") {
            return object : NanoWSD.WebSocket(session) {
                override fun onOpen() {
                    close(NanoWSD.WebSocketFrame.CloseCode.NormalClosure, "Unknown endpoint", false)
                }
                override fun onClose(code: NanoWSD.WebSocketFrame.CloseCode?, reason: String?, initiatedByRemote: Boolean) {}
                override fun onMessage(frame: NanoWSD.WebSocketFrame) {}
                override fun onPong(frame: NanoWSD.WebSocketFrame) {}
                override fun onException(e: IOException) {}
            }
        }
        return object : NanoWSD.WebSocket(session) {
            private var closeNotified = false
            private var expectedDisconnect = false

            override fun onOpen() {
                Log.d(TAG, "Signaling WebSocket opened")
                signalingServer.onWebSocketOpen(this)
            }

            override fun onMessage(frame: NanoWSD.WebSocketFrame) {
                val text = try { frame.textPayload } catch (e: Exception) { null }
                if (text != null) {
                    signalingServer.onWebSocketMessage(this, text)
                }
            }

            override fun onClose(code: NanoWSD.WebSocketFrame.CloseCode?, reason: String?, initiatedByRemote: Boolean) {
                val closeReason = reason.orEmpty()
                if (expectedDisconnect || isExpectedCloseReason(closeReason)) {
                    Log.d(TAG, "Signaling WebSocket disconnected")
                } else {
                    Log.d(TAG, "Signaling WebSocket closed: $closeReason")
                }
                notifyCloseOnce()
            }

            override fun onPong(frame: NanoWSD.WebSocketFrame) {}

            override fun onException(e: IOException) {
                if (isExpectedDisconnect(e)) {
                    expectedDisconnect = true
                    Log.d(TAG, "WebSocket disconnected: ${e.message}")
                    notifyCloseOnce()
                    return
                }
                Log.e(TAG, "WebSocket error", e)
            }

            private fun notifyCloseOnce() {
                if (closeNotified) return
                closeNotified = true
                signalingServer.onWebSocketClose(this)
            }
        }
    }

    private fun isExpectedDisconnect(e: IOException): Boolean {
        val message = e.message?.lowercase() ?: return e is SocketException || e is SocketTimeoutException
        return e is SocketException ||
            e is SocketTimeoutException ||
            message.contains("connection reset") ||
            message.contains("read timed out") ||
            message.contains("broken pipe") ||
            message.contains("socket closed") ||
            message.contains("eof")
    }

    private fun isExpectedCloseReason(reason: String): Boolean {
        val normalized = reason.lowercase()
        return normalized.isBlank() ||
            normalized.contains("handler terminated") ||
            normalized.contains("connection reset") ||
            normalized.contains("read timed out") ||
            normalized.contains("socket closed")
    }

    companion object {
        private const val TAG = "AudioServer"
        private const val PORT = 8080
    }
}
