package com.example.sensors

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.util.Log
import com.example.data.TriggerAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

class ResponseActuator(
    private val context: Context,
    private val scope: CoroutineScope
) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private var toneGenerator: ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70)
    } catch (_: Exception) {
        null
    }

    init {
        try {
            tts = TextToSpeech(context.applicationContext, this)
        } catch (e: Exception) {
            Log.w(TAG, "TTS unavailable", e)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.getDefault()
            ttsReady = true
        }
    }

    fun execute(
        actions: Set<TriggerAction>,
        speakPhrase: String,
        onUiFlash: () -> Unit,
        onCameraTorchPulse: ((Boolean) -> Unit)? = null
    ) {
        if (TriggerAction.HAPTIC in actions) {
            triggerHaptic()
        }
        if (TriggerAction.TONE in actions) {
            triggerTone()
        }
        if (TriggerAction.SPEAK in actions && speakPhrase.isNotBlank()) {
            speak(speakPhrase)
        }
        if (TriggerAction.FLASH_UI in actions) {
            onUiFlash()
        }
        if (TriggerAction.TORCH_BLINK in actions) {
            pulseTorch(onCameraTorchPulse)
        }
    }

    fun speak(text: String) {
        if (!ttsReady || text.isBlank()) return
        try {
            tts?.speak(text.take(220), TextToSpeech.QUEUE_FLUSH, null, "biosense_${System.currentTimeMillis()}")
        } catch (e: Exception) {
            Log.w(TAG, "TTS speak failed", e)
        }
    }

    private fun triggerHaptic() {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val timings = longArrayOf(0, 90, 60, 140)
                val amplitudes = intArrayOf(0, 180, 0, 255)
                vib.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(longArrayOf(0, 90, 60, 140), -1)
            }
        } catch (_: Exception) {
        }
    }

    private fun triggerTone() {
        try {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, 260)
        } catch (_: Exception) {
        }
    }

    private fun pulseTorch(onCameraTorchPulse: ((Boolean) -> Unit)?) {
        scope.launch(Dispatchers.Main) {
            if (onCameraTorchPulse != null) {
                onCameraTorchPulse(true)
                delay(260L)
                onCameraTorchPulse(false)
            } else {
                try {
                    val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return@launch
                    val torchId = cm.cameraIdList.firstOrNull { id ->
                        cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                    } ?: return@launch
                    cm.setTorchMode(torchId, true)
                    delay(260L)
                    cm.setTorchMode(torchId, false)
                } catch (e: Exception) {
                    Log.w(TAG, "Torch pulse unavailable: ${e.localizedMessage}")
                }
            }
        }
    }

    fun release() {
        try {
            toneGenerator?.release()
        } catch (_: Exception) {
        }
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "ResponseActuator"
    }
}
