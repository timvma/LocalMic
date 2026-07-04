package com.example.localmic

import android.util.Log
import fi.iki.elonen.NanoWSD
import org.json.JSONObject
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import java.util.concurrent.ConcurrentHashMap

class SignalingServer(
    private val webRTCManager: WebRTCManager
) {
    private data class ClientSession(
        val clientId: String,
        val webSocket: NanoWSD.WebSocket,
        val peerConnection: PeerConnection
    )

    private val clients = ConcurrentHashMap<String, ClientSession>()
    private val wsToClientId = ConcurrentHashMap<NanoWSD.WebSocket, String>()
    private var clientIdCounter = 0

    var onClientCountChanged: ((Int) -> Unit)? = null

    private fun updateClientCount() {
        val active = clients.count { wsToClientId.containsValue(it.key) }
        onClientCountChanged?.invoke(active)
    }

    fun onWebSocketOpen(ws: NanoWSD.WebSocket) {
        Log.d(TAG, "WebSocket client connected")
    }

    fun onWebSocketMessage(ws: NanoWSD.WebSocket, message: String) {
        try {
            val json = JSONObject(message)
            val type = json.optString("type")

            when (type) {
                "join" -> handleJoin(ws)
                "answer" -> handleAnswer(ws, json)
                "ice-candidate" -> handleIceCandidate(ws, json)
                "ping" -> {} // keepalive
                else -> Log.w(TAG, "Unknown message type: $type")
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to parse signaling message", t)
        }
    }

    fun onWebSocketClose(ws: NanoWSD.WebSocket) {
        val clientId = wsToClientId.remove(ws)
        if (clientId != null) {
            // We NO LONGER dispose the PeerConnection here.
            // This allows the browser to stay connected to audio even if the 
            // WebSocket is throttled/closed by the OS when the screen is off.
            Log.d(TAG, "WebSocket closed for $clientId, keeping PeerConnection alive")
        }
    }

    private fun handleJoin(ws: NanoWSD.WebSocket) {
        webRTCManager.post {
            // Dispose any PeerConnections whose ICE has failed (client disappeared)
            val failedIds = clients.filter { (_, session) ->
                session.peerConnection.iceConnectionState() == PeerConnection.IceConnectionState.FAILED
            }.keys
            for (id in failedIds) {
                clients.remove(id)?.let { session ->
                    wsToClientId.entries.removeIf { it.value == id }
                    webRTCManager.disposePeerConnection(session.peerConnection)
                    Log.d(TAG, "Cleaned up failed PeerConnection for $id")
                }
            }

            // Check if this WebSocket already has a session and clean it up
            wsToClientId[ws]?.let { oldId ->
                clients.remove(oldId)?.let { session ->
                    webRTCManager.disposePeerConnection(session.peerConnection)
                }
            }

            val clientId = "client_${++clientIdCounter}"
            Log.d(TAG, "Client $clientId joining (manualMode=${webRTCManager.useManualMode})")

            if (!webRTCManager.useManualMode) {
                webRTCManager.setupAudio()
            }

            val pc = webRTCManager.createPeerConnection(
                onIceCandidate = { candidate -> sendIceCandidate(clientId, candidate) },
                onConnectionState = { state -> onConnectionStateChange(clientId, state) }
            )
            if (pc == null) {
                Log.e(TAG, "Failed to create PeerConnection for client $clientId")
                return@post
            }

            if (webRTCManager.useManualMode) {
                webRTCManager.setupDataChannel(pc)
            } else {
                webRTCManager.addTracks(pc)
            }

            val session = ClientSession(clientId, ws, pc)
            clients[clientId] = session
            wsToClientId[ws] = clientId
            updateClientCount()

            webRTCManager.createOffer(pc) { sdp -> sendOffer(clientId, sdp) }
        }
    }

    private fun handleAnswer(ws: NanoWSD.WebSocket, json: JSONObject) {
        val session = findSession(ws) ?: return
        val sdp = json.optString("sdp")
        if (sdp.isNotEmpty()) {
            webRTCManager.post {
                webRTCManager.setRemoteDescription(session.peerConnection, sdp)
            }
        }
    }

    private fun handleIceCandidate(ws: NanoWSD.WebSocket, json: JSONObject) {
        val session = findSession(ws) ?: return
        val candidate = json.optString("candidate")
        val sdpMid = json.optString("sdpMid")
        val sdpMLineIndex = json.optInt("sdpMLineIndex", -1)
        if (candidate.isNotEmpty() && sdpMid.isNotEmpty() && sdpMLineIndex >= 0) {
            webRTCManager.post {
                webRTCManager.addIceCandidate(session.peerConnection, candidate, sdpMid, sdpMLineIndex)
            }
        }
    }

    private fun findSession(ws: NanoWSD.WebSocket): ClientSession? {
        val clientId = wsToClientId[ws] ?: return null
        return clients[clientId]
    }

    private fun sendOffer(clientId: String, sdp: String) {
        try {
            val json = JSONObject().apply {
                put("type", "offer")
                put("sdp", sdp)
            }
            clients[clientId]?.webSocket?.send(json.toString())
        } catch (t: Throwable) {
            Log.e(TAG, "sendOffer failed for client $clientId", t)
        }
    }

    private fun sendIceCandidate(clientId: String, candidate: IceCandidate) {
        try {
            val json = JSONObject().apply {
                put("type", "ice-candidate")
                put("candidate", candidate.sdp)
                put("sdpMid", candidate.sdpMid)
                put("sdpMLineIndex", candidate.sdpMLineIndex)
            }
            clients[clientId]?.webSocket?.send(json.toString())
        } catch (t: Throwable) {
            Log.e(TAG, "sendIceCandidate failed for client $clientId", t)
        }
    }

    private fun onConnectionStateChange(clientId: String, state: PeerConnection.IceConnectionState) {
        Log.d(TAG, "Client $clientId ICE connection state: $state")
        if (state == PeerConnection.IceConnectionState.CLOSED) {
            Log.w(TAG, "ICE state $state for client $clientId — cleaning up")
            clients.remove(clientId)?.let { session ->
                wsToClientId.entries.removeIf { it.value == clientId }
                webRTCManager.disposePeerConnection(session.peerConnection)
                updateClientCount()
            }
        }
    }

    fun reset() {
        for ((clientId, session) in clients.entries) {
            webRTCManager.disposePeerConnection(session.peerConnection)
            wsToClientId.remove(session.webSocket)
        }
        clients.clear()
        updateClientCount()
    }

    companion object {
        private const val TAG = "SignalingServer"
    }
}
