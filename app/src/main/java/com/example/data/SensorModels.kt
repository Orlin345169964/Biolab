package com.example.data

import androidx.compose.runtime.Immutable

enum class AppTab(val label: String) {
    MONITOR("Monitor"),
    VISION("Vision"),
    TRIGGERS("Triggers"),
    AI_LAB("AI Coach")
}

enum class GraphChannel(val label: String, val unit: String) {
    PPG("PPG / HR", "ac"),
    AUDIO("Sound / Breath", "dBFS"),
    MOTION("Motion", "m/s²"),
    PROXIMITY("Proximity", "cm"),
    TRACE("Compact Trace", "env"),
    REM_EYE("REM Eye", "burst")
}

enum class BreathSource(val label: String) {
    MIC("Mic Envelope"),
    CHEST_MOTION("Chest Motion")
}

enum class CameraMode(val label: String) {
    VISION_AI("Vision AI"),
    PPG_HR("Finger PPG"),
    FACE_RPPG("Face rPPG"),
    REM_EYE_TRACK("REM Eye")
}

enum class RelaxationGoal(val label: String, val targetRpm: Int, val inhaleSec: Int, val holdSec: Int, val exhaleSec: Int) {
    SLEEP_CALM("Sleep Downshift", 6, 4, 2, 6),
    APNEA_WATCH("Apnea Watch", 10, 4, 0, 5),
    DEEP_STILLNESS("Deep Stillness", 5, 4, 4, 7),
    GROUNDING("Quick Calm", 8, 4, 1, 5)
}

enum class TriggerMetric(val label: String, val unit: String, val defaultThreshold: Float, val min: Float, val max: Float) {
    HEART_RATE("Heart Rate", "BPM", 100f, 45f, 180f),
    BREATH_RATE("Breath Rate", "RPM", 8f, 4f, 40f),
    SOUND_DB("Sound Level", "dBFS", -18f, -65f, -2f),
    PROXIMITY_NEAR("Proximity Near", "near", 1f, 0f, 1f),
    MOTION_DELTA("Motion Delta", "m/s²", 3.5f, 0.5f, 18f),
    LIGHT_LUX("Ambient Light", "lx", 10f, 0f, 1000f)
}

enum class TriggerOperator(val label: String, val symbol: String) {
    GREATER_THAN("Above", ">"),
    LESS_THAN("Below", "<"),
    EQUALS_NEAR("Triggered (Near)", "=")
}

enum class TriggerAction(val label: String) {
    HAPTIC("Haptic"),
    TONE("Tone"),
    SPEAK("Speak"),
    FLASH_UI("Flash"),
    TORCH_BLINK("Torch"),
    AI_ANALYZE("AI Sample")
}

enum class SensorAvailability {
    ACTIVE,
    AVAILABLE,
    PERMISSION_NEEDED,
    UNAVAILABLE
}

@Immutable
data class DeviceCapability(
    val id: String,
    val name: String,
    val category: String,
    val detail: String,
    val status: SensorAvailability
)

@Immutable
data class LiveTelemetry(
    val heartRateBpm: Int? = null,
    val hrvRmssdMs: Int? = null,
    val ppgSignalQuality: Float = 0f,
    val ppgFingerDetected: Boolean = false,
    val ppgIsFaceMode: Boolean = false,
    val lastBeatTimestampMs: Long = 0L,
    val micBreathRpm: Int? = null,
    val motionBreathRpm: Int? = null,
    val breathPauseSeconds: Float? = null,
    val apneaPauseCount: Int = 0,
    val stillnessScore: Float? = null,
    val soundDbFs: Float? = null,
    val soundPeakDbFs: Float? = null,
    val proximityCm: Float? = null,
    val proximityIsNear: Boolean = false,
    val proximityMaxRangeCm: Float = 5f,
    val lightLux: Float? = null,
    val pressureHpa: Float? = null,
    val motionDeltaMs2: Float? = null,
    val gyroMagRadS: Float? = null,
    val ppgWaveform: List<Float> = emptyList(),
    val audioWaveform: List<Float> = emptyList(),
    val motionWaveform: List<Float> = emptyList(),
    val proximityWaveform: List<Float> = emptyList(),
    val compactBreathTrace: List<Float> = emptyList(),
    val remEyeWaveform: List<Float> = emptyList(),
    val remBurstCount: Int = 0,
    val remLateralEnergy: Float = 0f,
    val accelEventCount: Long = 0L,
    val audioFrameCount: Long = 0L,
    val cameraFrameCount: Long = 0L,
    val sampleRateHz: Float = 0f
)

@Immutable
data class VisionAnalysisResult(
    val sceneSummary: String,
    val detectedObjects: List<DetectedObjectItem>,
    val alertFlag: Boolean,
    val recommendedResponse: String,
    val modelUsed: String,
    val latencyMs: Long,
    val timestampMs: Long
)

@Immutable
data class DetectedObjectItem(
    val name: String,
    val position: String,
    val note: String
)

sealed interface AiSampleState {
    data object Idle : AiSampleState
    data object Loading : AiSampleState
    data class Streaming(val text: String, val modelLabel: String) : AiSampleState
    data class Success(
        val text: String,
        val modelLabel: String,
        val latencyMs: Long,
        val timestampMs: Long
    ) : AiSampleState
    data class Error(val message: String) : AiSampleState
}
