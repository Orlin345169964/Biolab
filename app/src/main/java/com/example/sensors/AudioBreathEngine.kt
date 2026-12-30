package com.example.sensors

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

data class AudioBreathSnapshot(
    val dbFs: Float? = null,
    val peakDbFs: Float? = null,
    val breathRpm: Int? = null,
    val isCapturing: Boolean = false,
    val frameCount: Long = 0L,
    val errorMessage: String? = null
)

class AudioBreathEngine {
    private val _snapshot = MutableStateFlow(AudioBreathSnapshot())
    val snapshot: StateFlow<AudioBreathSnapshot> = _snapshot.asStateFlow()

    private var recordJob: Job? = null
    private var audioRecord: AudioRecord? = null

    private var noiseFloorDb = -58f
    private var smoothedDb = -65f
    private var peakHoldDb = -72f
    private var inBreathBurst = false
    private var lastBreathStartMs = 0L
    private val breathIntervalsMs = ArrayDeque<Long>()

    @SuppressLint("MissingPermission")
    fun start(scope: CoroutineScope) {
        if (recordJob?.isActive == true) return
        recordJob = scope.launch(Dispatchers.IO) {
            val sampleRate = 16_000
            val channelConfig = AudioFormat.CHANNEL_IN_MONO
            val audioFormat = AudioFormat.ENCODING_PCM_16BIT
            val minBuffer = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
                .coerceAtLeast(sampleRate / 10)
            val bufferSize = max(minBuffer, 3200)

            val recorder = try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    channelConfig,
                    audioFormat,
                    bufferSize
                )
            } catch (e: Exception) {
                Log.e(TAG, "AudioRecord creation failed", e)
                _snapshot.value = AudioBreathSnapshot(errorMessage = "Microphone unavailable: ${e.localizedMessage}")
                return@launch
            }

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                _snapshot.value = AudioBreathSnapshot(errorMessage = "Microphone failed to initialize.")
                return@launch
            }

            audioRecord = recorder
            val samples = ShortArray(800) // ~50ms frame at 16kHz
            var peakResetCounter = 0

            try {
                recorder.startRecording()
                _snapshot.value = _snapshot.value.copy(isCapturing = true, errorMessage = null)

                while (isActive) {
                    val read = recorder.read(samples, 0, samples.size)
                    if (read <= 0) continue

                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = samples[i].toDouble()
                        sumSq += s * s
                    }
                    val rms = sqrt(sumSq / read).coerceAtLeast(1.0)
                    val db = (20.0 * log10(rms / 32768.0)).toFloat().coerceIn(-75f, 0f)

                    // Adapt noise floor slowly downward and very slowly upward
                    noiseFloorDb = if (db < noiseFloorDb) {
                        noiseFloorDb * 0.92f + db * 0.08f
                    } else {
                        noiseFloorDb * 0.996f + db * 0.004f
                    }
                    smoothedDb = smoothedDb * 0.72f + db * 0.28f

                    if (db > peakHoldDb) {
                        peakHoldDb = db
                        peakResetCounter = 0
                    } else {
                        peakResetCounter++
                        if (peakResetCounter > 25) {
                            peakHoldDb = max(db, peakHoldDb - 1.5f)
                        }
                    }

                    val rpm = detectBreathRpm(smoothedDb, System.currentTimeMillis())

                    _snapshot.value = AudioBreathSnapshot(
                        dbFs = smoothedDb,
                        peakDbFs = peakHoldDb,
                        breathRpm = rpm ?: _snapshot.value.breathRpm,
                        isCapturing = true,
                        frameCount = _snapshot.value.frameCount + 1L,
                        errorMessage = null
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "AudioRecord loop error", e)
                _snapshot.value = _snapshot.value.copy(
                    isCapturing = false,
                    errorMessage = "Audio capture stopped: ${e.localizedMessage}"
                )
            } finally {
                try {
                    recorder.stop()
                } catch (_: Exception) {
                }
                recorder.release()
                audioRecord = null
                _snapshot.value = _snapshot.value.copy(isCapturing = false)
            }
        }
    }

    private fun detectBreathRpm(db: Float, nowMs: Long): Int? {
        val aboveFloor = db - noiseFloorDb
        val enterThreshold = 7.5f
        val exitThreshold = 3.5f

        var rpm: Int? = null
        if (!inBreathBurst && aboveFloor > enterThreshold) {
            inBreathBurst = true
            val interval = nowMs - lastBreathStartMs
            if (interval in 1_800L..12_000L) {
                breathIntervalsMs.addLast(interval)
                while (breathIntervalsMs.size > 6) breathIntervalsMs.removeFirst()
                if (breathIntervalsMs.size >= 2) {
                    rpm = (60_000.0 / breathIntervalsMs.average()).toInt().coerceIn(5, 36)
                }
            }
            lastBreathStartMs = nowMs
        } else if (inBreathBurst && aboveFloor < exitThreshold) {
            inBreathBurst = false
        } else if (lastBreathStartMs > 0L && nowMs - lastBreathStartMs > 16_000L) {
            breathIntervalsMs.clear()
        }
        return rpm
    }

    fun stop() {
        recordJob?.cancel()
        recordJob = null
    }

    companion object {
        private const val TAG = "AudioBreathEngine"
    }
}
