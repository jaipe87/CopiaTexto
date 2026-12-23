package com.copiatexto.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build

class CopiaTextoApp : Application() {

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return

            val serviceChannel = NotificationChannel(
                CHANNEL_CAPTURE_SERVICE,
                getString(R.string.notif_channel_capture_service),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }

            val resultChannel = NotificationChannel(
                CHANNEL_CAPTURE_RESULT,
                getString(R.string.notif_channel_capture_result),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                setShowBadge(true)
            }

            manager.createNotificationChannel(serviceChannel)
            manager.createNotificationChannel(resultChannel)
        }
    }

    companion object {
        const val CHANNEL_CAPTURE_SERVICE = "capture_service_channel"
        const val CHANNEL_CAPTURE_RESULT = "capture_result_channel"
    }
}
