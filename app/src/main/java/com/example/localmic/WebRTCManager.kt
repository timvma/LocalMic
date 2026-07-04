package com.example.localmic

import android.content.Context
import android.util.Log
import kotlin.math.pow
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpSender
import org.webrtc.SessionDescription
import java.nio.ByteBuffer

class WebRTCManager(
    private val context: Context
) {
    private var factory: PeerConnectionFactory? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private val senders = mutableMapOf<PeerConnection, RtpSender>()
    private val dataChannels = mutableMapOf<PeerConnection, DataChannel>()

    private data class AudioProcessingConfig(
        val echoCancellation: Boolean = false,
        val noiseSuppression: Boolean = false,
        val autoGainControl: Boolean = false
    )
    private var audioProcessingConfig = AudioProcessingConfig()

    @Volatile private var disposed = false

    @Volatile var useManualMode = false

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
        if (disposed || audioSource != null) return
        val config = audioProcessingConfig
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("goog.echoCancellation", config.echoCancellation.toString()))
            mandatory.add(MediaConstraints.KeyValuePair("goog.noiseSuppression", config.noiseSuppression.toString()))
            mandatory.add(MediaConstraints.KeyValuePair("goog.autoGainControl", config.autoGainControl.toString()))
        }
        audioSource = factory?.createAudioSource(constraints)
        audioTrack = factory?.createAudioTrack(AUDIO_TRACK_ID, audioSource)
        audioTrack?.setEnabled(true)
        Log.d(TAG, "Audio track created")
    }

    fun setAudioEnabled(enabled: Boolean) {
        webrtcHandler.post {
            audioTrack?.setEnabled(enabled)
            Log.d(TAG, "Audio track enabled: $enabled")
        }
    }

    fun setGain(gainDb: Float) {
        webrtcHandler.post {
            val linear = 10.0.pow(gainDb / 20.0).toFloat()
            audioTrack?.setVolume(linear.toDouble())
            Log.d(TAG, "Gain set to ${gainDb} dB")
        }
    }

    fun updateAudioProcessing(
        echoCancellation: Boolean,
        noiseSuppression: Boolean,
        autoGainControl: Boolean
    ) {
        webrtcHandler.post {
            if (disposed) return@post
            audioProcessingConfig = AudioProcessingConfig(echoCancellation, noiseSuppression, autoGainControl)
            audioSource?.dispose()
            val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("goog.echoCancellation", echoCancellation.toString()))
                mandatory.add(MediaConstraints.KeyValuePair("goog.noiseSuppression", noiseSuppression.toString()))
                mandatory.add(MediaConstraints.KeyValuePair("goog.autoGainControl", autoGainControl.toString()))
            }
            audioSource = factory?.createAudioSource(constraints)
            val newTrack = factory?.createAudioTrack(AUDIO_TRACK_ID, audioSource)
            for ((_, sender) in senders) {
                sender.setTrack(newTrack, false)
            }
            audioTrack = newTrack
            audioTrack?.setEnabled(true)
            Log.d(TAG, "Audio processing updated: EC=$echoCancellation NS=$noiseSuppression AGC=$autoGainControl")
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
            val sender = pc.addTrack(it, listOf("stream0"))
            if (sender != null) {
                senders[pc] = sender
            }
            Log.d(TAG, "Audio track attached")
        }
    }

    fun setupDataChannel(pc: PeerConnection) {
        if (disposed) return
        val init = DataChannel.Init().apply {
            ordered = false
            maxRetransmits = 0
        }
        val dc = pc.createDataChannel("audio", init)
        dataChannels[pc] = dc
        Log.d(TAG, "DataChannel created for peer")
    }

    fun broadcastAudio(data: ByteArray) {
        webrtcHandler.post {
            for ((pc, dc) in dataChannels) {
                if (dc.state() == DataChannel.State.OPEN) {
                    dc.send(DataChannel.Buffer(ByteBuffer.wrap(data), true))
                }
            }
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
        webrtcHandler.post {
            senders.remove(pc)
            dataChannels.remove(pc)
            pc.dispose()
        }
    }

    fun dispose() {
        disposed = true
        webrtcHandler.post {
            audioTrack?.setEnabled(false)
            audioSource?.dispose()
            senders.clear()
            dataChannels.clear()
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
