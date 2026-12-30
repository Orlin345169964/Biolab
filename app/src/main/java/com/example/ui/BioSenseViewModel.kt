package com.example.ui

import android.app.Application
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.BioSenseAiRepository
import com.example.data.AiSampleState
import com.example.data.AppTab
import com.example.data.BioSenseDatabase
import com.example.data.BreathSource
import com.example.data.CameraMode
import com.example.data.CompactTraceEntity
import com.example.data.DeviceCapability
import com.example.data.GraphChannel
import com.example.data.LiveTelemetry
import com.example.data.RelaxationGoal
import com.example.data.TriggerAction
import com.example.data.TriggerEventEntity
import com.example.data.TriggerMetric
import com.example.data.TriggerOperator
import com.example.data.TriggerRuleEntity
import com.example.data.VisionAnalysisResult
import com.example.sensors.AmbientBreathAudioEngine
import com.example.sensors.AudioBreathEngine
import com.example.sensors.BioCameraAnalyzer
import com.example.sensors.HardwareSensorEngine
import com.example.sensors.LiveVisionMetrics
import com.example.sensors.PpgSnapshot
import com.example.sensors.ResponseActuator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class BioSenseUiState(
    val activeTab: AppTab = AppTab.MONITOR,
    val isMonitoring: Boolean = true,
    val selectedChannel: GraphChannel = GraphChannel.AUDIO,
    val breathSource: BreathSource = BreathSource.MIC,
    val cameraMode: CameraMode = CameraMode.VISION_AI,
    val useFrontCamera: Boolean = false,
    val torchEnabled: Boolean = false,
    val autoVisionIntervalSec: Int = 0,
    val autoVisionCountdownSec: Int = 0,
    val speakVisionSummaries: Boolean = false,
    val relaxationGoal: RelaxationGoal = RelaxationGoal.SLEEP_CALM,
    val isPacerActive: Boolean = false,
    val isAmbientAudioEnabled: Boolean = false,
    val pacerPhaseLabel: String = "Ready",
    val pacerProgress: Float = 0f,
    val isSavingTrace: Boolean = false,
    val hasCameraPermission: Boolean = false,
    val hasMicPermission: Boolean = false,
    val telemetry: LiveTelemetry = LiveTelemetry(),
    val capabilities: List<DeviceCapability> = emptyList(),
    val aiSampleState: AiSampleState = AiSampleState.Idle,
    val isVisionAnalyzing: Boolean = false,
    val visionError: String? = null,
    val latestVisionResult: VisionAnalysisResult? = null,
    val pickedPhotoBitmap: Bitmap? = null,
    val pickedPhotoMetrics: LiveVisionMetrics? = null,
    val uiFlashNonce: Long = 0L,
    val lastTriggeredBanner: String? = null,
    val audioStatusError: String? = null,
    val customAiPrompt: String = ""
)

class BioSenseViewModel(application: Application) : AndroidViewModel(application) {

    private val dao = BioSenseDatabase.getInstance(application).dao()
    private val hardwareEngine = HardwareSensorEngine(application)
    private val audioEngine = AudioBreathEngine()
    private val ambientAudioEngine = AmbientBreathAudioEngine()
    private val aiRepo = BioSenseAiRepository()
    private val actuator = ResponseActuator(application, viewModelScope)

    private val _uiState = MutableStateFlow(BioSenseUiState())
    val uiState: StateFlow<BioSenseUiState> = _uiState.asStateFlow()

    val rules: StateFlow<List<TriggerRuleEntity>> = dao.observeRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentEvents: StateFlow<List<TriggerEventEntity>> = dao.observeRecentEvents()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val compactTraces: StateFlow<List<CompactTraceEntity>> = dao.observeCompactTraces()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val latestPpg = MutableStateFlow(PpgSnapshot())
    val cameraAnalyzer = BioCameraAnalyzer(
        modeProvider = { _uiState.value.cameraMode },
        onPpgSample = { sample -> latestPpg.value = sample }
    )

    val latestCameraFrame: StateFlow<Bitmap?> = cameraAnalyzer.latestFrame

    // High-res transient oscilloscope ring buffers (~8s at 10Hz, kept in RAM only)
    private val maxSamples = 80
    private val ppgBuffer = ArrayDeque<Float>()
    private val audioBuffer = ArrayDeque<Float>()
    private val motionBuffer = ArrayDeque<Float>()
    private val proximityBuffer = ArrayDeque<Float>()
    private val remEyeBuffer = ArrayDeque<Float>()

    // Simplified compact breath trace (1 Hz, 60 points = 60 seconds, NO raw audio saved!)
    private val compactTraceBuffer = ArrayDeque<Float>()
    private var lastActiveBreathPeakMs: Long? = null
    private var pauseFlaggedForCurrentHold = false
    private var totalApneaPauses = 0
    private var currentPauseSeconds: Float? = null

