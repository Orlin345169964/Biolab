package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.material3.IconButton
import com.example.data.AiSampleState
import com.example.data.AppTab
import com.example.data.BreathSource
import com.example.data.CameraMode
import com.example.data.GraphChannel
import com.example.data.TriggerMetric
import com.example.data.TriggerRuleEntity
import com.example.ui.BioSenseUiState
import com.example.ui.components.MetricHeroCard
import com.example.ui.components.OscilloscopeChart
import com.example.ui.components.PermissionPromptCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.LabOutline
import com.example.ui.theme.LabSurface
import com.example.ui.theme.LabSurfaceHigh
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalMint
import com.example.ui.theme.SignalViolet
import com.example.ui.theme.TextMuted
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun MonitorScreen(
    state: BioSenseUiState,
    rules: List<TriggerRuleEntity>,
    onToggleMonitoring: () -> Unit,
    onSelectChannel: (GraphChannel) -> Unit,
    onSelectBreathSource: (BreathSource) -> Unit,
    onRequestMicPermission: () -> Unit,
    onOpenVisionMode: (CameraMode) -> Unit,
    onSaveCompactTrace: () -> Unit,
    onQuickAnalyzeAi: () -> Unit,
    onOpenTab: (AppTab) -> Unit,
    isBackgroundRunning: Boolean,
    backgroundStatus: String?,
    lowResScreenshot: Bitmap?,
    onToggleBackgroundService: () -> Unit,
    onRequestLowResScreenshot: () -> Unit,
    onAnalyzeScreenshot: (Bitmap) -> Unit,
    onClearScreenshot: () -> Unit,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val t = state.telemetry
    val breathRpm = if (state.breathSource == BreathSource.MIC) {
        t.micBreathRpm ?: t.motionBreathRpm
    } else {
        t.motionBreathRpm ?: t.micBreathRpm
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "BioSense Lab",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    StatusPill(
                        label = if (state.isMonitoring) "LIVE • 10 Hz TELEMETRY" else "PAUSED",
                        color = if (state.isMonitoring) SignalMint else SignalAmber,
                        isPulsing = state.isMonitoring
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = onToggleFullscreen,
                        modifier = Modifier.testTag("toggle_fullscreen_button")
                    ) {
                        Icon(
                            imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                            contentDescription = if (isFullscreen) "Exit full screen" else "Enter full screen",
                            tint = if (isFullscreen) SignalMint else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Button(
                        onClick = onToggleMonitoring,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.isMonitoring) LabSurfaceHigh else SignalMint,
                            contentColor = if (state.isMonitoring) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.background
                        ),
                        modifier = Modifier.testTag("toggle_monitor_button")
                    ) {
                        Icon(
                            imageVector = if (state.isMonitoring) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isMonitoring) "Pause sensors" else "Start sensors",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (state.isMonitoring) "Pause" else "Start",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }

        // Mic permission prompt if missing
        if (!state.hasMicPermission) {
            item {
                PermissionPromptCard(
                    title = "Enable Microphone Envelope",
                    description = "Grants real-time sound dBFS, breathing cadence & pause-watch detection. Only a compact 1 Hz envelope is kept — no raw audio is saved.",
                    buttonLabel = "Grant Microphone Access",
                    accent = SignalCyan,
                    testTag = "grant_mic_button",
                    onRequest = onRequestMicPermission
                )
            }
        }

        // KPI Grid Row 1: Heart Rate & Breath
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricHeroCard(
                    title = if (t.ppgIsFaceMode) "Face rPPG" else "Heart Rate",
                    value = t.heartRateBpm?.toString() ?: "—",
                    unit = "BPM",
                    subtitle = when {
                        t.heartRateBpm != null && t.hrvRmssdMs != null -> "HRV ${t.hrvRmssdMs}ms • ${(t.ppgSignalQuality * 100).roundToInt()}% qual"
                        t.heartRateBpm != null -> "Quality ${(t.ppgSignalQuality * 100).roundToInt()}% • Tap to open"
                        t.ppgFingerDetected -> "Locking pulse wave…"
                        else -> "Tap for Finger or Face PPG"
                    },
                    accent = SignalMint,
                    icon = Icons.Rounded.Favorite,
                    sparkline = t.ppgWaveform,
                    sparkMin = -1.4f,
                    sparkMax = 1.4f,
                    onClick = { onOpenVisionMode(CameraMode.PPG_HR) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("hr_metric_card")
                )

                MetricHeroCard(
                    title = "Breath Rate",
                    value = breathRpm?.toString() ?: "—",
                    unit = "RPM",
                    subtitle = if (state.breathSource == BreathSource.MIC) "Mic envelope source" else "Chest zero-cross source",
                    accent = SignalCyan,
                    icon = Icons.Rounded.Air,
                    sparkline = t.compactBreathTrace.ifEmpty { t.audioWaveform },
                    sparkMin = 0f,
                    sparkMax = 1f,
                    onClick = { onSelectChannel(GraphChannel.TRACE) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("breath_metric_card")
                )
            }
        }

        // KPI Grid Row 2: Sound & Proximity
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricHeroCard(
                    title = "Sound",
                    value = t.soundDbFs?.let { String.format(Locale.US, "%.0f", it) } ?: "—",
                    unit = "dBFS",
                    subtitle = when {
                        !state.hasMicPermission -> "Needs mic permission"
                        t.soundPeakDbFs != null -> String.format(Locale.US, "Peak %.0f dBFS", t.soundPeakDbFs)
                        else -> "Waiting for mic frame…"
                    },
                    accent = SignalViolet,
                    icon = Icons.Rounded.GraphicEq,
                    sparkline = t.audioWaveform,
                    sparkMin = 0f,
                    sparkMax = 1f,
                    onClick = { onSelectChannel(GraphChannel.AUDIO) },
                    modifier = Modifier.weight(1f)
                )

                MetricHeroCard(
                    title = "Proximity",
                    value = when {
                        t.proximityCm == null -> "N/A"
                        t.proximityIsNear -> "NEAR"
                        else -> "FAR"
                    },
                    unit = if (t.proximityCm != null) String.format(Locale.US, "%.1fcm", t.proximityCm) else "",
                    subtitle = t.motionDeltaMs2?.let {
                        "Motion ${String.format(Locale.US, "%.2f", it)} m/s²"
                    } ?: "Motion: waiting…",
                    accent = if (t.proximityIsNear) SignalCoral else SignalAmber,
                    icon = Icons.Rounded.Sensors,
                    sparkline = t.proximityWaveform,
                    sparkMin = 0f,
                    sparkMax = 1f,
                    onClick = { onSelectChannel(GraphChannel.PROXIMITY) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Secondary Environment & Apnea/Stillness Strip
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(LabSurface)
                    .border(1.dp, LabOutline, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                EnvPill(
                    icon = Icons.Rounded.Speed,
                    label = "Stillness",
                    value = t.stillnessScore?.let { "${(it * 100).roundToInt()}%" } ?: "—",
                    color = SignalMint
                )
                EnvPill(
                    icon = Icons.Rounded.Air,
                    label = "Pause Watch",
                    value = t.breathPauseSeconds?.let { "${it.roundToInt()}s (${t.apneaPauseCount})" } ?: "—",
                    color = if ((t.breathPauseSeconds ?: 0f) >= 10f) SignalCoral else SignalCyan
                )
                EnvPill(
                    icon = Icons.Rounded.LightMode,
                    label = "Light",
                    value = t.lightLux?.let { "${it.roundToInt()} lx" } ?: "—",
                    color = SignalAmber
                )
            }
        }

        // Live hardware event counter strip (direct proof of real sensor delivery)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(LabSurfaceHigh)
                    .border(1.dp, LabOutline, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "RAW EVENTS",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                Text(
                    text = "Accel: ${t.accelEventCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (t.accelEventCount > 0L) SignalMint else TextMuted
                )
                Text(
                    text = "Mic: ${t.audioFrameCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (t.audioFrameCount > 0L) SignalCyan else TextMuted
                )
                Text(
                    text = "Cam: ${t.cameraFrameCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (t.cameraFrameCount > 0L) SignalViolet else TextMuted
                )
            }
        }

        // Breath source switch
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Breath Source:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                BreathSource.entries.forEach { source ->
                    FilterChip(
                        selected = state.breathSource == source,
                        onClick = { onSelectBreathSource(source) },
                        label = { Text(source.label, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SignalCyan.copy(alpha = 0.2f),
                            selectedLabelColor = SignalCyan
                        ),
                        modifier = Modifier.testTag("breath_src_${source.name.lowercase()}")
                    )
                }
            }
        }

        // Live Multi-Channel Oscilloscope
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GraphChannel.entries.forEach { ch ->
                        FilterChip(
                            selected = state.selectedChannel == ch,
                            onClick = { onSelectChannel(ch) },
                            label = { Text(ch.label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.testTag("channel_${ch.name.lowercase()}")
                        )
                    }
                }

                val soundRuleThreshold = rules.firstOrNull {
                    it.enabled && it.metric == TriggerMetric.SOUND_DB
                }?.let { ((it.threshold + 72f) / 72f).coerceIn(0f, 1f) }

                when (state.selectedChannel) {
                    GraphChannel.PPG -> OscilloscopeChart(
                        samples = t.ppgWaveform,
                        lineColor = SignalMint,
                        title = if (t.ppgIsFaceMode) "FACE rPPG (G-CH CHROMATICITY)" else "FINGER PPG (R-CH PULSE)",
                        readoutText = t.heartRateBpm?.let { "$it BPM" } ?: if (t.ppgFingerDetected) "LOCKING" else "WAITING FOR SENSOR",
                        minLabel = "-1.5",
                        maxLabel = "+1.5",
                        valueMin = -1.5f,
                        valueMax = 1.5f
                    )
                    GraphChannel.AUDIO -> OscilloscopeChart(
                        samples = t.audioWaveform,
                        lineColor = SignalCyan,
                        title = "AUDIO / BREATH ENVELOPE",
                        readoutText = t.soundDbFs?.let { String.format(Locale.US, "%.1f dBFS", it) } ?: "WAITING FOR SENSOR",
                        minLabel = "-72 dB",
                        maxLabel = "0 dB",
                        valueMin = 0f,
                        valueMax = 1f,
                        thresholdNormalized = soundRuleThreshold
                    )
                    GraphChannel.MOTION -> OscilloscopeChart(
                        samples = t.motionWaveform,
                        lineColor = SignalAmber,
                        title = "ACCELEROMETER DELTA (CHEST / MOTION)",
                        readoutText = t.motionDeltaMs2?.let { String.format(Locale.US, "%.2f m/s²", it) } ?: "WAITING FOR SENSOR",
                        minLabel = "0",
                        maxLabel = "15",
                        valueMin = 0f,
                        valueMax = 1.5f
                    )
                    GraphChannel.PROXIMITY -> OscilloscopeChart(
                        samples = t.proximityWaveform,
                        lineColor = SignalCoral,
                        title = "PROXIMITY TRIGGER WAVE",
                        readoutText = if (t.proximityCm != null) (if (t.proximityIsNear) "NEAR" else "FAR") else "NO SENSOR",
                        minLabel = "FAR",
                        maxLabel = "NEAR",
                        valueMin = 0f,
                        valueMax = 1f
                    )
                    GraphChannel.TRACE -> OscilloscopeChart(
                        samples = t.compactBreathTrace,
                        lineColor = SignalViolet,
                        title = "COMPACT 1 Hz BREATH TRACE (NO RAW AUDIO)",
                        readoutText = if (t.compactBreathTrace.isEmpty()) "WAITING FOR BREATH" else "${t.compactBreathTrace.size}s buffered",
                        minLabel = "quiet",
                        maxLabel = "peak",
                        valueMin = 0f,
                        valueMax = 1f
                    )
                    GraphChannel.REM_EYE -> OscilloscopeChart(
                        samples = t.remEyeWaveform,
                        lineColor = SignalAmber,
                        title = "REM EYE-BAND LATERAL BURSTS (NO VIDEO SAVED)",
                        readoutText = if (t.cameraFrameCount == 0L) "OPEN VISION → REM" else "${t.remBurstCount} bursts",
                        minLabel = "still",
                        maxLabel = "burst",
                        valueMin = 0f,
                        valueMax = 1.2f
                    )
                }

                // Compact trace saver & quick AI button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onSaveCompactTrace,
                        enabled = t.compactBreathTrace.size >= 3 && !state.isSavingTrace,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_trace_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BookmarkAdd,
                            contentDescription = "Save compact trace",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save Trace", style = MaterialTheme.typography.labelLarge)
                    }

                    Button(
                        onClick = {
                            onQuickAnalyzeAi()
                            onOpenTab(AppTab.AI_LAB)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SignalViolet,
                            contentColor = MaterialTheme.colorScheme.background
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("quick_ai_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "Analyze sample with AI",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Ask AI", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // Latest AI snapshot preview card if available
        if (state.aiSampleState !is AiSampleState.Idle) {
            item {
                val (header, body, color) = when (val s = state.aiSampleState) {
                    is AiSampleState.Loading -> Triple("Gemini Analyst", "Analyzing live sensor snapshot…", SignalViolet)
                    is AiSampleState.Streaming -> Triple("Streaming • ${s.modelLabel}", s.text, SignalViolet)
                    is AiSampleState.Success -> Triple("AI Response • ${s.latencyMs}ms", s.text, SignalMint)
                    is AiSampleState.Error -> Triple("AI Error", s.message, SignalCoral)
                    else -> Triple("", "", SignalViolet)
                }
                Surface(
                    onClick = { onOpenTab(AppTab.AI_LAB) },
                    shape = RoundedCornerShape(18.dp),
                    color = LabSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(color.copy(alpha = 0.08f), Color.Transparent)
                            ),
                            RoundedCornerShape(18.dp)
                        )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(header, style = MaterialTheme.typography.labelMedium, color = color)
                        Text(
                            text = body,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Background Monitor & Explicit Low-Res Screenshot Card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = LabSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, LabOutline, RoundedCornerShape(18.dp))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = if (isBackgroundRunning) SignalMint else SignalCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Background & Screen Capture",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        StatusPill(
                            label = if (isBackgroundRunning) "SERVICE ON" else "FOREGROUND",
                            color = if (isBackgroundRunning) SignalMint else SignalCyan
                        )
                    }

                    Text(
                        text = backgroundStatus
                            ?: "Visible notification keeps motion/proximity/mic envelope running when minimized. Low-res (360px) screenshot requires Android's system consent prompt each time.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onToggleBackgroundService,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("toggle_background_service_button")
                        ) {
                            Text(
                                text = if (isBackgroundRunning) "Stop Bg" else "Run in Bg",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        OutlinedButton(
                            onClick = onRequestLowResScreenshot,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("capture_screen_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Screenshot,
                                contentDescription = "Capture low-res screenshot",
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Screen Shot", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    if (lowResScreenshot != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(LabSurfaceHigh)
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Image(
                                bitmap = lowResScreenshot.asImageBitmap(),
                                contentDescription = "Low-res screenshot preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${lowResScreenshot.width}×${lowResScreenshot.height} px",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SignalMint
                                )
                                Text(
                                    text = "Low-res snapshot ready",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                            Button(
                                onClick = {
                                    onAnalyzeScreenshot(lowResScreenshot)
                                    onOpenTab(AppTab.VISION)
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SignalViolet,
                                    contentColor = MaterialTheme.colorScheme.background
                                )
                            ) {
                                Text("Analyze", style = MaterialTheme.typography.labelSmall)
                            }
                            IconButton(onClick = onClearScreenshot) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear screenshot",
                                    tint = TextMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Footer spacer & wellness note
        item {
            Text(
                text = "Non-diagnostic telemetry tool for experimentation and relaxation awareness — not a medical device.",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
            )
        }
    }
}

@Composable
private fun EnvPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    color: Color
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(imageVector = icon, contentDescription = label, tint = color, modifier = Modifier.size(14.dp))
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
        }
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
