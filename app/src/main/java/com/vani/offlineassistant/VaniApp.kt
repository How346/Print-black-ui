package com.vani.offlineassistant

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build

class VaniApp : Application() {

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)

            val reminderChannel = NotificationChannel(
                CHANNEL_REMINDERS,
                "Voice Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Scheduled offline reminders spoken aloud by Vani"
                enableVibration(true)
            }

            val serviceChannel = NotificationChannel(
                CHANNEL_BACKGROUND,
                "Vani Active Alerts",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Brief audio playback status for spoken reminders"
            }

            nm.createNotificationChannel(reminderChannel)
            nm.createNotificationChannel(serviceChannel)
        }
    }

    companion object {
        const val CHANNEL_REMINDERS = "vani_reminders_high"
        const val CHANNEL_BACKGROUND = "vani_speech_service"
    }
}