    private val lastRuleFireTimeMs = mutableMapOf<Long, Long>()
    private var samplerJob: Job? = null
    private var autoVisionJob: Job? = null
    private var pacerJob: Job? = null
    private var activeTorchCallback: ((Boolean) -> Unit)? = null
    private var prevProximityNear = false

    init {
        refreshPermissionsAndCapabilities()
        startEngines()
        startSamplerLoop()
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == AppTab.AI_LAB) {
            refreshPermissionsAndCapabilities()
        }
    }

    fun selectChannel(channel: GraphChannel) {
        _uiState.update { it.copy(selectedChannel = channel) }
    }

    fun selectBreathSource(source: BreathSource) {
        lastActiveBreathPeakMs = null
        currentPauseSeconds = null
        pauseFlaggedForCurrentHold = false
        _uiState.update { it.copy(breathSource = source) }
    }

    fun selectRelaxationGoal(goal: RelaxationGoal) {
        _uiState.update { it.copy(relaxationGoal = goal) }
    }

    fun setCameraMode(mode: CameraMode) {
        _uiState.update {
            val useFront = when (mode) {
                CameraMode.FACE_RPPG, CameraMode.REM_EYE_TRACK -> true
                CameraMode.PPG_HR -> false
                CameraMode.VISION_AI -> it.useFrontCamera
            }
            it.copy(
                cameraMode = mode,
                useFrontCamera = useFront,
                torchEnabled = mode == CameraMode.PPG_HR,
                selectedChannel = when (mode) {
                    CameraMode.PPG_HR, CameraMode.FACE_RPPG -> GraphChannel.PPG
                    CameraMode.REM_EYE_TRACK -> GraphChannel.REM_EYE
                    CameraMode.VISION_AI -> it.selectedChannel
                },
                autoVisionIntervalSec = if (mode == CameraMode.VISION_AI) it.autoVisionIntervalSec else 0
            )
        }
        restartAutoVisionLoop()
    }

    fun toggleFrontCamera() {
        _uiState.update {
            val nextFront = !it.useFrontCamera
            it.copy(
                useFrontCamera = nextFront,
                torchEnabled = if (nextFront) false else it.torchEnabled
            )
        }
    }

    fun toggleTorch() {
        _uiState.update { it.copy(torchEnabled = !it.torchEnabled) }
    }

    fun registerTorchCallback(callback: ((Boolean) -> Unit)?) {
        activeTorchCallback = callback
    }

    fun toggleSpeakVisionSummaries() {
        _uiState.update { it.copy(speakVisionSummaries = !it.speakVisionSummaries) }
    }

    fun setAutoVisionInterval(seconds: Int) {
        _uiState.update {
            it.copy(
                autoVisionIntervalSec = seconds,
                autoVisionCountdownSec = seconds
            )
        }
        restartAutoVisionLoop()
    }

    fun updateCustomAiPrompt(value: String) {
        _uiState.update { it.copy(customAiPrompt = value) }
    }

    fun dismissTriggeredBanner() {
        _uiState.update { it.copy(lastTriggeredBanner = null) }
    }

    fun toggleMonitoring() {
        val next = !_uiState.value.isMonitoring
        _uiState.update { it.copy(isMonitoring = next) }
        if (next) {
            startEngines()
        } else {
            hardwareEngine.stop()
            audioEngine.stop()
            lastActiveBreathPeakMs = null
            currentPauseSeconds = null
            pauseFlaggedForCurrentHold = false
        }
        refreshPermissionsAndCapabilities()
    }

    fun toggleAmbientAudio() {
        val next = !_uiState.value.isAmbientAudioEnabled
        _uiState.update { it.copy(isAmbientAudioEnabled = next) }
        if (next) {
            ambientAudioEngine.updateParameters(
                _uiState.value.pacerProgress,
                _uiState.value.telemetry.heartRateBpm,
                _uiState.value.telemetry.stillnessScore
            )
            ambientAudioEngine.start(viewModelScope)
        } else {
            ambientAudioEngine.stop()
        }
    }

    fun togglePacer() {
        if (_uiState.value.isPacerActive) {
            pacerJob?.cancel()
            pacerJob = null
            _uiState.update {
                it.copy(isPacerActive = false, pacerPhaseLabel = "Paused", pacerProgress = 0f)
            }
            return
        }

        _uiState.update { it.copy(isPacerActive = true) }
        pacerJob?.cancel()
        pacerJob = viewModelScope.launch {
            while (isActive) {
                val goal = _uiState.value.relaxationGoal
                val liveHr = _uiState.value.telemetry.heartRateBpm
                // Adaptive branching: slightly lengthen exhale if HR is elevated (>88 BPM)
                val extraExhale = if (liveHr != null && liveHr > 88) 1 else 0
                val inhaleMs = goal.inhaleSec * 1000L
                val holdMs = goal.holdSec * 1000L
                val exhaleMs = (goal.exhaleSec + extraExhale) * 1000L

                runPacerPhase("Inhale", inhaleMs, expand = true)
                if (holdMs > 0L) {
                    runPacerPhase("Hold", holdMs, expand = null)
                }
                runPacerPhase(
                    if (extraExhale > 0) "Long Exhale" else "Exhale",
                    exhaleMs,
                    expand = false
                )
            }
        }
    }

    private suspend fun runPacerPhase(label: String, durationMs: Long, expand: Boolean?) {
        val steps = (durationMs / 60L).coerceAtLeast(1)
        for (i in 0..steps) {
            val frac = i.toFloat() / steps.toFloat()
            val progress = when (expand) {
                true -> frac
                false -> 1f - frac
                null -> 1f
            }
            _uiState.update { it.copy(pacerPhaseLabel = label, pacerProgress = progress) }
            if (_uiState.value.isAmbientAudioEnabled) {
                ambientAudioEngine.updateParameters(
                    pacerProgress = progress,
                    heartRateBpm = _uiState.value.telemetry.heartRateBpm,
                    stillnessScore = _uiState.value.telemetry.stillnessScore
                )
            }
            delay(60L)
        }
    }

    fun generateAdaptiveRelaxationScript() {
        val goal = _uiState.value.relaxationGoal
        val t = _uiState.value.telemetry
        val constraints = buildSampleSummary(t)
        val prompt = """
            Generate a short, calming adaptive relaxation script (4-6 spoken-friendly lines) for goal: "${goal.label}".
            Target breathing rhythm: ${goal.inhaleSec}s inhale, ${goal.holdSec}s hold, ${goal.exhaleSec}s exhale (~${goal.targetRpm} RPM).
            Adapt wording directly to these live constraints:
            - If HR is high or missing, stay gentle and grounding.
            - If breath pauses/apnea watch count > 0, encourage relaxed nasal breathing and gentle posture check (not medical advice).
            - If stillness is high (>0.8) and sound is quiet, keep imagery spacious and slow for deep stillness/sleep.
        """.trimIndent()

        viewModelScope.launch {
            _uiState.update { it.copy(aiSampleState = AiSampleState.Loading) }
            try {
                val (text, modelName, latencyMs) = aiRepo.streamSampleAnalysis(
                    sampleSummary = constraints,
                    userQuestion = prompt,
                    frameBitmap = null
                ) { partial, model ->
                    _uiState.update { it.copy(aiSampleState = AiSampleState.Streaming(partial, model)) }
                }
                if (text.isNotBlank()) {
                    _uiState.update {
                        it.copy(
                            aiSampleState = AiSampleState.Success(
                                text = text,
                                modelLabel = "$modelName • ${goal.label}",
                                latencyMs = latencyMs,
                                timestampMs = System.currentTimeMillis()
                            )
                        )
                    }
                    if (_uiState.value.speakVisionSummaries) {
                        actuator.speak(text)
                    }
                } else {
                    _uiState.update { it.copy(aiSampleState = AiSampleState.Error("Empty script returned.")) }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Adaptive script timed out", e)
                _uiState.update { it.copy(aiSampleState = AiSampleState.Error("Script generation timed out.")) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Adaptive script failed", e)
                _uiState.update { it.copy(aiSampleState = AiSampleState.Error(e.localizedMessage ?: "Failed to generate script.")) }
            }
        }
    }

    fun speakLatestAiResponse() {
        val state = _uiState.value.aiSampleState
        if (state is AiSampleState.Success) {
            actuator.speak(state.text)
        }
    }

    fun saveCompactTraceSnapshot() {
        if (compactTraceBuffer.isEmpty()) return
        val t = _uiState.value.telemetry
        val pointsCsv = compactTraceBuffer.joinToString(",") { (it.coerceIn(0f, 1f) * 100f).roundToInt().toString() }
        val duration = compactTraceBuffer.size
        val goalLabel = _uiState.value.relaxationGoal.label

        viewModelScope.launch {
            _uiState.update { it.copy(isSavingTrace = true) }
            dao.insertCompactTrace(
                CompactTraceEntity(
                    label = "$goalLabel Trace",
                    durationSec = duration,
                    avgHrBpm = t.heartRateBpm,
                    avgBreathRpm = activeBreathRpm(t),
                    pauseCount = totalApneaPauses,
                    stillnessPercent = t.stillnessScore?.let { (it * 100f).roundToInt() } ?: -1,
                    tracePointsCsv = pointsCsv
                )
            )
            _uiState.update {
                it.copy(
                    isSavingTrace = false,
                    lastTriggeredBanner = "Saved compact ${duration}s trace (${pointsCsv.length} bytes, no raw audio)"
                )
            }
        }
    }

    fun deleteCompactTrace(trace: CompactTraceEntity) {
        viewModelScope.launch { dao.deleteCompactTrace(trace) }
    }

    fun refreshPermissionsAndCapabilities() {
        val ctx = getApplication<Application>()
        val hasCam = ContextCompat.checkSelfPermission(
            ctx,
            android.Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        val hasMic = ContextCompat.checkSelfPermission(
            ctx,
            android.Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val caps = hardwareEngine.scanCapabilities(
            hasCameraPermission = hasCam,
            hasMicPermission = hasMic,
            isMonitoring = _uiState.value.isMonitoring
        )

        _uiState.update {
            it.copy(
                hasCameraPermission = hasCam,
                hasMicPermission = hasMic,
                capabilities = caps
            )
        }

        if (_uiState.value.isMonitoring && hasMic) {
            audioEngine.start(viewModelScope)
        }
    }

    private fun startEngines() {
        hardwareEngine.start()
        if (_uiState.value.hasMicPermission) {
            audioEngine.start(viewModelScope)
        }
    }

    private fun startSamplerLoop() {
        samplerJob?.cancel()
        samplerJob = viewModelScope.launch {
            var tickCount = 0
            while (isActive) {
                delay(100L) // 10 Hz live oscilloscope clock
                if (!_uiState.value.isMonitoring) continue

                val hw = hardwareEngine.snapshot.value
                val audio = audioEngine.snapshot.value
                val ppg = latestPpg.value
                val now = System.currentTimeMillis()

                val vmMetrics = cameraAnalyzer.visionMetrics.value
                val audioDb = audio.dbFs
                val audioNorm = audioDb?.let { ((it + 72f) / 72f).coerceIn(0f, 1f) }

                if (ppg.fingerDetected) {
                    pushSample(ppgBuffer, ppg.acWaveSample, maxSamples)
                }
                if (audio.isCapturing && audioNorm != null) {
                    pushSample(audioBuffer, audioNorm, maxSamples)
                }
                hw.motionDeltaMs2?.let { delta ->
                    pushSample(motionBuffer, (delta / 10f).coerceIn(0f, 1.5f), maxSamples)
                }
                hw.proximityCm?.let { proxCm ->
                    val proxNorm = if (hw.proximityIsNear) 1f else {
                        val maxR = hw.proximityMaxRangeCm.coerceAtLeast(1f)
                        (1f - (proxCm / maxR)).coerceIn(0f, 1f)
                    }
                    pushSample(proximityBuffer, proxNorm, maxSamples)
                }
                if (_uiState.value.cameraMode == CameraMode.REM_EYE_TRACK && vmMetrics.frameCount > 0L) {
                    pushSample(remEyeBuffer, vmMetrics.remBurstEnergy, maxSamples)
                }

                // Every 1 second (10 ticks), append one simplified envelope sample ONLY if a real breath source is active
                tickCount++
                if (tickCount % 10 == 0) {
                    val useMic = _uiState.value.breathSource == BreathSource.MIC
                    val hasRealBreathSource = if (useMic) {
                        _uiState.value.hasMicPermission && audio.isCapturing && audioNorm != null
                    } else {
                        hw.accelEventCount > 0L
                    }

                    if (hasRealBreathSource) {
                        val combinedEnv = if (useMic && audioNorm != null) {
                            audioNorm
                        } else {
                            ((hw.chestWaveValue * 8f) + 0.5f).coerceIn(0f, 1f)
                        }
                        pushSample(compactTraceBuffer, combinedEnv, 60)

                        // Pause / Apnea-watch detector (runs ONLY with live mic or accelerometer data)
                        val breathActivity = if (useMic && audioNorm != null) {
                            audioNorm > 0.24f
                        } else {
                            abs(hw.chestWaveValue) > 0.04f
                        }

                        val lastPeak = lastActiveBreathPeakMs
                        if (lastPeak == null || breathActivity) {
                            lastActiveBreathPeakMs = now
                            currentPauseSeconds = 0f
                            pauseFlaggedForCurrentHold = false
                        } else {
                            val elapsedSec = ((now - lastPeak) / 1000f).coerceAtLeast(0f)
                            currentPauseSeconds = elapsedSec
                            if (elapsedSec >= 10f && !pauseFlaggedForCurrentHold) {
                                pauseFlaggedForCurrentHold = true
                                totalApneaPauses++
                                viewModelScope.launch {
                                    dao.insertEvent(
                                        TriggerEventEntity(
                                            ruleId = -2L,
                                            ruleName = "Breath Pause Watch (>=10s)",
                                            metricLabel = "Breath Envelope",
                                            measuredValueText = "${elapsedSec.roundToInt()}s quiet/still",
                                            actionsExecuted = "Logged (Apnea Watch)"
                                        )
                                    )
                                }
                            }
                        }
                    } else {
                        lastActiveBreathPeakMs = null
                        currentPauseSeconds = null
                        pauseFlaggedForCurrentHold = false
                    }
                }

                val updatedTelemetry = LiveTelemetry(
                    heartRateBpm = ppg.heartRateBpm,
                    hrvRmssdMs = ppg.hrvRmssdMs,
                    ppgSignalQuality = ppg.signalQuality,
                    ppgFingerDetected = ppg.fingerDetected,
                    ppgIsFaceMode = ppg.isFaceMode,
                    lastBeatTimestampMs = ppg.lastBeatTimestampMs,
                    micBreathRpm = audio.breathRpm,
                    motionBreathRpm = hw.motionBreathRpm,
                    breathPauseSeconds = currentPauseSeconds,
                    apneaPauseCount = totalApneaPauses,
                    stillnessScore = hw.stillnessScore,
                    soundDbFs = audio.dbFs,
                    soundPeakDbFs = audio.peakDbFs,
                    proximityCm = hw.proximityCm,
                    proximityIsNear = hw.proximityIsNear,
                    proximityMaxRangeCm = hw.proximityMaxRangeCm,
                    lightLux = hw.lightLux,
                    pressureHpa = hw.pressureHpa,
                    motionDeltaMs2 = hw.motionDeltaMs2,
                    gyroMagRadS = hw.gyroMagRadS,
                    ppgWaveform = ppgBuffer.toList(),
                    audioWaveform = audioBuffer.toList(),
                    motionWaveform = motionBuffer.toList(),
                    proximityWaveform = proximityBuffer.toList(),
                    compactBreathTrace = compactTraceBuffer.toList(),
                    remEyeWaveform = remEyeBuffer.toList(),
                    remBurstCount = vmMetrics.remBurstCount,
                    remLateralEnergy = vmMetrics.remBurstEnergy,
                    accelEventCount = hw.accelEventCount,
                    audioFrameCount = audio.frameCount,
                    cameraFrameCount = vmMetrics.frameCount,
                    sampleRateHz = 10f
                )

                _uiState.update {
                    it.copy(
                        telemetry = updatedTelemetry,
                        audioStatusError = audio.errorMessage
                    )
                }

                evaluateRules(updatedTelemetry)
                prevProximityNear = updatedTelemetry.proximityIsNear

                if (tickCount % 50 == 0) {
                    refreshPermissionsAndCapabilities()
                }
            }
        }
    }

    private fun pushSample(deque: ArrayDeque<Float>, value: Float, limit: Int) {
        deque.addLast(value)
        while (deque.size > limit) deque.removeFirst()
    }

    private fun evaluateRules(telemetry: LiveTelemetry) {
        val activeRules = rules.value
        if (activeRules.isEmpty()) return
        val now = System.currentTimeMillis()
        val breathSource = _uiState.value.breathSource

        for (rule in activeRules) {
            if (!rule.enabled) continue
            val lastFire = lastRuleFireTimeMs[rule.id] ?: 0L
            if (now - lastFire < rule.cooldownSeconds * 1000L) continue

            val (triggered, valueText) = checkRuleCondition(rule, telemetry, breathSource)
            if (triggered) {
                lastRuleFireTimeMs[rule.id] = now
                fireRule(rule, valueText, telemetry)
            }
        }
    }

    private fun checkRuleCondition(
        rule: TriggerRuleEntity,
        t: LiveTelemetry,
        breathSource: BreathSource
    ): Pair<Boolean, String> {
        val metricValue: Float? = when (rule.metric) {
            TriggerMetric.HEART_RATE -> t.heartRateBpm?.toFloat()
            TriggerMetric.BREATH_RATE -> {
                val rpm = if (breathSource == BreathSource.MIC) t.micBreathRpm ?: t.motionBreathRpm
                else t.motionBreathRpm ?: t.micBreathRpm
                rpm?.toFloat()
            }
            TriggerMetric.SOUND_DB -> if (_uiState.value.hasMicPermission) t.soundDbFs else null
            TriggerMetric.PROXIMITY_NEAR -> if (t.proximityCm != null) {
                if (t.proximityIsNear) 1f else 0f
            } else null
            TriggerMetric.MOTION_DELTA -> t.motionDeltaMs2
            TriggerMetric.LIGHT_LUX -> t.lightLux
        }

        if (metricValue == null) return false to "N/A"

        val matched = when (rule.operator) {
            TriggerOperator.GREATER_THAN -> metricValue > rule.threshold
            TriggerOperator.LESS_THAN -> metricValue < rule.threshold
            TriggerOperator.EQUALS_NEAR -> {
                if (rule.metric == TriggerMetric.PROXIMITY_NEAR) {
                    t.proximityIsNear && !prevProximityNear
                } else {
                    abs(metricValue - rule.threshold) < 0.5f
                }
            }
        }

        val formatted = when (rule.metric) {
            TriggerMetric.PROXIMITY_NEAR -> if (t.proximityIsNear) "NEAR" else "FAR"
            TriggerMetric.HEART_RATE, TriggerMetric.BREATH_RATE -> "${metricValue.toInt()} ${rule.metric.unit}"
            else -> String.format(Locale.US, "%.1f %s", metricValue, rule.metric.unit)
        }
        return matched to formatted
    }

    private fun fireRule(
        rule: TriggerRuleEntity,
        valueText: String,
        telemetry: LiveTelemetry,
        isManualTest: Boolean = false
    ) {
        val actions = rule.actions
        val phrase = rule.speakPhrase.ifBlank { "${rule.name} triggered at $valueText" }

        actuator.execute(
            actions = actions,
            speakPhrase = phrase,
            onUiFlash = {
                _uiState.update {
                    it.copy(
                        uiFlashNonce = System.currentTimeMillis(),
                        lastTriggeredBanner = if (isManualTest) {
                            "Test fired: ${rule.name}"
                        } else {
                            "${rule.name} • $valueText"
                        }
                    )
                }
            },
            onCameraTorchPulse = activeTorchCallback
        )

        val actionSummary = actions.joinToString(", ") { it.label }.ifBlank { "Log" }
        val bannerLabel = if (isManualTest) "Test fired: ${rule.name}" else "${rule.name} • $valueText"
        _uiState.update { it.copy(lastTriggeredBanner = bannerLabel) }

        viewModelScope.launch {
            val eventId = dao.insertEvent(
                TriggerEventEntity(
                    ruleId = rule.id,
                    ruleName = if (isManualTest) "${rule.name} (Test)" else rule.name,
                    metricLabel = rule.metric.label,
                    measuredValueText = valueText,
                    actionsExecuted = actionSummary
                )
            )
            if (TriggerAction.AI_ANALYZE in actions) {
                analyzeSampleForEvent(eventId, rule.name, valueText, telemetry)
            }
        }
    }

    fun testRule(rule: TriggerRuleEntity) {
        val t = _uiState.value.telemetry
        val demoVal = when (rule.metric) {
            TriggerMetric.HEART_RATE -> t.heartRateBpm?.let { "$it BPM" } ?: "Test"
            TriggerMetric.BREATH_RATE -> activeBreathRpm(t)?.let { "$it RPM" } ?: "Test"
            TriggerMetric.SOUND_DB -> t.soundDbFs?.let { String.format(Locale.US, "%.1f dBFS", it) } ?: "Test"
            TriggerMetric.PROXIMITY_NEAR -> if (t.proximityIsNear) "NEAR" else "Test NEAR"
            TriggerMetric.MOTION_DELTA -> t.motionDeltaMs2?.let { String.format(Locale.US, "%.1f m/s²", it) } ?: "Test"
            TriggerMetric.LIGHT_LUX -> t.lightLux?.let { String.format(Locale.US, "%.0f lx", it) } ?: "Test"
        }
        fireRule(rule, demoVal, t, isManualTest = true)
    }

    fun saveRule(rule: TriggerRuleEntity) {
        viewModelScope.launch {
            if (rule.id == 0L) dao.insertRule(rule) else dao.updateRule(rule)
        }
    }

    fun toggleRuleEnabled(rule: TriggerRuleEntity) {
        viewModelScope.launch { dao.updateRule(rule.copy(enabled = !rule.enabled)) }
    }

    fun deleteRule(rule: TriggerRuleEntity) {
        viewModelScope.launch { dao.deleteRule(rule) }
    }

    fun clearEvents() {
        viewModelScope.launch { dao.clearEvents() }
    }

    fun activeBreathRpm(t: LiveTelemetry = _uiState.value.telemetry): Int? {
        return when (_uiState.value.breathSource) {
            BreathSource.MIC -> t.micBreathRpm ?: t.motionBreathRpm
            BreathSource.CHEST_MOTION -> t.motionBreathRpm ?: t.micBreathRpm
        }
    }

    fun buildSampleSummary(t: LiveTelemetry = _uiState.value.telemetry): String {
        val audioStats = if (audioBuffer.isNotEmpty() && t.soundPeakDbFs != null) {
            val avgNorm = audioBuffer.average()
            val avgDb = (avgNorm * 72.0 - 72.0)
            String.format(Locale.US, "avg %.1f dBFS, peak %.1f dBFS", avgDb, t.soundPeakDbFs)
        } else "waiting for mic"

        val modeName = if (t.ppgIsFaceMode) "Face rPPG" else "Finger PPG"
        val motionWindowMax = motionBuffer.maxOrNull()?.let { String.format(Locale.US, "window max %.2f m/s²", it * 10f) }
        return buildString {
            appendLine("- Hardware events: Accel=${t.accelEventCount}, Mic=${t.audioFrameCount}, Cam=${t.cameraFrameCount}")
            appendLine("- Heart Rate ($modeName): ${t.heartRateBpm?.let { "$it BPM (quality ${(t.ppgSignalQuality * 100).toInt()}%)" } ?: "no lock"}")
            t.hrvRmssdMs?.let { appendLine("- HRV proxy (RMSSD): $it ms") }
            appendLine("- Breath Rate (Mic): ${t.micBreathRpm?.let { "$it RPM" } ?: "waiting / calibrating"}")
            appendLine("- Breath Rate (Chest zero-cross): ${t.motionBreathRpm?.let { "$it RPM" } ?: "waiting / calibrating"}")
            appendLine("- Quiet/Pause watch: ${t.breathPauseSeconds?.let { String.format(Locale.US, "%.0fs current", it) } ?: "inactive (no breath source)"}, ${t.apneaPauseCount} pause events (>=10s)")
            appendLine("- Stillness score: ${t.stillnessScore?.let { "${(it * 100).roundToInt()}%" } ?: "no accelerometer data"}")
            appendLine("- Sound: $audioStats${t.soundDbFs?.let { String.format(Locale.US, " (current %.1f dBFS)", it) } ?: ""}")
            appendLine("- Proximity: ${t.proximityCm?.let { String.format(Locale.US, "%.1f cm (%s)", it, if (t.proximityIsNear) "NEAR" else "FAR") } ?: "unavailable"}")
            appendLine("- Motion delta: ${t.motionDeltaMs2?.let { d -> String.format(Locale.US, "%.2f m/s²", d) + (motionWindowMax?.let { " ($it)" } ?: "") } ?: "no accelerometer data"}")
            t.gyroMagRadS?.let { appendLine("- Gyroscope: ${String.format(Locale.US, "%.2f rad/s", it)}") }
            t.lightLux?.let { appendLine("- Ambient light: ${String.format(Locale.US, "%.0f lux", it)}") }
            t.pressureHpa?.let { appendLine("- Barometer: ${String.format(Locale.US, "%.1f hPa", it)}") }
        }.trim()
    }

    fun analyzeCurrentSample(customQuestion: String = _uiState.value.customAiPrompt, includeCameraFrame: Boolean = true) {
        val summary = buildSampleSummary()
        val frame = if (includeCameraFrame) cameraAnalyzer.latestFrame.value else null

        viewModelScope.launch {
            _uiState.update { it.copy(aiSampleState = AiSampleState.Loading) }
            try {
                val (text, modelName, latencyMs) = aiRepo.streamSampleAnalysis(
                    sampleSummary = summary,
                    userQuestion = customQuestion,
                    frameBitmap = frame
                ) { partial, model ->
                    _uiState.update { it.copy(aiSampleState = AiSampleState.Streaming(partial, model)) }
                }
                if (text.isNotBlank()) {
                    _uiState.update {
                        it.copy(
                            aiSampleState = AiSampleState.Success(
                                text = text,
                                modelLabel = modelName,
                                latencyMs = latencyMs,
                                timestampMs = System.currentTimeMillis()
                            )
                        )
                    }
                } else {
                    _uiState.update { it.copy(aiSampleState = AiSampleState.Error("Gemini returned an empty response.")) }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI sample analysis timed out", e)
                _uiState.update { it.copy(aiSampleState = AiSampleState.Error("Analysis timed out. Please retry.")) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI sample analysis failed", e)
                _uiState.update { it.copy(aiSampleState = AiSampleState.Error(e.localizedMessage ?: "AI analysis failed.")) }
            }
        }
    }

    private fun analyzeSampleForEvent(eventId: Long, ruleName: String, valueText: String, telemetry: LiveTelemetry) {
        val summary = buildSampleSummary(telemetry)
        val frame = cameraAnalyzer.latestFrame.value
        viewModelScope.launch {
            try {
                val (text, _, _) = aiRepo.streamSampleAnalysis(
                    sampleSummary = summary,
                    userQuestion = "Trigger '$ruleName' just fired at $valueText. Give a single short reaction sentence.",
                    frameBitmap = frame,
                    onChunk = { _, _ -> }
                )
                if (text.isNotBlank()) {
                    dao.updateEventAiNote(eventId, text.trim())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Event AI note failed", e)
            }
        }
    }

    fun analyzeExternalBitmap(bitmap: Bitmap) {
        if (_uiState.value.isVisionAnalyzing) return
        val maxDim = 512
        val scale = (maxDim.toFloat() / maxOf(bitmap.width, bitmap.height)).coerceAtMost(1f)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap

        val localMetrics = cameraAnalyzer.analyzeStaticBitmapMetrics(scaled)
        _uiState.update {
            it.copy(
                pickedPhotoBitmap = scaled,
                pickedPhotoMetrics = localMetrics,
                isVisionAnalyzing = true,
                visionError = null
            )
        }
        val contextText = "Picked picture (${bitmap.width}x${bitmap.height}px, color=${localMetrics.dominantColorName}, shape=${localMetrics.shapeLabel}, area=${localMetrics.areaPercent.roundToInt()}%); describe objects, colors, shapes, and relative visual size/volume."
        viewModelScope.launch {
            try {
                val result = aiRepo.analyzeVisionFrame(scaled, contextText)
                _uiState.update {
                    it.copy(
                        isVisionAnalyzing = false,
                        latestVisionResult = result,
                        visionError = null
                    )
                }
                if (_uiState.value.speakVisionSummaries) {
                    actuator.speak(result.sceneSummary)
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Photo analysis timed out", e)
                _uiState.update { it.copy(isVisionAnalyzing = false, visionError = "Photo analysis timed out.") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Photo analysis failed", e)
                _uiState.update { it.copy(isVisionAnalyzing = false, visionError = e.localizedMessage ?: "Photo analysis failed.") }
            }
        }
    }

    fun analyzeCameraFrameNow() {
        val frame = cameraAnalyzer.latestFrame.value
        if (frame == null) {
            _uiState.update { it.copy(visionError = "Waiting for camera frame. Make sure the camera preview is active.") }
            return
        }
        if (_uiState.value.isVisionAnalyzing) return

        val contextText = buildSampleSummary().replace("\n", "; ")
        viewModelScope.launch {
            _uiState.update { it.copy(isVisionAnalyzing = true, visionError = null) }
            try {
                val result = aiRepo.analyzeVisionFrame(frame, contextText)
                _uiState.update {
                    it.copy(
                        isVisionAnalyzing = false,
                        latestVisionResult = result,
                        visionError = null
                    )
                }
                if (_uiState.value.speakVisionSummaries) {
                    actuator.speak(result.sceneSummary)
                }
                if (result.alertFlag) {
                    _uiState.update {
                        it.copy(
                            uiFlashNonce = System.currentTimeMillis(),
                            lastTriggeredBanner = "Vision Alert: ${result.recommendedResponse}"
                        )
                    }
                    dao.insertEvent(
                        TriggerEventEntity(
                            ruleId = -1L,
                            ruleName = "Vision AI Alert",
                            metricLabel = "Camera Vision",
                            measuredValueText = result.detectedObjects.joinToString(", ") { it.name }.ifBlank { "Scene alert" },
                            actionsExecuted = "AI Vision + Alert",
                            aiNote = result.sceneSummary
                        )
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Vision analysis timed out", e)
                _uiState.update {
                    it.copy(
                        isVisionAnalyzing = false,
                        visionError = "Vision analysis timed out. Please try again."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Vision analysis failed", e)
                _uiState.update {
                    it.copy(
                        isVisionAnalyzing = false,
                        visionError = e.localizedMessage ?: "Vision analysis failed."
                    )
                }
            }
        }
    }

    private fun restartAutoVisionLoop() {
        autoVisionJob?.cancel()
        val interval = _uiState.value.autoVisionIntervalSec
        if (interval <= 0 || _uiState.value.cameraMode != CameraMode.VISION_AI) {
            _uiState.update { it.copy(autoVisionCountdownSec = 0) }
            return
        }
        autoVisionJob = viewModelScope.launch {
            while (isActive) {
                for (rem in interval downTo 1) {
                    _uiState.update { it.copy(autoVisionCountdownSec = rem) }
                    delay(1_000L)
                }
                if (_uiState.value.activeTab == AppTab.VISION &&
                    _uiState.value.cameraMode == CameraMode.VISION_AI &&
                    _uiState.value.hasCameraPermission &&
                    !_uiState.value.isVisionAnalyzing
                ) {
                    analyzeCameraFrameNow()
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        samplerJob?.cancel()
        autoVisionJob?.cancel()
        pacerJob?.cancel()
        hardwareEngine.stop()
        audioEngine.stop()
        ambientAudioEngine.stop()
        actuator.release()
    }

    companion object {
        private const val TAG = "BioSenseVM"
    }
}
