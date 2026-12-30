package com.example.sensors

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.example.data.CameraMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class PpgSnapshot(
    val heartRateBpm: Int? = null,
    val hrvRmssdMs: Int? = null,
    val signalQuality: Float = 0f,
    val fingerDetected: Boolean = false,
    val isFaceMode: Boolean = false,
    val acWaveSample: Float = 0f,
    val meanRed: Float = 0f,
    val lastBeatTimestampMs: Long = 0L
)

data class LiveVisionMetrics(
    val dominantColorName: String = "Neutral",
    val avgR: Int = 0,
    val avgG: Int = 0,
    val avgB: Int = 0,
    val motionPercent: Float = 0f,
    val trackedX: Float = 0.5f,
    val trackedY: Float = 0.5f,
    val boxLeft: Float = 0f,
    val boxTop: Float = 0f,
    val boxRight: Float = 0f,
    val boxBottom: Float = 0f,
    val areaPercent: Float = 0f,
    val shapeLabel: String = "No lock",
    val edgeDensityPercent: Float = 0f,
    val hasTrackingLock: Boolean = false,
    val remBurstEnergy: Float = 0f,
    val remLateralBurstDetected: Boolean = false,
    val remBurstCount: Int = 0,
    val frameCount: Long = 0L
)

class BioCameraAnalyzer(
    private val modeProvider: () -> CameraMode,
    private val onPpgSample: (PpgSnapshot) -> Unit
) : ImageAnalysis.Analyzer {

    private val _latestFrame = MutableStateFlow<Bitmap?>(null)
    val latestFrame: StateFlow<Bitmap?> = _latestFrame.asStateFlow()

    private val _visionMetrics = MutableStateFlow(LiveVisionMetrics())
    val visionMetrics: StateFlow<LiveVisionMetrics> = _visionMetrics.asStateFlow()

    @Volatile
    private var lastFrameCopyMs = 0L

    // PPG / rPPG DSP state
    private var lastMode: CameraMode = CameraMode.VISION_AI
    private var baselineSignal = 0f
    private var filteredSignal = 0f
    private var prevAc = 0f
    private var rising = false
    private var lastPeakMs = 0L
    private var lastBeatTimeMs = 0L
    private val beatIntervalsMs = ArrayDeque<Long>()
    private var stableSamples = 0
    private var dynamicAmp = 1f

    // Fast 16x16 grid luminance buffer for frame-to-frame motion/object tracking
    private val gridSize = 16
    private var prevLumaGrid: FloatArray? = null

    // REM eye-band lateral burst state (tracks rapid horizontal saccadic shifts, zero video saved)
    private var prevEyeBand: FloatArray? = null
    private var lastRemBurstMs = 0L
    private var remBurstCount = 0
    private var totalFrames = 0L

    override fun analyze(image: ImageProxy) {
        try {
            totalFrames++
            val mode = modeProvider()
            if (mode != lastMode) {
                resetPpgState()
                lastMode = mode
            }

            val plane = image.planes.firstOrNull() ?: return
            val buffer = plane.buffer
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val width = image.width
            val height = image.height
            val now = System.currentTimeMillis()

            // Fast on-device tracking in VISION_AI or REM_EYE_TRACK modes
            if (mode == CameraMode.VISION_AI) {
                val metrics = computeFastVisionMetrics(buffer, width, height, rowStride, pixelStride)
                _visionMetrics.value = metrics.copy(frameCount = totalFrames)
            } else if (mode == CameraMode.REM_EYE_TRACK) {
                val remMetrics = computeRemEyeBurstMetrics(buffer, width, height, rowStride, pixelStride, now)
                _visionMetrics.value = remMetrics.copy(frameCount = totalFrames)
            }

            if (mode == CameraMode.PPG_HR || mode == CameraMode.FACE_RPPG) {
                val isFaceMode = mode == CameraMode.FACE_RPPG
                val startX = if (isFaceMode) (width * 3) / 10 else width / 4
                val endX = if (isFaceMode) (width * 7) / 10 else (width * 3) / 4
                val startY = if (isFaceMode) height / 5 else height / 4
                val endY = if (isFaceMode) (height * 3) / 5 else (height * 3) / 4

                var sumR = 0L
                var sumG = 0L
                var sumB = 0L
                var count = 0

                val step = 6
                for (y in startY until endY step step) {
                    val rowOffset = y * rowStride
                    for (x in startX until endX step step) {
                        val idx = rowOffset + x * pixelStride
                        if (idx + 2 < buffer.limit()) {
                            sumR += buffer.get(idx).toInt() and 0xFF
                            sumG += buffer.get(idx + 1).toInt() and 0xFF
                            sumB += buffer.get(idx + 2).toInt() and 0xFF
                            count++
                        }
                    }
                }

                if (count > 0) {
                    val meanR = sumR.toFloat() / count
                    val meanG = sumG.toFloat() / count
                    val meanB = sumB.toFloat() / count

                    val validSubject: Boolean
                    val rawChannel: Float
                    val jumpThreshold: Float
                    val minAmpFloor: Float

                    if (isFaceMode) {
                        val luma = 0.299f * meanR + 0.587f * meanG + 0.114f * meanB
                        validSubject = luma in 35f..240f
                        val total = (meanR + meanG + meanB).coerceAtLeast(1f)
                        rawChannel = (meanG / total) * 255f
                        jumpThreshold = 14f
                        minAmpFloor = 0.12f
                    } else {
                        validSubject = meanR > 110f && meanR > meanG * 1.38f
                        rawChannel = meanR
                        jumpThreshold = 35f
                        minAmpFloor = 0.4f
                    }

                    if (validSubject) {
                        if (baselineSignal == 0f || abs(rawChannel - baselineSignal) > jumpThreshold) {
                            baselineSignal = rawChannel
                            filteredSignal = rawChannel
                            stableSamples = 0
                            beatIntervalsMs.clear()
                        } else {
                            baselineSignal = baselineSignal * 0.94f + rawChannel * 0.06f
                            filteredSignal = filteredSignal * 0.58f + rawChannel * 0.42f
                            stableSamples = (stableSamples + 1).coerceAtMost(120)
                        }

                        val acRaw = -(filteredSignal - baselineSignal)
                        dynamicAmp = (dynamicAmp * 0.95f)
                            .coerceAtLeast(abs(acRaw) * 0.85f)
                            .coerceAtLeast(minAmpFloor)
                        val acNorm = (acRaw / dynamicAmp).coerceIn(-1.6f, 1.6f)

                        val wasRising = rising
                        val isNowRising = acRaw > prevAc
                        rising = isNowRising

                        val minPeakFactor = if (isFaceMode) 0.28f else 0.35f
                        if (wasRising && !isNowRising && prevAc > dynamicAmp * minPeakFactor && stableSamples > 18) {
                            val interval = now - lastPeakMs
                            if (interval in 330L..1_500L) {
                                beatIntervalsMs.addLast(interval)
                                while (beatIntervalsMs.size > 10) beatIntervalsMs.removeFirst()
                                lastBeatTimeMs = now
                            }
                            lastPeakMs = now
                        }
                        prevAc = acRaw

                        val bpm = if (beatIntervalsMs.size >= 3) {
                            val sorted = beatIntervalsMs.sorted()
                            val median = sorted[sorted.size / 2]
                            (60_000.0 / median).toInt().coerceIn(42, 185)
                        } else null

                        val hrvRmssd = if (beatIntervalsMs.size >= 4) {
                            var sqDiffSum = 0.0
                            val list = beatIntervalsMs.toList()
                            for (i in 1 until list.size) {
                                val d = (list[i] - list[i - 1]).toDouble()
                                sqDiffSum += d * d
                            }
                            kotlin.math.sqrt(sqDiffSum / (list.size - 1)).toInt().coerceIn(5, 180)
                        } else null

                        val qualityScale = if (isFaceMode) 0.75f else 1f
                        val quality = (stableSamples / 65f).coerceIn(0f, 1f) *
                            (if (beatIntervalsMs.size >= 3) 1f else 0.45f) * qualityScale

                        onPpgSample(
                            PpgSnapshot(
                                heartRateBpm = bpm,
                                hrvRmssdMs = hrvRmssd,
                                signalQuality = quality,
                                fingerDetected = true,
                                isFaceMode = isFaceMode,
                                acWaveSample = acNorm,
                                meanRed = if (isFaceMode) meanG else meanR,
                                lastBeatTimestampMs = lastBeatTimeMs
                            )
                        )
                    } else {
                        resetPpgState()
                        onPpgSample(
                            PpgSnapshot(
                                heartRateBpm = null,
                                signalQuality = 0f,
                                fingerDetected = false,
                                isFaceMode = isFaceMode,
                                acWaveSample = 0f,
                                meanRed = if (isFaceMode) meanG else meanR,
                                lastBeatTimestampMs = 0L
                            )
                        )
                    }
                }
            }

            if (now - lastFrameCopyMs >= 550L) {
                lastFrameCopyMs = now
                val bitmap = rgbaToCompactBitmap(image, maxDimension = 512)
                if (bitmap != null) {
                    _latestFrame.value = bitmap
                }
            }
        } catch (_: Exception) {
            // Keep camera pipeline responsive
        } finally {
            image.close()
        }
    }

    private fun computeFastVisionMetrics(
        buffer: java.nio.ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int
    ): LiveVisionMetrics {
        val currentLuma = FloatArray(gridSize * gridSize)
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L

        var motionSum = 0f
        var activeCells = 0
        var weightedX = 0f
        var weightedY = 0f
        var totalWeight = 0f

        var minGX = gridSize
        var maxGX = 0
        var minGY = gridSize
        var maxGY = 0

        val prev = prevLumaGrid
        val limit = buffer.limit()

        for (gy in 0 until gridSize) {
            val y = ((gy + 0.5f) * height / gridSize).toInt().coerceIn(0, height - 1)
            val rowOffset = y * rowStride
            for (gx in 0 until gridSize) {
                val x = ((gx + 0.5f) * width / gridSize).toInt().coerceIn(0, width - 1)
                val idx = rowOffset + x * pixelStride
                if (idx + 2 >= limit) continue
                val r = buffer.get(idx).toInt() and 0xFF
                val g = buffer.get(idx + 1).toInt() and 0xFF
                val b = buffer.get(idx + 2).toInt() and 0xFF
                sumR += r
                sumG += g
                sumB += b

                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                val cellIdx = gy * gridSize + gx
                currentLuma[cellIdx] = luma

                if (prev != null) {
                    val diff = abs(luma - prev[cellIdx])
                    motionSum += diff
                    if (diff > 18f) {
                        activeCells++
                        val nx = (gx + 0.5f) / gridSize
                        val ny = (gy + 0.5f) / gridSize
                        weightedX += nx * diff
                        weightedY += ny * diff
                        totalWeight += diff
                        if (gx < minGX) minGX = gx
                        if (gx > maxGX) maxGX = gx
                        if (gy < minGY) minGY = gy
                        if (gy > maxGY) maxGY = gy
                    }
                }
            }
        }

        // Edge density across adjacent grid cells
        var edgeHits = 0
        var edgeChecks = 0
        for (gy in 0 until gridSize - 1) {
            for (gx in 0 until gridSize - 1) {
                val c = currentLuma[gy * gridSize + gx]
                val right = currentLuma[gy * gridSize + gx + 1]
                val down = currentLuma[(gy + 1) * gridSize + gx]
                if (abs(c - right) > 20f || abs(c - down) > 20f) edgeHits++
                edgeChecks++
            }
        }

        prevLumaGrid = currentLuma

        val totalSamples = (gridSize * gridSize).toFloat()
        val avgR = (sumR / totalSamples).toInt().coerceIn(0, 255)
        val avgG = (sumG / totalSamples).toInt().coerceIn(0, 255)
        val avgB = (sumB / totalSamples).toInt().coerceIn(0, 255)

        val colorName = classifyColor(avgR, avgG, avgB)
        val motionPercent = ((motionSum / totalSamples) * 1.4f).coerceIn(0f, 100f)
        val edgeDensity = if (edgeChecks > 0) (edgeHits * 100f / edgeChecks) else 0f

        val hasLock = activeCells >= 3 && totalWeight > 0f
        val areaPercent = if (hasLock) {
            ((activeCells * 100f) / totalSamples).coerceIn(0f, 100f)
        } else 0f

        val boxL = if (hasLock) minGX.toFloat() / gridSize else 0f
        val boxR = if (hasLock) (maxGX + 1).toFloat() / gridSize else 0f
        val boxT = if (hasLock) minGY.toFloat() / gridSize else 0f
        val boxB = if (hasLock) (maxGY + 1).toFloat() / gridSize else 0f

        val bw = (boxR - boxL).coerceAtLeast(0.05f)
        val bh = (boxB - boxT).coerceAtLeast(0.05f)
        val ratio = bw / bh
        val shapeLabel = when {
            !hasLock -> if (edgeDensity > 40f) "Detailed Scene" else "Uniform / Still"
            ratio > 1.38f -> "Wide Blob"
            ratio < 0.72f -> "Tall Blob"
            else -> "Compact / Round"
        }

        return LiveVisionMetrics(
            dominantColorName = colorName,
            avgR = avgR,
            avgG = avgG,
            avgB = avgB,
            motionPercent = motionPercent,
            trackedX = if (hasLock) weightedX / totalWeight else 0.5f,
            trackedY = if (hasLock) weightedY / totalWeight else 0.5f,
            boxLeft = boxL,
            boxTop = boxT,
            boxRight = boxR,
            boxBottom = boxB,
            areaPercent = areaPercent,
            shapeLabel = shapeLabel,
            edgeDensityPercent = edgeDensity,
            hasTrackingLock = hasLock
        )
    }

    private fun classifyColor(r: Int, g: Int, b: Int): String {
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val delta = mx - mn
        if (mx < 45) return "Dark / Black"
        if (delta < 20) return if (mx > 185) "Bright / White" else "Neutral Gray"
        val hue = when (mx) {
            r -> (60f * (((g - b).toFloat() / delta) % 6f))
            g -> (60f * (((b - r).toFloat() / delta) + 2f))
            else -> (60f * (((r - g).toFloat() / delta) + 4f))
        }.let { if (it < 0f) it + 360f else it }

        return when {
            hue < 20f || hue >= 340f -> "Red"
            hue < 48f -> "Orange / Amber"
            hue < 75f -> "Yellow"
            hue < 165f -> "Green"
            hue < 205f -> "Cyan"
            hue < 255f -> "Blue"
            hue < 300f -> "Violet"
            else -> "Magenta"
        }
    }

    private fun resetPpgState() {
        baselineSignal = 0f
        filteredSignal = 0f
        prevAc = 0f
        rising = false
        stableSamples = 0
        dynamicAmp = 1f
        beatIntervalsMs.clear()
    }

    private fun rgbaToCompactBitmap(image: ImageProxy, maxDimension: Int): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        buffer.rewind()
        val width = image.width
        val height = image.height
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride

        val rawBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (rowStride == width * pixelStride) {
            rawBitmap.copyPixelsFromBuffer(buffer)
        } else {
            val rowPixels = IntArray(width)
            for (y in 0 until height) {
                val rowOffset = y * rowStride
                for (x in 0 until width) {
                    val idx = rowOffset + x * pixelStride
                    val r = buffer.get(idx).toInt() and 0xFF
                    val g = buffer.get(idx + 1).toInt() and 0xFF
                    val b = buffer.get(idx + 2).toInt() and 0xFF
                    val a = if (idx + 3 < buffer.limit()) buffer.get(idx + 3).toInt() and 0xFF else 255
                    rowPixels[x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                }
                rawBitmap.setPixels(rowPixels, 0, width, 0, y, width, 1)
            }
        }

        val rotation = image.imageInfo.rotationDegrees.toFloat()
        val scale = (maxDimension.toFloat() / maxOf(width, height)).coerceAtMost(1f)
        val matrix = Matrix().apply {
            if (rotation != 0f) postRotate(rotation)
            if (scale < 1f) postScale(scale, scale)
        }
        val transformed = Bitmap.createBitmap(rawBitmap, 0, 0, width, height, matrix, true)
        if (transformed != rawBitmap) {
            rawBitmap.recycle()
        }
        return transformed
    }

    fun analyzeStaticBitmapMetrics(bitmap: Bitmap): LiveVisionMetrics {
        val g = 24
        val scaled = Bitmap.createScaledBitmap(bitmap, g, g, true)
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        val luma = FloatArray(g * g)

        for (y in 0 until g) {
            for (x in 0 until g) {
                val px = scaled.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val gr = (px shr 8) and 0xFF
                val b = px and 0xFF
                sumR += r
                sumG += gr
                sumB += b
                luma[y * g + x] = 0.299f * r + 0.587f * gr + 0.114f * b
            }
        }
        if (scaled != bitmap) scaled.recycle()

        val total = (g * g).toFloat()
        val avgR = (sumR / total).toInt().coerceIn(0, 255)
        val avgG = (sumG / total).toInt().coerceIn(0, 255)
        val avgB = (sumB / total).toInt().coerceIn(0, 255)
        val avgLuma = luma.average().toFloat()

        var edgeHits = 0
        var activeCells = 0
        var minX = g; var maxX = 0; var minY = g; var maxY = 0
        for (y in 0 until g - 1) {
            for (x in 0 until g - 1) {
                val c = luma[y * g + x]
                if (abs(c - luma[y * g + x + 1]) > 22f || abs(c - luma[(y + 1) * g + x]) > 22f) {
                    edgeHits++
                }
                if (abs(c - avgLuma) > 28f) {
                    activeCells++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        val areaPct = ((activeCells * 100f) / total).coerceIn(0f, 100f)
        val bw = ((maxX - minX + 1).coerceAtLeast(1)).toFloat()
        val bh = ((maxY - minY + 1).coerceAtLeast(1)).toFloat()
        val ratio = bw / bh
        val shape = when {
            activeCells < 10 -> "Uniform Frame"
            ratio > 1.35f -> "Wide Subject"
            ratio < 0.74f -> "Tall Subject"
            else -> "Compact / Balanced"
        }

        return LiveVisionMetrics(
            dominantColorName = classifyColor(avgR, avgG, avgB),
            avgR = avgR,
            avgG = avgG,
            avgB = avgB,
            motionPercent = 0f,
            boxLeft = if (activeCells >= 10) minX.toFloat() / g else 0f,
            boxTop = if (activeCells >= 10) minY.toFloat() / g else 0f,
            boxRight = if (activeCells >= 10) (maxX + 1).toFloat() / g else 0f,
            boxBottom = if (activeCells >= 10) (maxY + 1).toFloat() / g else 0f,
            areaPercent = areaPct,
            shapeLabel = shape,
            edgeDensityPercent = (edgeHits * 100f) / ((g - 1) * (g - 1)),
            hasTrackingLock = activeCells >= 10
        )
    }

    private fun computeRemEyeBurstMetrics(
        buffer: java.nio.ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
        nowMs: Long
    ): LiveVisionMetrics {
        // Horizontal eye-level ROI band: middle 60% width, 32%–54% height
        val cols = 20
        val rows = 8
        val band = FloatArray(cols * rows)
        val limit = buffer.limit()
        var sumR = 0L; var sumG = 0L; var sumB = 0L; var samples = 0

        val x0 = (width * 0.20f).toInt()
        val x1 = (width * 0.80f).toInt()
        val y0 = (height * 0.32f).toInt()
        val y1 = (height * 0.54f).toInt()

        for (ry in 0 until rows) {
            val y = (y0 + ((ry + 0.5f) / rows) * (y1 - y0)).toInt().coerceIn(0, height - 1)
            val rowOffset = y * rowStride
            for (rx in 0 until cols) {
                val x = (x0 + ((rx + 0.5f) / cols) * (x1 - x0)).toInt().coerceIn(0, width - 1)
                val idx = rowOffset + x * pixelStride
                if (idx + 2 >= limit) continue
                val r = buffer.get(idx).toInt() and 0xFF
                val g = buffer.get(idx + 1).toInt() and 0xFF
                val b = buffer.get(idx + 2).toInt() and 0xFF
                sumR += r; sumG += g; sumB += b; samples++
                band[ry * cols + rx] = 0.299f * r + 0.587f * g + 0.114f * b
            }
        }

        val prev = prevEyeBand
        var lateralEnergy = 0f
        var verticalEnergy = 0f
        var motionSum = 0f
        var active = 0

        if (prev != null && prev.size == band.size) {
            for (ry in 0 until rows) {
                for (rx in 0 until cols) {
                    val i = ry * cols + rx
                    val diff = abs(band[i] - prev[i])
                    motionSum += diff
                    if (diff > 6f) active++
                    if (rx < cols - 1) {
                        val horizGradShift = abs((band[i + 1] - band[i]) - (prev[i + 1] - prev[i]))
                        lateralEnergy += horizGradShift
                    }
                    if (ry < rows - 1) {
                        val vertGradShift = abs((band[i + cols] - band[i]) - (prev[i + cols] - prev[i]))
                        verticalEnergy += vertGradShift
                    }
                }
            }
        }
        prevEyeBand = band

        val avgLuma = if (samples > 0) ((0.299f * sumR + 0.587f * sumG + 0.114f * sumB) / samples) else 0f
        val normLateral = (lateralEnergy / (cols * rows * 12f)).coerceIn(0f, 1.5f)
        val normVert = (verticalEnergy / (cols * rows * 12f)).coerceIn(0f, 1.5f)
        val remBurst = avgLuma >= 18f && normLateral > 0.22f && normLateral > normVert * 1.08f
        if (remBurst && nowMs - lastRemBurstMs > 900L) {
            remBurstCount++
            lastRemBurstMs = nowMs
        }

        val avgR = if (samples > 0) (sumR / samples).toInt().coerceIn(0, 255) else 0
        val avgG = if (samples > 0) (sumG / samples).toInt().coerceIn(0, 255) else 0
        val avgB = if (samples > 0) (sumB / samples).toInt().coerceIn(0, 255) else 0

        return LiveVisionMetrics(
            dominantColorName = if (avgLuma < 18f) "Too Dark (need IR/dim light)" else "Eye Band Active",
            avgR = avgR,
            avgG = avgG,
            avgB = avgB,
            motionPercent = ((motionSum / (cols * rows)) * 2f).coerceIn(0f, 100f),
            areaPercent = ((active * 100f) / (cols * rows)).coerceIn(0f, 100f),
            shapeLabel = if (remBurst) "Lateral Burst" else "Calm / Still",
            hasTrackingLock = avgLuma >= 18f,
            remBurstEnergy = normLateral,
            remLateralBurstDetected = remBurst,
            remBurstCount = remBurstCount
        )
    }
}
