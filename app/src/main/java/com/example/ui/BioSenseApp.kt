package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AppTab
import com.example.sensors.BioSenseForegroundService
import com.example.sensors.BioSenseServiceState
import com.example.ui.screens.AiLabScreen
import com.example.ui.screens.MonitorScreen
import com.example.ui.screens.TriggersScreen
import com.example.ui.screens.VisionScreen
import com.example.ui.theme.LabOutline
import com.example.ui.theme.LabSurface
import com.example.ui.theme.LabVoid
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalMint
import com.example.ui.theme.TextMuted
import kotlinx.coroutines.delay

@Composable
fun BioSenseApp(viewModel: BioSenseViewModel) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val rules by viewModel.rules.collectAsStateWithLifecycle()
    val events by viewModel.recentEvents.collectAsStateWithLifecycle()
    val savedTraces by viewModel.compactTraces.collectAsStateWithLifecycle()
    val isBackgroundRunning by BioSenseServiceState.isRunningInBackground.collectAsStateWithLifecycle()
    val backgroundStatus by BioSenseServiceState.lastStatusMessage.collectAsStateWithLifecycle()
    val lowResScreenshot by BioSenseServiceState.lastLowResScreenshot.collectAsStateWithLifecycle()

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshPermissionsAndCapabilities() }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshPermissionsAndCapabilities() }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        BioSenseForegroundService.startMonitor(context)
    }

    val screenCaptureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val data = res.data
        if (res.resultCode == Activity.RESULT_OK && data != null) {
            BioSenseForegroundService.captureLowResScreen(context, res.resultCode, data)
        } else {
            BioSenseServiceState.setStatus("Screen capture cancelled by user")
        }
    }

    // Immersive fullscreen toggle (hides system bars + bottom navigation bar)
    val view = LocalView.current
    var isFullscreen by remember { mutableStateOf(false) }
    LaunchedEffect(isFullscreen) {
        val window = (context as? Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (isFullscreen) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Visual pulse overlay when a trigger rule fires
    var flashVisible by remember { mutableStateOf(false) }
    LaunchedEffect(state.uiFlashNonce) {
        if (state.uiFlashNonce > 0L) {
            flashVisible = true
            delay(360L)
            flashVisible = false
        }
    }

    // Auto-dismiss trigger banner after 4.5s
    LaunchedEffect(state.lastTriggeredBanner) {
        if (state.lastTriggeredBanner != null) {
            delay(4_500L)
            viewModel.dismissTriggeredBanner()
        }
    }

    if (isFullscreen) {
        BackHandler { isFullscreen = false }
    } else if (state.activeTab != AppTab.MONITOR) {
        BackHandler { viewModel.selectTab(AppTab.MONITOR) }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(LabVoid)) {
        val isExpanded = maxWidth >= 840.dp

        Scaffold(
            containerColor = LabVoid,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!isExpanded && !isFullscreen) {
                    NavigationBar(
                        containerColor = LabSurface,
                        tonalElevation = 0.dp
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = state.activeTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = tab.label
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = SignalMint,
                                    selectedTextColor = SignalMint,
                                    indicatorColor = SignalMint.copy(alpha = 0.16f),
                                    unselectedIconColor = TextMuted,
                                    unselectedTextColor = TextMuted
                                ),
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isExpanded) {
                    NavigationRail(
                        containerColor = LabSurface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = state.activeTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val contentModifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 720.dp)

                    when (state.activeTab) {
                        AppTab.MONITOR -> MonitorScreen(
                            state = state,
                            rules = rules,
                            onToggleMonitoring = viewModel::toggleMonitoring,
                            onSelectChannel = viewModel::selectChannel,
                            onSelectBreathSource = viewModel::selectBreathSource,
                            onRequestMicPermission = { micPermLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                            onOpenVisionMode = { mode ->
                                viewModel.setCameraMode(mode)
                                viewModel.selectTab(AppTab.VISION)
                            },
                            onSaveCompactTrace = viewModel::saveCompactTraceSnapshot,
                            onQuickAnalyzeAi = { viewModel.analyzeCurrentSample() },
                            onOpenTab = viewModel::selectTab,
                            isBackgroundRunning = isBackgroundRunning,
                            backgroundStatus = backgroundStatus,
                            lowResScreenshot = lowResScreenshot,
                            onToggleBackgroundService = {
                                if (isBackgroundRunning) {
                                    BioSenseForegroundService.stopMonitor(context)
                                } else {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.POST_NOTIFICATIONS
                                        ) != PackageManager.PERMISSION_GRANTED
                                    ) {
                                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        BioSenseForegroundService.startMonitor(context)
                                    }
                                }
                            },
                            onRequestLowResScreenshot = {
                                val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
                                if (mgr != null) {
                                    screenCaptureLauncher.launch(mgr.createScreenCaptureIntent())
                                } else {
                                    BioSenseServiceState.setStatus("MediaProjection unavailable on this device")
                                }
                            },
                            onAnalyzeScreenshot = { bmp ->
                                viewModel.setCameraMode(com.example.data.CameraMode.VISION_AI)
                                viewModel.analyzeExternalBitmap(bmp)
                            },
                            onClearScreenshot = { BioSenseServiceState.publishScreenshot(null) },
                            isFullscreen = isFullscreen,
                            onToggleFullscreen = { isFullscreen = !isFullscreen },
                            modifier = contentModifier
                        )

                        AppTab.VISION -> VisionScreen(
                            state = state,
                            analyzer = viewModel.cameraAnalyzer,
                            onRequestCameraPermission = { cameraPermLauncher.launch(Manifest.permission.CAMERA) },
                            onSetCameraMode = viewModel::setCameraMode,
                            onToggleFrontCamera = viewModel::toggleFrontCamera,
                            onToggleTorch = viewModel::toggleTorch,
                            onRegisterTorchCallback = viewModel::registerTorchCallback,
                            onSetAutoInterval = viewModel::setAutoVisionInterval,
                            onToggleSpeakSummaries = viewModel::toggleSpeakVisionSummaries,
                            onAnalyzeFrame = viewModel::analyzeCameraFrameNow,
                            onAnalyzeExternalBitmap = viewModel::analyzeExternalBitmap,
                            modifier = contentModifier
                        )

                        AppTab.TRIGGERS -> TriggersScreen(
                            rules = rules,
                            events = events,
                            onToggleRule = viewModel::toggleRuleEnabled,
                            onTestRule = viewModel::testRule,
                            onSaveRule = viewModel::saveRule,
                            onDeleteRule = viewModel::deleteRule,
                            onClearEvents = viewModel::clearEvents,
                            modifier = contentModifier
                        )

                        AppTab.AI_LAB -> AiLabScreen(
                            state = state,
                            sampleSummary = viewModel.buildSampleSummary(state.telemetry),
                            savedTraces = savedTraces,
                            onSelectGoal = viewModel::selectRelaxationGoal,
                            onTogglePacer = viewModel::togglePacer,
                            onToggleAmbientAudio = viewModel::toggleAmbientAudio,
                            onGenerateRelaxationScript = viewModel::generateAdaptiveRelaxationScript,
                            onSpeakLatestAi = viewModel::speakLatestAiResponse,
                            onPromptChange = viewModel::updateCustomAiPrompt,
                            onAnalyzeSample = { q -> viewModel.analyzeCurrentSample(q) },
                            onDeleteTrace = viewModel::deleteCompactTrace,
                            modifier = contentModifier
                        )
                    }
                }
            }
        }

        // Visual flash feedback when a trigger rule fires
        AnimatedVisibility(
            visible = flashVisible,
            enter = fadeIn(tween(80)),
            exit = fadeOut(tween(260))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(SignalCoral.copy(alpha = 0.22f))
                    .border(6.dp, SignalCoral.copy(alpha = 0.7f))
            )
        }

        // Top floating trigger notification banner
        AnimatedVisibility(
            visible = state.lastTriggeredBanner != null,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(200)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = LabSurface,
                shadowElevation = 8.dp,
                modifier = Modifier.border(1.dp, SignalMint.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = SignalMint,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = state.lastTriggeredBanner.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(onClick = viewModel::dismissTriggeredBanner) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss alert",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun tabIcon(tab: AppTab, selected: Boolean) = when (tab) {
    AppTab.MONITOR -> if (selected) Icons.Rounded.MonitorHeart else Icons.Outlined.MonitorHeart
    AppTab.VISION -> if (selected) Icons.Rounded.Visibility else Icons.Outlined.Visibility
    AppTab.TRIGGERS -> if (selected) Icons.Rounded.Bolt else Icons.Outlined.Bolt
    AppTab.AI_LAB -> if (selected) Icons.Rounded.AutoAwesome else Icons.Outlined.AutoAwesome
}
