package com.example.localmic

import android.media.AudioRecord
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AudioRecordCapture(
    private val sampleRate: Int,
    private val channelConfig: Int,
    private val audioFormat: Int,
    private val audioSource: Int
) {
    private var audioRecord: AudioRecord? = null
    @Volatile private var running = false
    private var captureJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var bufferSize = 0

    @Volatile var gain: Float = 1.0f

    var onAudioData: ((ByteArray) -> Unit)? = null
    var onLevel: ((Float) -> Unit)? = null

    fun start() {
        if (running) return
        val minBufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
        if (minBufferSize <= 0) {
            Log.e(TAG, "Invalid buffer size: $minBufferSize")
            return
        }

        bufferSize = minBufferSize.coerceAtMost(1600)
        val record = AudioRecord(audioSource, sampleRate, channelConfig, audioFormat, bufferSize)
        audioRecord = record
        record.startRecording()
        running = true
        Log.d(TAG, "AudioRecord started: ${sampleRate}Hz $channelConfig $audioFormat, buffer=$bufferSize")

        captureJob = scope.launch {
            val buffer = ByteArray(bufferSize)
            while (isActive && running) {
                val read = record.read(buffer, 0, buffer.size)
                if (read > 0) {
                    val gained = if (gain != 1f) applyGain(buffer, read, gain) else buffer.copyOf(read)
                    onAudioData?.invoke(gained)
                    val level = computeLevel(gained)
                    onLevel?.invoke(level)
                } else if (read < 0) {
                    Log.e(TAG, "AudioRecord read error: $read")
                    break
                }
            }
        }
    }

    fun stop() {
        running = false
        captureJob?.cancel()
        captureJob = null
        audioRecord?.let {
            try {
                if (it.recordingState == AudioRecord.RECORDSTATE_RECORDING) it.stop()
            } catch (_: Exception) {}
            it.release()
        }
        audioRecord = null
        Log.d(TAG, "AudioRecord stopped")
    }

    fun isRunning(): Boolean = running

    companion object {
        private const val TAG = "AudioRecordCapture"

        fun dbToLinear(db: Float): Float = 10f.pow(db / 20f)

        fun linearToDb(linear: Float): Float = 20f * log10(linear)

        fun computeLevel(data: ByteArray): Float {
            val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            val shorts = buf.asShortBuffer()
            var max = 0f
            for (i in 0 until shorts.capacity()) {
                val abs = kotlin.math.abs(shorts[i].toInt()).toFloat()
                if (abs > max) max = abs
            }
            return (max / 32767f).coerceIn(0f, 1f)
        }

        fun applyGain(data: ByteArray, len: Int, gain: Float): ByteArray {
            if (gain == 1f) return data.copyOf(len)

            val result = ByteArray(len)
            val srcBuf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            val dstBuf = ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN)
            val src = srcBuf.asShortBuffer()
            val dst = dstBuf.asShortBuffer()
            val count = len / 2
            for (i in 0 until count) {
                val v = (src[i].toInt() * gain).toInt().coerceIn(-32768, 32767)
                dst.put(i, v.toShort())
            }
            return result
        }
    }
}
