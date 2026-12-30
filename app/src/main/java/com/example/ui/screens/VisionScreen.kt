package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.CameraMode
import com.example.sensors.BioCameraAnalyzer
import com.example.ui.BioSenseUiState
import com.example.ui.components.OscilloscopeChart
import com.example.ui.components.PermissionPromptCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.LabOutline
import com.example.ui.theme.LabSurface
import com.example.ui.theme.LabSurfaceHigh
import com.example.ui.theme.LabVoid
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalMint
import com.example.ui.theme.SignalViolet
import com.example.ui.theme.TextMuted
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VisionScreen(
    state: BioSenseUiState,
    analyzer: BioCameraAnalyzer,
    onRequestCameraPermission: () -> Unit,
    onSetCameraMode: (CameraMode) -> Unit,
    onToggleFrontCamera: () -> Unit,
    onToggleTorch: () -> Unit,
    onRegisterTorchCallback: (((Boolean) -> Unit)?) -> Unit,
    onSetAutoInterval: (Int) -> Unit,
    onToggleSpeakSummaries: () -> Unit,
    onAnalyzeFrame: () -> Unit,
    onAnalyzeExternalBitmap: (Bitmap) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val visionMetrics by analyzer.visionMetrics.collectAsStateWithLifecycle()

    var cameraError by remember { mutableStateOf<String?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    // Zero-permission Android Photo Picker for "by picture" color/shape/volume/AI inspection
    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull()?.let { bmp ->
                onAnalyzeExternalBitmap(bmp)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onRegisterTorchCallback(null)
            analysisExecutor.shutdown()
        }
    }

    LaunchedEffect(boundCamera, state.torchEnabled, state.useFrontCamera) {
        val cam = boundCamera ?: return@LaunchedEffect
        if (cam.cameraInfo.hasFlashUnit() && !state.useFrontCamera) {
            runCatching { cam.cameraControl.enableTorch(state.torchEnabled) }
        }
    }

    LaunchedEffect(state.hasCameraPermission, state.useFrontCamera) {
        if (!state.hasCameraPermission) return@LaunchedEffect
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                    .also { it.setAnalyzer(analysisExecutor, analyzer) }

                val selector = if (state.useFrontCamera) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                provider.unbindAll()
                val cam = provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                boundCamera = cam
                onRegisterTorchCallback { enabled ->
                    if (cam.cameraInfo.hasFlashUnit()) {
                        runCatching { cam.cameraControl.enableTorch(enabled) }
                    }
                }
                cameraError = null
            } catch (e: Exception) {
                Log.e("VisionScreen", "Camera bind failed", e)
                cameraError = "Camera unavailable: ${e.localizedMessage ?: "No hardware camera found"}"
            }
        }, ContextCompat.getMainExecutor(context))
    }

    val t = state.telemetry
    val beatAgeMs = (System.currentTimeMillis() - t.lastBeatTimestampMs).coerceAtLeast(0L)
    val pulseScale by animateFloatAsState(
        targetValue = if (t.lastBeatTimestampMs > 0L && beatAgeMs < 240L) 1.24f else 1f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 450f),
        label = "ppg_pulse"
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Vision & Optical Lab",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CameraMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.cameraMode == mode,
                            onClick = { onSetCameraMode(mode) },
                            label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = when (mode) {
                                    CameraMode.VISION_AI -> SignalViolet.copy(alpha = 0.22f)
                                    CameraMode.PPG_HR -> SignalMint.copy(alpha = 0.22f)
                                    CameraMode.FACE_RPPG -> SignalCyan.copy(alpha = 0.22f)
                                    CameraMode.REM_EYE_TRACK -> SignalAmber.copy(alpha = 0.22f)
                                },
                                selectedLabelColor = when (mode) {
                                    CameraMode.VISION_AI -> SignalViolet
                                    CameraMode.PPG_HR -> SignalMint
                                    CameraMode.FACE_RPPG -> SignalCyan
                                    CameraMode.REM_EYE_TRACK -> SignalAmber
                                }
                            ),
                            modifier = Modifier.testTag("cam_mode_${mode.name.lowercase()}")
                        )
                    }
                }
            }
        }

        if (!state.hasCameraPermission) {
            item {
                PermissionPromptCard(
                    title = "Enable Camera Access",
                    description = "Required for live object/motion tracking, color & shape analysis, fingertip PPG heart rate, and Face rPPG. You can also analyze a saved photo below without camera permission.",
                    buttonLabel = "Grant Camera Access",
                    accent = SignalViolet,
                    testTag = "grant_camera_button",
                    onRequest = onRequestCameraPermission
                )
            }
        } else {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(LabVoid)
                        .border(1.dp, LabOutline, RoundedCornerShape(22.dp))
                ) {
                    if (cameraError != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = "Camera error",
                                tint = SignalAmber,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = cameraError.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        AndroidView(
                            factory = { previewView },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Live Object Tracking Bounding Box & Centroid Overlay in Vision AI mode
                    if (state.cameraMode == CameraMode.VISION_AI && visionMetrics.hasTrackingLock) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val left = visionMetrics.boxLeft * size.width
                            val top = visionMetrics.boxTop * size.height
                            val right = visionMetrics.boxRight * size.width
                            val bottom = visionMetrics.boxBottom * size.height
                            drawRect(
                                color = SignalMint.copy(alpha = 0.85f),
                                topLeft = Offset(left, top),
                                size = Size((right - left).coerceAtLeast(16f), (bottom - top).coerceAtLeast(16f)),
                                style = Stroke(width = 3f)
                            )
                            val cx = visionMetrics.trackedX * size.width
                            val cy = visionMetrics.trackedY * size.height
                            drawCircle(
                                color = SignalCyan,
                                radius = 9f,
                                center = Offset(cx, cy),
                                style = Stroke(width = 2.5f)
                            )
                        }
                    }

                    // Overlay ROI guide for Face rPPG / Finger PPG
                    if (state.cameraMode == CameraMode.FACE_RPPG || state.cameraMode == CameraMode.PPG_HR) {
                        val accent = if (state.cameraMode == CameraMode.FACE_RPPG) SignalCyan else SignalMint
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(if (state.cameraMode == CameraMode.FACE_RPPG) 170.dp else 130.dp)
                                .border(
                                    width = 2.dp,
                                    color = if (t.ppgFingerDetected) accent else SignalAmber.copy(alpha = 0.8f),
                                    shape = CircleShape
                                )
                        )
                        Surface(
                            color = LabVoid.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = if (state.cameraMode == CameraMode.FACE_RPPG) {
                                    "Center forehead in steady light • hold still for green-channel rPPG"
                                } else {
                                    "Cover rear lens & flash gently with fingertip"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }

                    // Horizontal eye-band targeting overlay for REM eye-motion burst tracking
                    if (state.cameraMode == CameraMode.REM_EYE_TRACK) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val left = size.width * 0.20f
                            val top = size.height * 0.32f
                            val w = size.width * 0.60f
                            val h = size.height * 0.22f
                            val boxColor = if (visionMetrics.remLateralBurstDetected) SignalCoral else SignalAmber
                            drawRect(
                                color = boxColor.copy(alpha = 0.9f),
                                topLeft = Offset(left, top),
                                size = Size(w, h),
                                style = Stroke(width = 3f)
                            )
                        }
                        Surface(
                            color = LabVoid.copy(alpha = 0.8f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = "Align closed eyelids in band • no raw video saved (needs IR or dim light)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }

                    // Top controls inside camera viewport
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            label = when (state.cameraMode) {
                                CameraMode.VISION_AI -> when {
                                    visionMetrics.frameCount == 0L -> "WAITING FRAME"
                                    visionMetrics.hasTrackingLock -> "TRACK LOCK • #${visionMetrics.frameCount}"
                                    state.autoVisionIntervalSec > 0 -> "AUTO ${state.autoVisionCountdownSec}s"
                                    else -> "LIVE • #${visionMetrics.frameCount}"
                                }
                                CameraMode.PPG_HR -> if (t.ppgFingerDetected) "FINGER LOCK" else if (visionMetrics.frameCount == 0L) "WAITING FRAME" else "NO FINGER"
                                CameraMode.FACE_RPPG -> if (t.ppgFingerDetected) "FACE LOCK" else if (visionMetrics.frameCount == 0L) "WAITING FRAME" else "LOW LIGHT"
                                CameraMode.REM_EYE_TRACK -> when {
                                    visionMetrics.frameCount == 0L -> "WAITING FRAME"
                                    visionMetrics.remLateralBurstDetected -> "REM BURST"
                                    visionMetrics.hasTrackingLock -> "EYE BAND OK"
                                    else -> "TOO DARK"
                                }
                            },
                            color = when (state.cameraMode) {
                                CameraMode.VISION_AI -> if (visionMetrics.hasTrackingLock) SignalMint else SignalViolet
                                CameraMode.PPG_HR -> if (t.ppgFingerDetected) SignalMint else SignalAmber
                                CameraMode.FACE_RPPG -> if (t.ppgFingerDetected) SignalCyan else SignalAmber
                                CameraMode.REM_EYE_TRACK -> if (visionMetrics.remLateralBurstDetected) SignalCoral else SignalAmber
                            },
                            isPulsing = state.isVisionAnalyzing || t.ppgFingerDetected || visionMetrics.hasTrackingLock
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (!state.useFrontCamera) {
                                Surface(color = LabVoid.copy(alpha = 0.7f), shape = CircleShape) {
                                    IconButton(
                                        onClick = onToggleTorch,
                                        modifier = Modifier.testTag("toggle_torch_button")
                                    ) {
                                        Icon(
                                            imageVector = if (state.torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                            contentDescription = "Toggle flash torch",
                                            tint = if (state.torchEnabled) SignalAmber else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                            Surface(color = LabVoid.copy(alpha = 0.7f), shape = CircleShape) {
                                IconButton(
                                    onClick = onToggleFrontCamera,
                                    modifier = Modifier.testTag("switch_camera_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Cameraswitch,
                                        contentDescription = "Switch camera",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // On-device real-time Color / Shape / Motion / Volume(Area) strip in Vision mode
        if (state.cameraMode == CameraMode.VISION_AI && state.hasCameraPermission) {
            item {
                val hasLiveFrame = visionMetrics.frameCount > 0L
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(LabSurface)
                        .border(1.dp, LabOutline, RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(if (hasLiveFrame) Color(visionMetrics.avgR, visionMetrics.avgG, visionMetrics.avgB) else LabVoid)
                                    .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape)
                            )
                            Column {
                                Text("Color", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                Text(
                                    if (hasLiveFrame) visionMetrics.dominantColorName else "—",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Motion", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text(
                                if (hasLiveFrame) String.format(Locale.US, "%.0f%%", visionMetrics.motionPercent) else "—",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (hasLiveFrame) SignalCyan else TextMuted
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Area/Vol*", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text(
                                if (hasLiveFrame && visionMetrics.hasTrackingLock) String.format(Locale.US, "%.0f%%", visionMetrics.areaPercent) else "—",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (hasLiveFrame && visionMetrics.hasTrackingLock) SignalMint else TextMuted
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Shape", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text(
                                if (hasLiveFrame) visionMetrics.shapeLabel else "No frame",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (hasLiveFrame) SignalAmber else TextMuted
                            )
                        }
                    }
                    Text(
                        text = if (hasLiveFrame) "CameraX Frame #${visionMetrics.frameCount}" else "Waiting for real camera frame…",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hasLiveFrame) SignalMint else TextMuted
                    )
                }
            }

            // Geometric Cylinder Volume Estimator (bottles, cans, cups, tubes: V = π r² h)
            item {
                var showCylinderEstimator by remember { mutableStateOf(false) }
                var refHeightCm by remember { mutableFloatStateOf(16f) }
                val activeMetrics = state.pickedPhotoMetrics ?: visionMetrics
                val hasLock = activeMetrics.hasTrackingLock
                val bw = (activeMetrics.boxRight - activeMetrics.boxLeft)
                val bh = (activeMetrics.boxBottom - activeMetrics.boxTop)
                val validBox = hasLock && bw > 0.01f && bh > 0.01f
                val estDiameterCm = if (validBox) (refHeightCm * (bw / bh)).coerceIn(0.5f, 60f) else null
                val estVolumeMl = estDiameterCm?.let { d ->
                    val r = d / 2f
                    (kotlin.math.PI * r * r * refHeightCm).toFloat()
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = LabSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, LabOutline, RoundedCornerShape(16.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Cylinder Volume (V = πr²h)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (estVolumeMl != null && estDiameterCm != null) {
                                        String.format(
                                            Locale.US,
                                            "≈ %.0f mL  •  d=%.1f cm  •  h=%.1f cm",
                                            estVolumeMl,
                                            estDiameterCm,
                                            refHeightCm
                                        )
                                    } else {
                                        "— mL  •  No object lock"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (estVolumeMl != null) SignalMint else TextMuted
                                )
                            }
                            FilterChip(
                                selected = showCylinderEstimator,
                                onClick = { showCylinderEstimator = !showCylinderEstimator },
                                label = { Text(if (showCylinderEstimator) "Hide" else "Calibrate", style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("cylinder_volume_chip")
                            )
                        }

                        if (showCylinderEstimator) {
                            Text(
                                text = String.format(Locale.US, "Reference object height: %.1f cm (bottle, can, cup, tube)", refHeightCm),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Slider(
                                value = refHeightCm,
                                onValueChange = { refHeightCm = it },
                                valueRange = 5f..40f
                            )
                            Text(
                                text = "Requires a live tracked bounding box or a picked photo with a distinct subject. Keep camera square to the cylinder.",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }
                }
            }
        }

        // Mode-specific controls
        if (state.cameraMode == CameraMode.REM_EYE_TRACK) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(LabSurface)
                        .border(1.dp, SignalAmber.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (visionMetrics.frameCount > 0L) "${visionMetrics.remBurstCount} bursts" else "—",
                            style = MaterialTheme.typography.displaySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (visionMetrics.frameCount > 0L) {
                                "${visionMetrics.shapeLabel} • ${visionMetrics.dominantColorName} • #${visionMetrics.frameCount}"
                            } else "Waiting for front camera frame…",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (visionMetrics.frameCount > 0L) SignalAmber else TextMuted
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Lateral Energy", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Text(
                            text = if (visionMetrics.frameCount > 0L) String.format(Locale.US, "%.2f", visionMetrics.remBurstEnergy) else "—",
                            style = MaterialTheme.typography.titleLarge,
                            color = if (visionMetrics.frameCount > 0L) SignalCyan else TextMuted
                        )
                    }
                }
            }

            item {
                OscilloscopeChart(
                    samples = t.remEyeWaveform,
                    lineColor = SignalAmber,
                    title = "REM EYE-BAND LATERAL BURSTS (PRIVACY-SAFE)",
                    readoutText = when {
                        visionMetrics.frameCount == 0L -> "WAITING FOR FRAME"
                        visionMetrics.remLateralBurstDetected -> "BURST"
                        else -> "STILL"
                    },
                    minLabel = "still",
                    maxLabel = "burst",
                    valueMin = 0f,
                    valueMax = 1.2f
                )
            }
        } else if (state.cameraMode == CameraMode.PPG_HR || state.cameraMode == CameraMode.FACE_RPPG) {
            item {
                val accent = if (state.cameraMode == CameraMode.FACE_RPPG) SignalCyan else SignalMint
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(LabSurface)
                        .border(1.dp, LabOutline, RoundedCornerShape(18.dp))
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .scale(pulseScale)
                                .clip(CircleShape)
                                .background(accent.copy(alpha = 0.18f))
                                .border(2.dp, accent, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = "Heart beat pulse",
                                tint = accent,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Column {
                            Text(
                                text = t.heartRateBpm?.let { "$it BPM" } ?: "— BPM",
                                style = MaterialTheme.typography.displaySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (state.cameraMode == CameraMode.FACE_RPPG) {
                                    "Face rPPG quality ${(t.ppgSignalQuality * 100).roundToInt()}% (experimental)"
                                } else {
                                    "Finger PPG quality ${(t.ppgSignalQuality * 100).roundToInt()}%"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }
                }
            }

            item {
                OscilloscopeChart(
                    samples = t.ppgWaveform,
                    lineColor = if (state.cameraMode == CameraMode.FACE_RPPG) SignalCyan else SignalMint,
                    title = if (state.cameraMode == CameraMode.FACE_RPPG) "LIVE FACE rPPG (GREEN CH)" else "LIVE FINGER PPG (RED CH)",
                    readoutText = if (t.ppgFingerDetected) "TRACKING" else "WAITING",
                    minLabel = "-1.5",
                    maxLabel = "+1.5",
                    valueMin = -1.5f,
                    valueMax = 1.5f
                )
            }
        } else {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onAnalyzeFrame,
                            enabled = state.hasCameraPermission && !state.isVisionAnalyzing,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SignalViolet,
                                contentColor = MaterialTheme.colorScheme.background
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("analyze_frame_button")
                        ) {
                            if (state.isVisionAnalyzing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.background
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = "Analyze camera frame",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (state.isVisionAnalyzing) "Analyzing…" else "Analyze Frame")
                        }

                        OutlinedButton(
                            onClick = {
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = !state.isVisionAnalyzing,
                            modifier = Modifier.testTag("pick_photo_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = "Pick picture to analyze",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Photo")
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Auto:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        listOf(0 to "Off", 5 to "5s", 10 to "10s").forEach { (sec, label) ->
                            FilterChip(
                                selected = state.autoVisionIntervalSec == sec,
                                onClick = { onSetAutoInterval(sec) },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("auto_vision_${sec}s")
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        FilterChip(
                            selected = state.speakVisionSummaries,
                            onClick = onToggleSpeakSummaries,
                            label = { Text("TTS", style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.RecordVoiceOver,
                                    contentDescription = "Speak summaries",
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            modifier = Modifier.testTag("speak_vision_chip")
                        )
                    }
                }
            }

            if (state.visionError != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = SignalCoral.copy(alpha = 0.14f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, SignalCoral.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    ) {
                        Text(
                            text = state.visionError,
                            style = MaterialTheme.typography.bodySmall,
                            color = SignalCoral,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            val pickedBmp = state.pickedPhotoBitmap
            val pickedMetrics = state.pickedPhotoMetrics
            if (pickedBmp != null && pickedMetrics != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = LabSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, LabOutline, RoundedCornerShape(16.dp))
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                bitmap = pickedBmp.asImageBitmap(),
                                contentDescription = "Picked photo preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = "Photo Metrics (On-Device)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Color: ${pickedMetrics.dominantColorName} • Edges: ${pickedMetrics.edgeDensityPercent.roundToInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SignalCyan
                                )
                                Text(
                                    text = "Shape: ${pickedMetrics.shapeLabel} • Visual Area: ${pickedMetrics.areaPercent.roundToInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SignalMint
                                )
                            }
                        }
                    }
                }
            }

            val result = state.latestVisionResult
            if (result != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = LabSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                if (result.alertFlag) SignalCoral else SignalViolet.copy(alpha = 0.45f),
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
                                StatusPill(
                                    label = if (result.alertFlag) "ALERT FLAG" else "SCENE OK",
                                    color = if (result.alertFlag) SignalCoral else SignalMint
                                )
                                Text(
                                    text = "${result.modelUsed} • ${result.latencyMs}ms",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                            Text(
                                text = result.sceneSummary,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Response: ${result.recommendedResponse}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SignalCyan
                            )
                            if (result.detectedObjects.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    result.detectedObjects.forEach { obj ->
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = LabSurfaceHigh,
                                            modifier = Modifier.border(1.dp, LabOutline, RoundedCornerShape(10.dp))
                                        ) {
                                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                                Text(
                                                    text = "${obj.name} (${obj.position})",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = SignalViolet
                                                )
                                                if (obj.note.isNotBlank()) {
                                                    Text(
                                                        text = obj.note,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = TextMuted
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "*2D apparent area % from motion blob; true 3D volume needs a reference size or depth sensor (ToF/ARCore).",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
        }
    }
}
