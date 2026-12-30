package com.example.sensors

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/**
 * Pure on-device adaptive relaxation audio synthesizer.
 * Generates a gentle, breath-synchronized warm harmonic drone whose pitch and amplitude
 * follow the live breathing pacer phase (Inhale rises, Exhale softens) and gently lowers
 * its base frequency when heart rate is calm or stillness is high.
 */
class AmbientBreathAudioEngine {
    private var synthJob: Job? = null

    @Volatile
    private var targetProgress: Float = 0.2f

    @Volatile
    private var targetBaseHz: Double = 174.0 // Warm calming fundamental

    fun updateParameters(pacerProgress: Float, heartRateBpm: Int?, stillnessScore: Float?) {
        targetProgress = pacerProgress.coerceIn(0f, 1f)
        // Adaptive frequency branching: slightly lower warm fundamental when HR is calm or elevated-calming mode
        targetBaseHz = when {
            heartRateBpm != null && heartRateBpm > 92 -> 164.0
            stillnessScore != null && stillnessScore > 0.85f -> 156.0
            else -> 174.0
        }
    }

    fun start(scope: CoroutineScope) {
        if (synthJob?.isActive == true) return
        synthJob = scope.launch(Dispatchers.Default) {
            val sampleRate = 22_050
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)

            val track = try {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            } catch (_: Exception) {
                return@launch
            }

            val chunkSize = 1024
            val pcm = ShortArray(chunkSize)
            var phase1 = 0.0
            var phase2 = 0.0
            var smoothProgress = targetProgress
            var smoothBaseHz = targetBaseHz

            try {
                track.play()
                while (isActive) {
                    val goalProg = targetProgress
                    val goalHz = targetBaseHz
                    for (i in 0 until chunkSize) {
                        smoothProgress += (goalProg - smoothProgress) * 0.0015f
                        smoothBaseHz += (goalHz - smoothBaseHz) * 0.0004

                        // Soft harmonic swell: base + subtle perfect fifth (+50% freq)
                        val freq1 = smoothBaseHz + (smoothProgress * 36.0)
                        val freq2 = freq1 * 1.5
                        phase1 += 2.0 * PI * freq1 / sampleRate
                        phase2 += 2.0 * PI * freq2 / sampleRate
                        if (phase1 > 2.0 * PI) phase1 -= 2.0 * PI
                        if (phase2 > 2.0 * PI) phase2 -= 2.0 * PI

                        val gain = 0.05 + (smoothProgress * 0.11)
                        val sample = (sin(phase1) * 0.72 + sin(phase2) * 0.28) * gain
                        pcm[i] = (sample * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
                    }
                    track.write(pcm, 0, chunkSize)
                }
            } catch (_: Exception) {
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
            }
        }
    }

    fun stop() {
        synthJob?.cancel()
        synthJob = null
    }
}
