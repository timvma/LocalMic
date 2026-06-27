package com.example.localmic

import android.content.Context
import android.util.Log
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.SessionDescription

class WebRTCManager(
    private val context: Context
) {
    private var factory: PeerConnectionFactory? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null

    @Volatile
    private var disposed = false

    private val initLock = Any()
    @Volatile private var initialized = false
    private val webrtcThread = android.os.HandlerThread("WebRTCThread").apply { start() }
    val webrtcHandler = android.os.Handler(webrtcThread.looper)

    fun post(runnable: Runnable) {
        webrtcHandler.post(runnable)
    }

    fun initialize() {
        webrtcHandler.post {
            synchronized(initLock) {
                if (initialized) return@synchronized
                try {
                    PeerConnectionFactory.InitializationOptions.builder(context)
                        .setFieldTrials("")
                        .createInitializationOptions()
                        .also { PeerConnectionFactory.initialize(it) }

                    factory = PeerConnectionFactory.builder()
                        .createPeerConnectionFactory()
                    initialized = true
                } catch (e: Exception) {
                    Log.e(TAG, "WebRTC init error", e)
                }
            }
        }
    }

    fun setupAudio() {
        webrtcHandler.post {
            if (disposed || audioSource != null) return@post
            val constraints = MediaConstraints()
            audioSource = factory?.createAudioSource(constraints)
            audioTrack = factory?.createAudioTrack(AUDIO_TRACK_ID, audioSource)
            audioTrack?.setEnabled(true)
            Log.d(TAG, "Audio track created")
        }
    }

    fun setAudioEnabled(enabled: Boolean) {
        webrtcHandler.post {
            audioTrack?.setEnabled(enabled)
            Log.d(TAG, "Audio track enabled: $enabled")
        }
    }

    fun createPeerConnection(
        onIceCandidate: (IceCandidate) -> Unit,
        onConnectionState: (PeerConnection.IceConnectionState) -> Unit
    ): PeerConnection? {
        val iceServers = listOf(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer())
        val config = PeerConnection.RTCConfiguration(iceServers)
        config.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN

        return factory?.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                state?.let { onConnectionState(it) }
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(candidate: IceCandidate?) {
                candidate?.let { onIceCandidate(it) }
            }
            override fun onIceCandidatesRemoved(candidates: Array<IceCandidate>) {}
            override fun onAddStream(stream: org.webrtc.MediaStream?) {}
            override fun onRemoveStream(stream: org.webrtc.MediaStream?) {}
            override fun onDataChannel(channel: org.webrtc.DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(receiver: org.webrtc.RtpReceiver?, streams: Array<out org.webrtc.MediaStream>?) {}
        })
    }

    fun addTracks(pc: PeerConnection) {
        audioTrack?.let {
            pc.addTrack(it, listOf("stream0"))
            Log.d(TAG, "Audio track attached")
        }
    }

    fun createOffer(pc: PeerConnection, onSdp: (String) -> Unit) {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "false"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
        }
        pc.createOffer(object : org.webrtc.SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                sdp?.let {
                    pc.setLocalDescription(object : org.webrtc.SdpObserver {
                        override fun onCreateSuccess(p0: SessionDescription?) {}
                        override fun onSetSuccess() {}
                        override fun onCreateFailure(p0: String?) {}
                        override fun onSetFailure(p0: String?) {}
                    }, it)
                    onSdp(it.description)
                }
            }
            override fun onCreateFailure(p0: String?) {}
            override fun onSetSuccess() {}
            override fun onSetFailure(p0: String?) {}
        }, constraints)
    }

    fun setRemoteDescription(pc: PeerConnection, sdp: String) {
        val sessionDesc = SessionDescription(SessionDescription.Type.ANSWER, sdp)
        pc.setRemoteDescription(object : org.webrtc.SdpObserver {
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onSetSuccess() {}
            override fun onCreateFailure(p0: String?) {}
            override fun onSetFailure(p0: String?) {}
        }, sessionDesc)
    }

    fun addIceCandidate(pc: PeerConnection, sdp: String, sdpMid: String, sdpMLineIndex: Int) {
        pc.addIceCandidate(IceCandidate(sdpMid, sdpMLineIndex, sdp))
    }

    fun disposePeerConnection(pc: PeerConnection) {
        webrtcHandler.post { pc.dispose() }
    }

    fun dispose() {
        disposed = true
        webrtcHandler.post {
            audioTrack?.setEnabled(false)
            audioSource?.dispose()
            factory?.dispose()
            audioTrack = null
            audioSource = null
            factory = null
            webrtcThread.quitSafely()
        }
    }

    companion object {
        private const val TAG = "WebRTCManager"
        private const val AUDIO_TRACK_ID = "local_audio_track"
    }
}
