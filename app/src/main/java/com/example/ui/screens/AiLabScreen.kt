package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.AiSampleState
import com.example.data.CompactTraceEntity
import com.example.data.RelaxationGoal
import com.example.ui.BioSenseUiState
import com.example.ui.components.AvailabilityBadge
import com.example.ui.components.MiniSparkline
import com.example.ui.components.StatusPill
import com.example.ui.theme.LabOutline
import com.example.ui.theme.LabSurface
import com.example.ui.theme.LabSurfaceHigh
import com.example.ui.theme.LabVoid
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalMint
import com.example.ui.theme.SignalViolet
import com.example.ui.theme.TextMuted

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiLabScreen(
    state: BioSenseUiState,
    sampleSummary: String,
    savedTraces: List<CompactTraceEntity>,
    onSelectGoal: (RelaxationGoal) -> Unit,
    onTogglePacer: () -> Unit,
    onToggleAmbientAudio: () -> Unit,
    onGenerateRelaxationScript: () -> Unit,
    onSpeakLatestAi: () -> Unit,
    onPromptChange: (String) -> Unit,
    onAnalyzeSample: (String) -> Unit,
    onDeleteTrace: (CompactTraceEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val pacerScale by animateFloatAsState(
        targetValue = 0.68f + (state.pacerProgress * 0.34f),
        animationSpec = tween(durationMillis = 120),
        label = "breath_orb"
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "AI Coach & Lab",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Adaptive relaxation pacing, live sample AI, compact traces & device sensor matrix",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        }

        // Adaptive Relaxation Pacer & Branching Script Card
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = LabSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, SignalCyan.copy(alpha = 0.4f), RoundedCornerShape(22.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SelfImprovement,
                                contentDescription = null,
                                tint = SignalCyan,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Adaptive Breath Coach",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        StatusPill(
                            label = if (state.telemetry.heartRateBpm != null && state.telemetry.heartRateBpm > 88) {
                                "EXTENDED EXHALE"
                            } else {
                                "${state.relaxationGoal.targetRpm} RPM TARGET"
                            },
                            color = SignalCyan
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        RelaxationGoal.entries.forEach { goal ->
                            FilterChip(
                                selected = state.relaxationGoal == goal,
                                onClick = { onSelectGoal(goal) },
                                label = { Text(goal.label, style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SignalCyan.copy(alpha = 0.22f),
                                    selectedLabelColor = SignalCyan
                                ),
                                modifier = Modifier.testTag("goal_${goal.name.lowercase()}")
                            )
                        }
                    }

                    // Breathing Orb Visualizer
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(124.dp)
                                .scale(pacerScale)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        listOf(
                                            SignalCyan.copy(alpha = 0.45f),
                                            SignalMint.copy(alpha = 0.14f),
                                            LabVoid
                                        )
                                    )
                                )
                                .border(2.dp, SignalCyan.copy(alpha = 0.8f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = state.pacerPhaseLabel,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onTogglePacer,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("toggle_pacer_button")
                        ) {
                            Icon(
                                imageVector = if (state.isPacerActive) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Toggle pacer",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (state.isPacerActive) "Stop Pacer" else "Start Pacer")
                        }

                        Button(
                            onClick = onGenerateRelaxationScript,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SignalViolet,
                                contentColor = MaterialTheme.colorScheme.background
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("generate_script_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = "Generate adaptive script",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("AI Script")
                        }
                    }

                    FilterChip(
                        selected = state.isAmbientAudioEnabled,
                        onClick = onToggleAmbientAudio,
                        label = {
                            Text(
                                text = if (state.isAmbientAudioEnabled) "Adaptive Audio Swell: ON" else "Adaptive Audio Swell: OFF",
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = "Adaptive audio swell",
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SignalMint.copy(alpha = 0.22f),
                            selectedLabelColor = SignalMint
                        ),
                        modifier = Modifier.testTag("toggle_ambient_audio_chip")
                    )
                }
            }
        }

        // Live Sample AI Analyst Card
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = LabSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, LabOutline, RoundedCornerShape(20.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Gemini Live Sample Response",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (state.aiSampleState is AiSampleState.Success) {
                            IconButton(
                                onClick = onSpeakLatestAi,
                                modifier = Modifier.testTag("speak_ai_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VolumeUp,
                                    contentDescription = "Speak AI response",
                                    tint = SignalMint,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    // Active response box
                    when (val ai = state.aiSampleState) {
                        is AiSampleState.Idle -> {
                            Text(
                                text = "Tap a quick prompt or ask about your live heart rate, breath cadence, stillness, pauses, or camera frame.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        }
                        is AiSampleState.Loading -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = SignalViolet
                                )
                                Text(
                                    text = "Sending compact telemetry snapshot to Gemini…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SignalViolet
                                )
                            }
                        }
                        is AiSampleState.Streaming -> {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = LabVoid,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("STREAMING • ${ai.modelLabel}", style = MaterialTheme.typography.labelSmall, color = SignalViolet)
                                    Text(ai.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                        is AiSampleState.Success -> {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = LabVoid,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, SignalMint.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "${ai.modelLabel} • ${ai.latencyMs}ms",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SignalMint
                                    )
                                    Text(
                                        text = ai.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                        is AiSampleState.Error -> {
                            Text(
                                text = ai.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = SignalCoral
                            )
                        }
                    }

                    // Quick prompt chips
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "Assess breath cadence",
                            "Explain HR & stillness",
                            "Check pause watch",
                            "Suggest trigger rule"
                        ).forEach { chip ->
                            FilterChip(
                                selected = false,
                                onClick = { onAnalyzeSample(chip) },
                                label = { Text(chip, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = state.customAiPrompt,
                            onValueChange = onPromptChange,
                            placeholder = { Text("Ask about this live sample…", style = MaterialTheme.typography.bodySmall) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("ai_prompt_input")
                        )
                        Button(
                            onClick = { onAnalyzeSample(state.customAiPrompt) },
                            enabled = state.aiSampleState !is AiSampleState.Loading,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SignalMint,
                                contentColor = MaterialTheme.colorScheme.background
                            ),
                            modifier = Modifier.testTag("send_ai_prompt_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Send,
                                contentDescription = "Send prompt",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // Raw telemetry buffer sent to AI
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = LabVoid,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = sampleSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }

        // Compact Breath Trace Library
        item {
            Text(
                text = "Saved Compact Traces (${savedTraces.size})",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        if (savedTraces.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = LabSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, LabOutline, RoundedCornerShape(14.dp))
                ) {
                    Text(
                        text = "No compact traces saved yet. Tap \"Save Trace\" on Monitor to store a lightweight 1 Hz breath envelope (hundreds of bytes, no raw audio/video).",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            items(savedTraces, key = { it.id }) { trace ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = LabSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, LabOutline, RoundedCornerShape(16.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(trace.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                val stillText = if (trace.stillnessPercent >= 0) "${trace.stillnessPercent}%" else "—"
                                Text(
                                    text = "${trace.durationSec}s • ${trace.tracePointsCsv.length} B • Pauses: ${trace.pauseCount} • Still: $stillText",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SignalCyan
                                )
                            }
                            Row {
                                IconButton(
                                    onClick = {
                                        val shareText = buildString {
                                            appendLine("BioSense Lab Compact Trace")
                                            appendLine("Label: ${trace.label}")
                                            appendLine("Duration: ${trace.durationSec}s | HR: ${trace.avgHrBpm ?: "-"} BPM | Breath: ${trace.avgBreathRpm ?: "-"} RPM")
                                            val stillLabel = if (trace.stillnessPercent >= 0) "${trace.stillnessPercent}%" else "—"
                                            appendLine("Pauses (>=10s): ${trace.pauseCount} | Stillness: $stillLabel")
                                            appendLine("Envelope (1Hz, 0..100): ${trace.tracePointsCsv}")
                                        }
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, shareText)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share compact trace"))
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Share,
                                        contentDescription = "Share trace CSV",
                                        tint = SignalCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(onClick = { onDeleteTrace(trace) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Delete,
                                        contentDescription = "Delete trace",
                                        tint = TextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        MiniSparkline(
                            samples = trace.pointsNormalized,
                            color = SignalViolet,
                            valueMin = 0f,
                            valueMax = 1f,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(36.dp)
                        )
                    }
                }
            }
        }

        // Device Sensor & BLE Hardware Capability Matrix
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "What This Phone Can Access",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        items(state.capabilities, key = { it.id }) { cap ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = LabSurfaceHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, LabOutline, RoundedCornerShape(14.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = cap.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${cap.category} • ${cap.detail}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                    AvailabilityBadge(status = cap.status)
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}
