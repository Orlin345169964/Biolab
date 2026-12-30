package com.example.sensors

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object BioSenseServiceState {
    private val _isRunningInBackground = MutableStateFlow(false)
    val isRunningInBackground: StateFlow<Boolean> = _isRunningInBackground.asStateFlow()

    private val _lastLowResScreenshot = MutableStateFlow<Bitmap?>(null)
    val lastLowResScreenshot: StateFlow<Bitmap?> = _lastLowResScreenshot.asStateFlow()

    private val _lastStatusMessage = MutableStateFlow<String?>(null)
    val lastStatusMessage: StateFlow<String?> = _lastStatusMessage.asStateFlow()

    fun setRunning(running: Boolean) {
        _isRunningInBackground.value = running
    }

    fun publishScreenshot(bitmap: Bitmap?) {
        _lastLowResScreenshot.value = bitmap
    }

    fun setStatus(message: String?) {
        _lastStatusMessage.value = message
    }
}

class BioSenseForegroundService : Service() {

    private var activeProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                teardownCapture()
                BioSenseServiceState.setRunning(false)
                BioSenseServiceState.setStatus("Background monitor stopped")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_CAPTURE_SCREEN -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                @Suppress("DEPRECATION")
                val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    BioSenseServiceState.setStatus("Screen capture permission denied")
                    if (!BioSenseServiceState.isRunningInBackground.value) stopSelf()
                    return START_NOT_STICKY
                }
                val notif = buildNotification("Capturing one low-res screen snapshot…")
                val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                } else 0
                try {
                    ServiceCompat.startForeground(this, NOTIFICATION_ID, notif, fgType)
                    captureLowResOnce(resultCode, resultData)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to start mediaProjection foreground service", e)
                    BioSenseServiceState.setStatus("Screen capture failed: ${e.localizedMessage}")
                    if (!BioSenseServiceState.isRunningInBackground.value) stopSelf()
                }
            }

            ACTION_START_MONITOR, null -> {
                val hasMic = ContextCompat.checkSelfPermission(
                    this,
                    android.Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                val notif = buildNotification(
                    if (hasMic) "Active: Motion, Proximity & Mic envelope"
                    else "Active: Motion, Proximity & Light sensors"
                )
                val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    if (hasMic) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    } else {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    }
                } else 0
                try {
                    ServiceCompat.startForeground(this, NOTIFICATION_ID, notif, fgType)
                    BioSenseServiceState.setRunning(true)
                    BioSenseServiceState.setStatus("Background monitor running")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to start monitor foreground service", e)
                    BioSenseServiceState.setRunning(false)
                    BioSenseServiceState.setStatus("Background service error: ${e.localizedMessage}")
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun captureLowResOnce(resultCode: Int, data: Intent) {
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        val projection = mgr?.getMediaProjection(resultCode, data)
        if (projection == null) {
            BioSenseServiceState.setStatus("MediaProjection unavailable on this device")
            finishCaptureOnly()
            return
        }
        activeProjection = projection

        val metrics = resources.displayMetrics
        val fullW = metrics.widthPixels.coerceAtLeast(320)
        val fullH = metrics.heightPixels.coerceAtLeast(480)
        // Intentionally low-resolution snapshot (max 360px wide) to minimize data/memory
        val targetW = 360
        val targetH = ((fullH.toFloat() / fullW.toFloat()) * targetW).toInt().coerceAtLeast(240)
        val dpi = metrics.densityDpi

        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                teardownCapture()
            }
        }
        projection.registerCallback(callback, mainHandler)

        val reader = ImageReader.newInstance(targetW, targetH, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        var captured = false

        reader.setOnImageAvailableListener({ r ->
            if (captured) return@setOnImageAvailableListener
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val plane = image.planes.firstOrNull() ?: return@setOnImageAvailableListener
                val buf = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * targetW
                val paddedW = targetW + rowPadding / pixelStride
                val raw = Bitmap.createBitmap(paddedW, targetH, Bitmap.Config.ARGB_8888)
                raw.copyPixelsFromBuffer(buf)
                val cropped = Bitmap.createBitmap(raw, 0, 0, targetW, targetH)
                if (cropped != raw) raw.recycle()
                captured = true
                BioSenseServiceState.publishScreenshot(cropped)
                BioSenseServiceState.setStatus("Captured low-res ${targetW}×${targetH} snapshot")
            } catch (e: Exception) {
                Log.e(TAG, "Screenshot conversion failed", e)
                BioSenseServiceState.setStatus("Screenshot failed: ${e.localizedMessage}")
            } finally {
                image.close()
                finishCaptureOnly()
            }
        }, mainHandler)

        virtualDisplay = projection.createVirtualDisplay(
            "BioSenseLowResShot",
            targetW,
            targetH,
            dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            mainHandler
        )

        // Safety timeout so service doesn't linger if no frame arrives
        mainHandler.postDelayed({
            if (!captured) {
                BioSenseServiceState.setStatus("Timed out waiting for screen frame")
                finishCaptureOnly()
            }
        }, 3_500L)
    }

    private fun finishCaptureOnly() {
        teardownCapture()
        if (!BioSenseServiceState.isRunningInBackground.value) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(NOTIFICATION_ID, buildNotification("Background monitor running"))
        }
    }

    private fun teardownCapture() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { activeProjection?.stop() }
        activeProjection = null
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "BioSense Lab Monitor",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Visible status notification while sensors monitor in the background"
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, BioSenseForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("BioSense Lab")
            .setContentText(contentText)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopIntent)
            .build()
    }

    override fun onDestroy() {
        teardownCapture()
        BioSenseServiceState.setRunning(false)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "BioSenseFgs"
        private const val CHANNEL_ID = "biosense_monitor_channel"
        private const val NOTIFICATION_ID = 4201
        const val ACTION_START_MONITOR = "com.example.action.START_MONITOR"
        const val ACTION_CAPTURE_SCREEN = "com.example.action.CAPTURE_SCREEN"
        const val ACTION_STOP = "com.example.action.STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        fun startMonitor(context: Context) {
            val intent = Intent(context, BioSenseForegroundService::class.java).apply {
                action = ACTION_START_MONITOR
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopMonitor(context: Context) {
            val intent = Intent(context, BioSenseForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun captureLowResScreen(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, BioSenseForegroundService::class.java).apply {
                action = ACTION_CAPTURE_SCREEN
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
