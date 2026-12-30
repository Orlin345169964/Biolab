package com.example.sensors

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Vibrator
import android.os.VibratorManager
import com.example.data.DeviceCapability
import com.example.data.SensorAvailability
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.sqrt

data class HardwareSensorSnapshot(
    val proximityCm: Float? = null,
    val proximityIsNear: Boolean = false,
    val proximityMaxRangeCm: Float = 5f,
    val lightLux: Float? = null,
    val pressureHpa: Float? = null,
    val motionDeltaMs2: Float? = null,
    val gyroMagRadS: Float? = null,
    val motionBreathRpm: Int? = null,
    val chestWaveValue: Float = 0f,
    val stillnessScore: Float? = null,
    val lastChestBreathTimeMs: Long = 0L,
    val accelEventCount: Long = 0L,
    val timestampMs: Long = 0L
)

class HardwareSensorEngine(private val context: Context) : SensorEventListener {
    private val sensorManager: SensorManager? =
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val accelerometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroscope: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val proximity: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val light: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)
    private val pressure: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_PRESSURE)

    private val _snapshot = MutableStateFlow(
        HardwareSensorSnapshot(proximityMaxRangeCm = proximity?.maximumRange ?: 5f)
    )
    val snapshot: StateFlow<HardwareSensorSnapshot> = _snapshot.asStateFlow()

    private var isListening = false

    // Gravity filter, stillness estimator, and zero-crossing + crest chest-motion breathing detector
    private var gravityMag = SensorManager.GRAVITY_EARTH
    private var smoothedAccelZ = 0f
    private var slowBaselineZ = 0f
    private var prevWave = 0f
    private var smoothedDelta = 0f
    private var lastZeroCrossUpMs = 0L
    private var lastBreathDetectedMs = 0L
    private val breathIntervalsMs = ArrayDeque<Long>()

    fun start() {
        if (isListening || sensorManager == null) return
        val delay = SensorManager.SENSOR_DELAY_GAME
        accelerometer?.let { sensorManager.registerListener(this, it, delay) }
        gyroscope?.let { sensorManager.registerListener(this, it, delay) }
        proximity?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        light?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        pressure?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        isListening = true
    }

    fun stop() {
        if (!isListening || sensorManager == null) return
        sensorManager.unregisterListener(this)
        isListening = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        val now = System.currentTimeMillis()
        val current = _snapshot.value

        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val mag = sqrt(x * x + y * y + z * z)
                gravityMag = gravityMag * 0.9f + mag * 0.1f
                val delta = abs(mag - gravityMag)
                smoothedDelta = smoothedDelta * 0.92f + delta * 0.08f
                val stillness = (1f - (smoothedDelta / 1.4f)).coerceIn(0f, 1f)

                // Low-pass filter Z axis to isolate chest/abdomen breathing oscillation
                smoothedAccelZ = smoothedAccelZ * 0.86f + z * 0.14f
                slowBaselineZ = slowBaselineZ * 0.992f + smoothedAccelZ * 0.008f
                val wave = smoothedAccelZ - slowBaselineZ

                val newBreathRpm = updateChestBreathZeroCross(wave, now)

                _snapshot.value = current.copy(
                    motionDeltaMs2 = delta,
                    chestWaveValue = wave,
                    stillnessScore = stillness,
                    motionBreathRpm = newBreathRpm ?: current.motionBreathRpm,
                    lastChestBreathTimeMs = lastBreathDetectedMs,
                    accelEventCount = current.accelEventCount + 1L,
                    timestampMs = now
                )
            }

            Sensor.TYPE_GYROSCOPE -> {
                val gx = event.values[0]
                val gy = event.values[1]
                val gz = event.values[2]
                val gMag = sqrt(gx * gx + gy * gy + gz * gz)
                _snapshot.value = current.copy(
                    gyroMagRadS = gMag,
                    timestampMs = now
                )
            }

            Sensor.TYPE_PROXIMITY -> {
                val distance = event.values[0]
                val maxRange = event.sensor.maximumRange.coerceAtLeast(1f)
                val isNear = distance < maxRange && distance < 3.5f
                _snapshot.value = current.copy(
                    proximityCm = distance,
                    proximityIsNear = isNear,
                    proximityMaxRangeCm = maxRange,
                    timestampMs = now
                )
            }

            Sensor.TYPE_LIGHT -> {
                _snapshot.value = current.copy(
                    lightLux = event.values[0],
                    timestampMs = now
                )
            }

            Sensor.TYPE_PRESSURE -> {
                _snapshot.value = current.copy(
                    pressureHpa = event.values[0],
                    timestampMs = now
                )
            }
        }
    }

    private fun updateChestBreathZeroCross(wave: Float, nowMs: Long): Int? {
        val minAmp = 0.032f
        val crossedUp = prevWave <= 0f && wave > 0f && abs(wave - prevWave) > minAmp * 0.12f
        var computedRpm: Int? = null

        if (crossedUp && abs(wave) > 0.001f) {
            val interval = nowMs - lastZeroCrossUpMs
            if (interval in 1_800L..12_500L) {
                breathIntervalsMs.addLast(interval)
                while (breathIntervalsMs.size > 6) breathIntervalsMs.removeFirst()
                lastBreathDetectedMs = nowMs
                if (breathIntervalsMs.size >= 2) {
                    val avgMs = breathIntervalsMs.average()
                    computedRpm = (60_000.0 / avgMs).toInt().coerceIn(5, 36)
                }
            } else if (lastZeroCrossUpMs == 0L || interval > 12_500L) {
                lastBreathDetectedMs = nowMs
            }
            lastZeroCrossUpMs = nowMs
        } else if (lastZeroCrossUpMs > 0L && nowMs - lastZeroCrossUpMs > 18_000L) {
            breathIntervalsMs.clear()
        }
        prevWave = wave
        return computedRpm
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    fun scanCapabilities(
        hasCameraPermission: Boolean,
        hasMicPermission: Boolean,
        isMonitoring: Boolean
    ): List<DeviceCapability> {
        val pm = context.packageManager
        val hasCamera = pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        val hasFlash = pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
        val hasMic = pm.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)
        val hasBle = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
        val hasVibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
                ?.defaultVibrator?.hasVibrator() == true
        } else {
            @Suppress("DEPRECATION")
            (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.hasVibrator() == true
        }

        val cameraStatus = when {
            !hasCamera -> SensorAvailability.UNAVAILABLE
            !hasCameraPermission -> SensorAvailability.PERMISSION_NEEDED
            else -> SensorAvailability.ACTIVE
        }
        val micStatus = when {
            !hasMic -> SensorAvailability.UNAVAILABLE
            !hasMicPermission -> SensorAvailability.PERMISSION_NEEDED
            isMonitoring -> SensorAvailability.ACTIVE
            else -> SensorAvailability.AVAILABLE
        }

        fun sensorStatus(s: Sensor?): SensorAvailability = when {
            s == null -> SensorAvailability.UNAVAILABLE
            isMonitoring -> SensorAvailability.ACTIVE
            else -> SensorAvailability.AVAILABLE
        }

        val totalDeviceSensors = sensorManager?.getSensorList(Sensor.TYPE_ALL)?.size ?: 0

        return listOf(
            DeviceCapability(
                id = "camera_vision",
                name = "Camera (Vision, Finger PPG & Face rPPG)",
                category = "Optical",
                detail = if (hasFlash) "Rear R-channel PPG + flash, Front G-channel Face rPPG, & AI vision" else "Front/Rear optical analysis & AI vision",
                status = cameraStatus
            ),
            DeviceCapability(
                id = "mic_audio",
                name = "Microphone (Envelope & Pause Watch)",
                category = "Acoustic",
                detail = "16 kHz PCM converted in RAM to 1 Hz compact trace (no raw audio saved)",
                status = micStatus
            ),
            DeviceCapability(
                id = "accel",
                name = "Accelerometer (Zero-Cross Breath)",
                category = "Motion",
                detail = accelerometer?.let { "Stillness score + chest-motion zero-crossing breath estimator" } ?: "Not present on this device",
                status = sensorStatus(accelerometer)
            ),
            DeviceCapability(
                id = "proximity",
                name = "Proximity Sensor",
                category = "Environment",
                detail = proximity?.let { "${it.name} (max ${it.maximumRange} cm)" } ?: "Not present on this device",
                status = sensorStatus(proximity)
            ),
            DeviceCapability(
                id = "gyro",
                name = "Gyroscope",
                category = "Motion",
                detail = gyroscope?.name ?: "Not present on this device",
                status = sensorStatus(gyroscope)
            ),
            DeviceCapability(
                id = "light",
                name = "Ambient Light Sensor",
                category = "Environment",
                detail = light?.let { "Measures room brightness in lux (sleep/lighting context)" } ?: "Not present on this device",
                status = sensorStatus(light)
            ),
            DeviceCapability(
                id = "pressure",
                name = "Barometer",
                category = "Environment",
                detail = pressure?.let { "Measures atmospheric pressure (hPa)" } ?: "Not present on this device",
                status = sensorStatus(pressure)
            ),
            DeviceCapability(
                id = "ble_hr",
                name = "BLE Fitness Strap / Band",
                category = "External",
                detail = if (hasBle) "BLE radio present. Standard GATT HR (0x180D) works; cheap proprietary bands lock raw data" else "BLE not reported",
                status = if (hasBle) SensorAvailability.AVAILABLE else SensorAvailability.UNAVAILABLE
            ),
            DeviceCapability(
                id = "haptics",
                name = "Haptics / Audio / TTS",
                category = "Actuator",
                detail = if (hasVibrator) "Vibration + ToneGenerator + adaptive TTS cues ready" else "ToneGenerator + adaptive TTS cues ready",
                status = SensorAvailability.AVAILABLE
            ),
            DeviceCapability(
                id = "all_sensors",
                name = "Android Sensor Hub",
                category = "System",
                detail = "$totalDeviceSensors hardware & virtual sensors exposed by SensorManager",
                status = if (totalDeviceSensors > 0) SensorAvailability.AVAILABLE else SensorAvailability.UNAVAILABLE
            )
        )
    }
}
