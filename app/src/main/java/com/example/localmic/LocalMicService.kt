package com.example.localmic

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/** UI-facing snapshot of the streaming service, published via [LocalMicService.state]. */
data class ServiceState(
    val isRunning: Boolean = false,
    val url: String = "",
    val errorMessage: String? = null,
    val audioLevel: Float = 0f,
    val connectedClients: Int = 0,
    val wifiName: String? = null,
    val audioSettings: AudioSettings = AudioSettings(),
    val isGated: Boolean = false
)

enum class AudioMode { STANDARD, MANUAL }

data class AudioSettings(
    val gainDb: Float = 0f,
    val gateEnabled: Boolean = true,
    val gateThreshold: Float = 0.05f,
    val gateHangTimeMs: Long = 500L,
    val selectedMicDeviceId: Int? = null,
    val echoCancellation: Boolean = false,
    val noiseSuppression: Boolean = false,
    val autoGainControl: Boolean = false,
    val audioMode: AudioMode = AudioMode.STANDARD
)

/**
 * Foreground service (type = microphone) that owns the WebRTC + signaling + HTTP stack so the
 * phone keeps capturing and streaming its mic even when the screen is off / the app is
 * backgrounded. A microphone-typed foreground service is the only sanctioned way to keep mic
 * access in the background on Android 9+; partial wake + WiFi(HIGH_PERF) locks keep the CPU and
 * WiFi radio alive through screen-off.
 */
class LocalMicService : Service() {

    private var webRTCManager: WebRTCManager? = null
    private var signalingServer: SignalingServer? = null
    private var audioServer: AudioServer? = null
    private var audioRecordCapture: AudioRecordCapture? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var monitorJob: Job? = null

    // Set synchronously on the main thread before any async start work is dispatched, so a
    // double tap / redelivery can't kick off two concurrent server binds on port 8080.
    @Volatile
    private var active = false

