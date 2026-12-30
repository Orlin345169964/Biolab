package com.example.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.TriggerAction
import com.example.data.TriggerEventEntity
import com.example.data.TriggerMetric
import com.example.data.TriggerOperator
import com.example.data.TriggerRuleEntity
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TriggersScreen(
    rules: List<TriggerRuleEntity>,
    events: List<TriggerEventEntity>,
    onToggleRule: (TriggerRuleEntity) -> Unit,
    onTestRule: (TriggerRuleEntity) -> Unit,
    onSaveRule: (TriggerRuleEntity) -> Unit,
    onDeleteRule: (TriggerRuleEntity) -> Unit,
    onClearEvents: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Triggers & Responses",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${rules.count { it.enabled }} active rules • local actuator engine",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
                Button(
                    onClick = { showCreateDialog = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SignalMint,
                        contentColor = MaterialTheme.colorScheme.background
                    ),
                    modifier = Modifier.testTag("add_rule_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "New rule",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Rule", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        items(rules, key = { it.id }) { rule ->
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = LabSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        if (rule.enabled) SignalMint.copy(alpha = 0.35f) else LabOutline,
                        RoundedCornerShape(18.dp)
                    )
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = rule.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            val thresholdText = when (rule.metric) {
                                TriggerMetric.PROXIMITY_NEAR -> "when NEAR"
                                TriggerMetric.HEART_RATE, TriggerMetric.BREATH_RATE ->
                                    "${rule.operator.symbol} ${rule.threshold.toInt()} ${rule.metric.unit}"
                                else -> String.format(Locale.US, "%s %.1f %s", rule.operator.symbol, rule.threshold, rule.metric.unit)
                            }
                            Text(
                                text = "${rule.metric.label} $thresholdText • ${rule.cooldownSeconds}s cooldown",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (rule.enabled) SignalCyan else TextMuted
                            )
                        }
                        Switch(
                            checked = rule.enabled,
                            onCheckedChange = { onToggleRule(rule) },
                            modifier = Modifier.testTag("rule_switch_${rule.id}")
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        rule.actions.forEach { action ->
                            StatusPill(
                                label = action.label.uppercase(),
                                color = when (action) {
                                    TriggerAction.AI_ANALYZE -> SignalViolet
                                    TriggerAction.HAPTIC, TriggerAction.FLASH_UI -> SignalAmber
                                    TriggerAction.TONE, TriggerAction.SPEAK -> SignalCyan
                                    TriggerAction.TORCH_BLINK -> SignalCoral
                                }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { onTestRule(rule) },
                            modifier = Modifier.testTag("test_rule_${rule.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Test trigger",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Test Response", style = MaterialTheme.typography.labelMedium)
                        }

                        IconButton(
                            onClick = { onDeleteRule(rule) },
                            modifier = Modifier.testTag("delete_rule_${rule.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "Delete rule",
                                tint = TextMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        // Event log header
        item {
            Spacer(modifier = Modifier.height(6.dp))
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
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = SignalAmber,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Triggered Event Log",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (events.isNotEmpty()) {
                    IconButton(onClick = onClearEvents) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = "Clear event log",
                            tint = TextMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        if (events.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = LabSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, LabOutline, RoundedCornerShape(16.dp))
                ) {
                    Text(
                        text = "No events fired yet. Tap \"Test Response\" on any rule above or cover the proximity sensor.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(events, key = { it.id }) { evt ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = LabSurfaceHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, LabOutline, RoundedCornerShape(14.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = evt.ruleName,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = timeFormat.format(Date(evt.timestampMs)),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                        Text(
                            text = "${evt.metricLabel}: ${evt.measuredValueText} → ${evt.actionsExecuted}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalCyan
                        )
                        if (!evt.aiNote.isNullOrBlank()) {
                            Text(
                                text = "AI: ${evt.aiNote}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SignalViolet
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateRuleDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { rule ->
                onSaveRule(rule)
                showCreateDialog = false
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateRuleDialog(
    onDismiss: () -> Unit,
    onCreate: (TriggerRuleEntity) -> Unit
) {
    var name by remember { mutableStateOf("Custom Sensor Rule") }
    var metric by remember { mutableStateOf(TriggerMetric.SOUND_DB) }
    var operator by remember { mutableStateOf(TriggerOperator.GREATER_THAN) }
    var threshold by remember { mutableFloatStateOf(TriggerMetric.SOUND_DB.defaultThreshold) }
    var cooldown by remember { mutableFloatStateOf(8f) }
    var selectedActions by remember { mutableStateOf(setOf(TriggerAction.HAPTIC, TriggerAction.FLASH_UI)) }
    var speakPhrase by remember { mutableStateOf("Alert threshold reached") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LabSurface,
        title = {
            Text(
                text = "New Trigger Rule",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Rule name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Metric", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TriggerMetric.entries.forEach { m ->
                        FilterChip(
                            selected = metric == m,
                            onClick = {
                                metric = m
                                threshold = m.defaultThreshold
                                operator = if (m == TriggerMetric.PROXIMITY_NEAR) TriggerOperator.EQUALS_NEAR else TriggerOperator.GREATER_THAN
                            },
                            label = { Text(m.label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                if (metric != TriggerMetric.PROXIMITY_NEAR) {
                    Text("Condition", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(TriggerOperator.GREATER_THAN, TriggerOperator.LESS_THAN).forEach { op ->
                            FilterChip(
                                selected = operator == op,
                                onClick = { operator = op },
                                label = { Text("${op.label} (${op.symbol})", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Text(
                        text = String.format(Locale.US, "Threshold: %.1f %s", threshold, metric.unit),
                        style = MaterialTheme.typography.labelMedium,
                        color = SignalCyan
                    )
                    Slider(
                        value = threshold.coerceIn(metric.min, metric.max),
                        onValueChange = { threshold = it },
                        valueRange = metric.min..metric.max
                    )
                }

                Text(
                    text = "Cooldown: ${cooldown.toInt()}s",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = cooldown,
                    onValueChange = { cooldown = it },
                    valueRange = 2f..60f
                )

                Text("Actions", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TriggerAction.entries.forEach { action ->
                        val active = action in selectedActions
                        FilterChip(
                            selected = active,
                            onClick = {
                                selectedActions = if (active) selectedActions - action else selectedActions + action
                            },
                            label = { Text(action.label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SignalMint.copy(alpha = 0.2f),
                                selectedLabelColor = SignalMint
                            )
                        )
                    }
                }

                if (TriggerAction.SPEAK in selectedActions) {
                    OutlinedTextField(
                        value = speakPhrase,
                        onValueChange = { speakPhrase = it },
                        label = { Text("Spoken phrase") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val actionsToSave = selectedActions.ifEmpty { setOf(TriggerAction.FLASH_UI) }
                    onCreate(
                        TriggerRuleEntity(
                            name = name.trim().ifBlank { "Custom Rule" },
                            metricName = metric.name,
                            operatorName = operator.name,
                            threshold = threshold,
                            cooldownSeconds = cooldown.toInt(),
                            actionsCsv = actionsToSave.joinToString(",") { it.name },
                            enabled = true,
                            speakPhrase = speakPhrase.trim()
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = SignalMint,
                    contentColor = MaterialTheme.colorScheme.background
                )
            ) {
                Text("Save Rule")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
