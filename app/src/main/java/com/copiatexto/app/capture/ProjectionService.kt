package com.copiatexto.app.capture

import android.Manifest
import android.app.Activity
import android.app.Notification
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
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.copiatexto.app.CopiaTextoApp
import com.copiatexto.app.MainActivity
import com.copiatexto.app.R
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground service (`mediaProjection`) that captures exactly ONE useful frame,
 * stores it in [PendingCaptureHolder], tears down every projection resource immediately,
 * and posts a notification with an explicit "Seleccionar texto" action.
 *
 * Strictly follows Android 14+ MediaProjection lifecycle rules:
 * 1. Start foreground service + publish notification BEFORE getMediaProjection().
 * 2. Register MediaProjection.Callback BEFORE createVirtualDisplay().
 * 3. Enforce a 5-second timeout; discard transition frames.
 * 4. Idempotent cleanup on success, timeout, error, lock, or revocation.
 */
class ProjectionService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val cleanupDone = AtomicBoolean(false)
    private val frameCaptured = AtomicBoolean(false)

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var receivedFrames = 0
    private var latestCandidateBitmap: Bitmap? = null
    private var lastCapturedWidth = 0
    private var lastCapturedHeight = 0
    private var lastCapturedDensity = 0

    /**
     * Finalizes capture using the latest valid frame if the shared app is static
     * (Android 14+ "Compartir una app" often emits only a single frame when the UI isn't animating).
     */
    private val finalizeCandidateRunnable = Runnable {
        if (frameCaptured.get() || cleanupDone.get()) return@Runnable
        val candidate = latestCandidateBitmap ?: return@Runnable
        latestCandidateBitmap = null
        if (frameCaptured.compareAndSet(false, true)) {
            PendingCaptureHolder.store(candidate)
            postResultNotification()
            cleanupAndStop()
        } else if (!candidate.isRecycled) {
            candidate.recycle()
        }
    }

    private val timeoutRunnable = Runnable {
        if (!frameCaptured.get()) {
            val candidate = latestCandidateBitmap
            if (candidate != null && !candidate.isRecycled && frameCaptured.compareAndSet(false, true)) {
                latestCandidateBitmap = null
                PendingCaptureHolder.store(candidate)
                postResultNotification()
            } else {
                postErrorNotification()
            }
            cleanupAndStop()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_START_CAPTURE) {
            cleanupAndStop()
            return START_NOT_STICKY
        }

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            cleanupAndStop()
            return START_NOT_STICKY
        }

        // Step 1: Promote to foreground service with mediaProjection type BEFORE getMediaProjection
        val serviceNotification = buildServiceNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID_SERVICE,
                serviceNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID_SERVICE, serviceNotification)
        }

        // Step 2: Obtain projection token (single-use) after a brief delay so consent sheet dismisses
        mainHandler.postDelayed({
            startCaptureSession(resultCode, resultData)
        }, CONSENT_DISMISS_DELAY_MS)

        return START_NOT_STICKY
    }

    private fun startCaptureSession(resultCode: Int, resultData: Intent) {
        if (cleanupDone.get()) return
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
                ?: throw IllegalStateException("MediaProjectionManager unavailable")

            val projection = manager.getMediaProjection(resultCode, resultData)
                ?: throw IllegalStateException("MediaProjection token rejected")
            mediaProjection = projection

            // Step 3: Register callback BEFORE creating VirtualDisplay
            projection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    cleanupAndStop()
                }

                override fun onCapturedContentResize(width: Int, height: Int) {
                    if (cleanupDone.get() || frameCaptured.get()) return
                    if (width > 0 && height > 0 &&
                        (width != lastCapturedWidth || height != lastCapturedHeight)
                    ) {
                        recreateImageReader(width, height)
                    }
                }
            }, mainHandler)

            val (width, height, density) = readDisplaySizeAndDensity()
            lastCapturedWidth = width
            lastCapturedHeight = height
            lastCapturedDensity = density

            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            imageReader = reader

            reader.setOnImageAvailableListener({ ir ->
                handleImageAvailable(ir)
            }, mainHandler)

            virtualDisplay = projection.createVirtualDisplay(
                "CopiaTextoCapture",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                mainHandler
            )

            // 8-second hard timeout so the service never hangs
            mainHandler.postDelayed(timeoutRunnable, CAPTURE_TIMEOUT_MS)
        } catch (_: Exception) {
            postErrorNotification()
            cleanupAndStop()
        }
    }

    private fun recreateImageReader(width: Int, height: Int) {
        try {
            val vd = virtualDisplay ?: return
            val oldReader = imageReader
            val newReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            newReader.setOnImageAvailableListener({ ir ->
                handleImageAvailable(ir)
            }, mainHandler)
            vd.resize(width, height, lastCapturedDensity.coerceAtLeast(1))
            vd.surface = newReader.surface
            imageReader = newReader
            lastCapturedWidth = width
            lastCapturedHeight = height
            oldReader?.setOnImageAvailableListener(null, null)
            oldReader?.close()
        } catch (_: Exception) {
            // Keep existing reader if resize fails on a specific device ROM
        }
    }

    private fun handleImageAvailable(reader: ImageReader) {
        if (frameCaptured.get() || cleanupDone.get()) return

        val image: Image = try {
            reader.acquireLatestImage()
        } catch (_: Exception) {
            null
        } ?: return

        try {
            val bitmap = imageToBitmap(image) ?: return
            receivedFrames++

            // Replace any earlier candidate (discarding transition frames when newer ones arrive)
            latestCandidateBitmap?.let { prev ->
                if (prev !== bitmap && !prev.isRecycled) {
                    prev.recycle()
                }
            }
            latestCandidateBitmap = bitmap

            if (receivedFrames >= IMMEDIATE_FINALIZE_FRAME_COUNT) {
                // Got a clean post-transition frame — finalize right away
                mainHandler.removeCallbacks(finalizeCandidateRunnable)
                if (frameCaptured.compareAndSet(false, true)) {
                    latestCandidateBitmap = null
                    PendingCaptureHolder.store(bitmap)
                    postResultNotification()
                    cleanupAndStop()
                }
            } else {
                // Wait briefly in case a newer frame arrives (full-screen dialog fade);
                // if sharing a static single app, finalize with this frame after 450ms.
                mainHandler.removeCallbacks(finalizeCandidateRunnable)
                mainHandler.postDelayed(finalizeCandidateRunnable, STATIC_FRAME_FINALIZE_DELAY_MS)
            }
        } finally {
            image.close()
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        return try {
            val plane = image.planes.firstOrNull() ?: return null
            val buffer = plane.buffer
            buffer.rewind()
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            if (pixelStride <= 0 || rowStride <= 0) return null
            val rowPadding = (rowStride - pixelStride * image.width).coerceAtLeast(0)

            val tempWidth = image.width + rowPadding / pixelStride
            val tempBitmap = Bitmap.createBitmap(tempWidth, image.height, Bitmap.Config.ARGB_8888)
            tempBitmap.copyPixelsFromBuffer(buffer)

            if (tempWidth != image.width) {
                val cropped = Bitmap.createBitmap(tempBitmap, 0, 0, image.width, image.height)
                tempBitmap.recycle()
                cropped
            } else {
                tempBitmap
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readDisplaySizeAndDensity(): Triple<Int, Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            val metrics = resources.displayMetrics
            Triple(
                bounds.width().coerceAtLeast(1),
                bounds.height().coerceAtLeast(1),
                metrics.densityDpi
            )
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            Triple(
                metrics.widthPixels.coerceAtLeast(1),
                metrics.heightPixels.coerceAtLeast(1),
                metrics.densityDpi
            )
        }
    }

    private fun buildServiceNotification(): Notification {
        return NotificationCompat.Builder(this, CopiaTextoApp.CHANNEL_CAPTURE_SERVICE)
            .setSmallIcon(R.drawable.ic_tile_capture)
            .setContentTitle(getString(R.string.notif_service_title))
            .setContentText(getString(R.string.notif_service_text))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun postResultNotification() {
        if (!canPostNotifications()) return
        val openIntent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_OPEN_PENDING_CAPTURE
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_CODE_OPEN_RESULT,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CopiaTextoApp.CHANNEL_CAPTURE_RESULT)
            .setSmallIcon(R.drawable.ic_tile_capture)
            .setContentTitle(getString(R.string.notif_result_title))
            .setContentText(getString(R.string.notif_result_text))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .addAction(
                R.drawable.ic_tile_capture,
                getString(R.string.notif_action_select),
                pendingIntent
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID_RESULT, notification)
    }

    private fun postErrorNotification() {
        if (!canPostNotifications()) return
        val notification = NotificationCompat.Builder(this, CopiaTextoApp.CHANNEL_CAPTURE_RESULT)
            .setSmallIcon(R.drawable.ic_tile_capture)
            .setContentTitle(getString(R.string.notif_error_title))
            .setContentText(getString(R.string.notif_error_text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        val nm = getSystemService(NotificationManager::class.java)
        nm?.notify(NOTIFICATION_ID_RESULT, notification)
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun cleanupAndStop() {
        if (!cleanupDone.compareAndSet(false, true)) return
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.removeCallbacks(finalizeCandidateRunnable)

        latestCandidateBitmap?.let {
            if (!it.isRecycled) {
                it.recycle()
            }
        }
        latestCandidateBitmap = null

        try {
            imageReader?.setOnImageAvailableListener(null, null)
        } catch (_: Exception) {
        }
        try {
            virtualDisplay?.release()
        } catch (_: Exception) {
        }
        virtualDisplay = null

        try {
            imageReader?.close()
        } catch (_: Exception) {
        }
        imageReader = null

        try {
            mediaProjection?.stop()
        } catch (_: Exception) {
        }
        mediaProjection = null

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        cleanupAndStop()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_CAPTURE = "com.copiatexto.app.action.START_CAPTURE"
        const val ACTION_OPEN_PENDING_CAPTURE = "com.copiatexto.app.action.OPEN_PENDING_CAPTURE"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private const val NOTIFICATION_ID_SERVICE = 1001
        private const val NOTIFICATION_ID_RESULT = 1002
        private const val REQUEST_CODE_OPEN_RESULT = 402
        private const val CONSENT_DISMISS_DELAY_MS = 280L
        private const val STATIC_FRAME_FINALIZE_DELAY_MS = 450L
        private const val CAPTURE_TIMEOUT_MS = 8000L
        private const val IMMEDIATE_FINALIZE_FRAME_COUNT = 2
    }
}