    // Server start does blocking IO (socket bind + NetworkInterface walk) — must stay off the
    // main thread to avoid ANR / NetworkOnMainThreadException.
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private val notificationManager by lazy {
        getSystemService(NotificationManager::class.java)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        serviceInstance = this
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "LocalMic streaming",
                NotificationManager.IMPORTANCE_LOW
            )
            notificationManager.createNotificationChannel(channel)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                teardown()
                return START_NOT_STICKY
            }
            else -> {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    _state.value = ServiceState(errorMessage = "Microphone permission required")
                    stopSelf()
                    return START_NOT_STICKY
                }

                try {
                    ServiceCompat.startForeground(
                        this,
                        NOTIFICATION_ID,
                        buildNotification(null),
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                        else 0
                    )
                } catch (t: Throwable) {
                    Log.e(TAG, "startForeground failed", t)
                    releaseLocks()
                    _state.value = ServiceState(errorMessage = "Could not start foreground service")
                    stopSelf()
                    return START_NOT_STICKY
                }

                if (active) return START_NOT_STICKY
                active = true

                acquireLocks()
                ioExecutor.execute { buildAndStartStack() }
                return START_NOT_STICKY
            }
        }
    }

    private fun buildAndStartStack() {
        webRTCManager = WebRTCManager(
            context = applicationContext
        )
        webRTCManager?.initialize()
        webRTCManager?.useManualMode = _state.value.audioSettings.audioMode == AudioMode.MANUAL

        val signaling = SignalingServer(webRTCManager!!)
        signaling.onClientCountChanged = { count ->
            _state.value = _state.value.copy(connectedClients = count)
        }
        signalingServer = signaling

        val server = AudioServer(applicationContext, signaling)
        audioServer = server
        server.startServer().fold(
            onSuccess = {
                val url = server.localUrl
                updateWifiName(applicationContext)
                notificationManager.notify(NOTIFICATION_ID, buildNotification(url))
                _state.value = _state.value.copy(
                    isRunning = true,
                    url = url,
                    errorMessage = null
                )
                startAudioMonitoring()
                Log.d(TAG, "Streaming stack started at $url")
            },
            onFailure = { e ->
                Log.e(TAG, "Failed to start audio server", e)
                _state.value = ServiceState(errorMessage = "Failed to start server")
                teardown()
            }
        )
    }

    private fun acquireLocks() {
        val pm = applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "localmic:audio").apply {
            setReferenceCounted(false)
            if (!isHeld) acquire()
        }
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        wifiLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "localmic:wifi").apply {
            setReferenceCounted(false)
            if (!isHeld) acquire()
        }
    }

    private fun startAudioMonitoring() {
        val settings = _state.value.audioSettings
        if (settings.audioMode == AudioMode.MANUAL) {
            startManualCapture()
            return
        }
        monitorJob?.cancel()
        monitorJob = serviceScope.launch {
            val minBufferSize = AudioRecord.getMinBufferSize(
                16000,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )

            if (minBufferSize <= 0) return@launch

            val audioRecord = try {
                if (ContextCompat.checkSelfPermission(this@LocalMicService, Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED
                ) return@launch

                val record = AudioRecord(
                    MediaRecorder.AudioSource.MIC, 16000,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, minBufferSize
                )

                val deviceId = _state.value.audioSettings.selectedMicDeviceId
                if (deviceId != null) {
                    val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    val device = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
                        .find { it.id == deviceId }
                    if (device != null) {
                        if (!record.setPreferredDevice(device)) {
                            Log.w(TAG, "Failed to set preferred audio device $deviceId")
                        }
                    } else {
                        Log.w(TAG, "Selected device $deviceId not found, using default")
                    }
                }

                record
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create AudioRecord", e)
                null
            } ?: return@launch

            var lastSoundTime = 0L

            try {
                audioRecord.startRecording()
                val buffer = ShortArray(minBufferSize)
                while (isActive) {
                    val read = try { 
                        audioRecord.read(buffer, 0, buffer.size) 
                    } catch (e: Exception) { 
                        Log.e(TAG, "Read error", e)
                        -1 
                    }

                    if (read > 0) {
                        val s = _state.value.audioSettings
                        var maxAmplitude = 0f
                        for (i in 0 until read) {
                            val absValue = abs(buffer[i].toInt()).toFloat()
                            if (absValue > maxAmplitude) {
                                maxAmplitude = absValue
                            }
                        }
                        
                        val rawLevel = (maxAmplitude / 32767f).coerceIn(0f, 1f)
                        val level = (rawLevel * AudioRecordCapture.dbToLinear(s.gainDb)).coerceIn(0f, 1f)
                        
                        val now = System.currentTimeMillis()
                        if (level > s.gateThreshold || !s.gateEnabled) {
                            lastSoundTime = now
                        }

                        val shouldBeEnabled = (now - lastSoundTime) < s.gateHangTimeMs || !s.gateEnabled
                        
                        val gateChanged = _state.value.isGated == shouldBeEnabled
                        if (_state.value.audioLevel != level || gateChanged) {
                            _state.value = _state.value.copy(
                                audioLevel = level,
                                isGated = !shouldBeEnabled
                            )
                            if (gateChanged) {
                                webRTCManager?.setAudioEnabled(shouldBeEnabled)
                            }
                        }
                    } else if (read < 0) {
                        Log.e(TAG, "AudioRecord read error: $read")
                        break 
                    }
                    delay(200)
                }
            }
catch (e: Exception) {
                Log.e(TAG, "Audio monitor error", e)
            } finally {
                try {
                    audioRecord.stop()
                    audioRecord.release()
                } catch (e: Exception) {}
                _state.value = _state.value.copy(audioLevel = 0f)
            }
        }
    }

    private fun startManualCapture() {
        audioRecordCapture?.stop()
        val s = _state.value.audioSettings
        val capture = AudioRecordCapture(
            sampleRate = 16000,
            channelConfig = AudioFormat.CHANNEL_IN_MONO,
            audioFormat = AudioFormat.ENCODING_PCM_16BIT,
            audioSource = MediaRecorder.AudioSource.MIC
        ).apply {
            gain = AudioRecordCapture.dbToLinear(s.gainDb)
            var lastSoundTime = 0L
            onLevel = { level ->
                val settings = _state.value.audioSettings
                val gainedLevel = (level * AudioRecordCapture.dbToLinear(settings.gainDb)).coerceIn(0f, 1f)
                val now = System.currentTimeMillis()
                if (gainedLevel > settings.gateThreshold || !settings.gateEnabled) {
                    lastSoundTime = now
                }
                val shouldBeOpen = (now - lastSoundTime) < settings.gateHangTimeMs || !settings.gateEnabled
                val gateChanged = _state.value.isGated == shouldBeOpen
                if (_state.value.audioLevel != gainedLevel || gateChanged) {
                    _state.value = _state.value.copy(
                        audioLevel = gainedLevel,
                        isGated = !shouldBeOpen
                    )
                }
            }
            onAudioData = { data ->
                val settings = _state.value.audioSettings
                val now = System.currentTimeMillis()
                if ((now - lastSoundTime) < settings.gateHangTimeMs || !settings.gateEnabled) {
                    webRTCManager?.broadcastAudio(data)
                }
            }
        }
        capture.start()
        audioRecordCapture = capture
        Log.d(TAG, "Manual AudioRecord capture started")
    }

    private fun restartAudioMonitor() {
        if (_state.value.audioSettings.audioMode == AudioMode.MANUAL) {
            audioRecordCapture?.stop()
            if (active) startManualCapture()
        } else {
            monitorJob?.cancel()
            if (active) startAudioMonitoring()
        }
    }

    private fun updateAudioProcessing(settings: AudioSettings) {
        webRTCManager?.updateAudioProcessing(
            echoCancellation = settings.echoCancellation,
            noiseSuppression = settings.noiseSuppression,
            autoGainControl = settings.autoGainControl
        )
    }

    private fun releaseLocks() {
        if (wakeLock?.isHeld == true) wakeLock?.release()
        wakeLock = null
        if (wifiLock?.isHeld == true) wifiLock?.release()
        wifiLock = null
    }

    private fun teardown() {
        active = false
        audioRecordCapture?.stop()
        audioRecordCapture = null
        monitorJob?.cancel()
        monitorJob = null
        audioServer?.stopServer()
        audioServer = null
        signalingServer?.reset()
        signalingServer = null
        webRTCManager?.dispose()
        webRTCManager = null
        releaseLocks()
        _state.value = _state.value.copy(
            isRunning = false,
            url = "",
            errorMessage = null,
            audioLevel = 0f,
            connectedClients = 0
        )
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        super.onDestroy()
        teardown()
        serviceInstance = null
        ioExecutor.shutdown()
    }

    private fun buildNotification(url: String?): Notification {
        val contentPI = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopPI = PendingIntent.getService(
            this, 1,
            Intent(this, LocalMicService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("LocalMic is streaming")
            .setContentText(url ?: "Audio server running")
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentPI)
            .addAction(0, "Stop", stopPI)
            .build()
    }

    companion object {
        private const val TAG = "LocalMicService"
        const val ACTION_START = "com.example.localmic.action.START"
        const val ACTION_STOP = "com.example.localmic.action.STOP"
        private const val CHANNEL_ID = "localmic_fgs"
        private const val NOTIFICATION_ID = 1001

        @Volatile
        private var serviceInstance: LocalMicService? = null

        private val _state = MutableStateFlow(ServiceState())

        val state: StateFlow<ServiceState> = _state.asStateFlow()

        fun updateAudioSettings(settings: AudioSettings) {
            val prev = _state.value.audioSettings
            _state.value = _state.value.copy(audioSettings = settings)
            val instance = serviceInstance
            if (_state.value.isRunning && instance != null) {
                if (prev.audioMode != settings.audioMode) {
                    instance.webRTCManager?.useManualMode = settings.audioMode == AudioMode.MANUAL
                    instance.restartAudioMonitor()
                } else if (prev.selectedMicDeviceId != settings.selectedMicDeviceId) {
                    instance.restartAudioMonitor()
                }
                if (prev.gainDb != settings.gainDb) {
                    if (settings.audioMode == AudioMode.STANDARD) {
                        instance.webRTCManager?.setGain(settings.gainDb)
                    } else {
                        instance.audioRecordCapture?.gain = AudioRecordCapture.dbToLinear(settings.gainDb)
                    }
                }
                if (prev.echoCancellation != settings.echoCancellation ||
                    prev.noiseSuppression != settings.noiseSuppression ||
                    prev.autoGainControl != settings.autoGainControl
                ) {
                    instance.updateAudioProcessing(settings)
                }
            }
        }

        fun updateWifiName(context: Context) {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val info = wifiManager.connectionInfo
            val wifiName = if (info != null && info.networkId != -1) {
                val ssid = info.ssid
                if (ssid != "<unknown ssid>" && ssid != null) {
                    ssid.removePrefix("\"").removeSuffix("\"")
                } else null
            } else null
            _state.value = _state.value.copy(wifiName = wifiName)
        }
    }
}
