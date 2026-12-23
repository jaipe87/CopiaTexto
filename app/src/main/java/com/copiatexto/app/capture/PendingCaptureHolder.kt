package com.copiatexto.app.capture

import android.graphics.Bitmap
import android.os.SystemClock

/**
 * In-memory holder for a single screenshot captured via MediaProjection.
 * - Never writes the screenshot to disk or Gallery.
 * - Automatically expires after 2 minutes if not opened.
 * - Explicitly discarded when the user closes the viewer.
 */
object PendingCaptureHolder {

    private const val TTL_MS = 2 * 60 * 1000L // 2 minutes

    private var bitmap: Bitmap? = null
    private var capturedAtElapsedMs: Long = 0L

    @Synchronized
    fun store(capturedBitmap: Bitmap) {
        discardInternal()
        bitmap = capturedBitmap
        capturedAtElapsedMs = SystemClock.elapsedRealtime()
    }

    @Synchronized
    fun peekIfFresh(): Bitmap? {
        val current = bitmap ?: return null
        if (current.isRecycled) {
            bitmap = null
            return null
        }
        val age = SystemClock.elapsedRealtime() - capturedAtElapsedMs
        if (age > TTL_MS) {
            discardInternal()
            return null
        }
        return current
    }

    @Synchronized
    fun consumeIfFresh(): Bitmap? {
        val current = peekIfFresh() ?: return null
        bitmap = null
        capturedAtElapsedMs = 0L
        return current
    }

    @Synchronized
    fun discard() {
        discardInternal()
    }

    private fun discardInternal() {
        bitmap?.let {
            if (!it.isRecycled) {
                it.recycle()
            }
        }
        bitmap = null
        capturedAtElapsedMs = 0L
    }
}
