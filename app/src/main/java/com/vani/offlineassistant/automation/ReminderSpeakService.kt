package com.vani.offlineassistant.automation

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.vani.offlineassistant.R
import com.vani.offlineassistant.VaniApp
import com.vani.offlineassistant.voice.OfflineTtsManager

class ReminderSpeakService : Service() {

    private var tts: OfflineTtsManager? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra(ReminderScheduler.EXTRA_REMINDER_TITLE) ?: "Scheduled reminder"

        val notif = NotificationCompat.Builder(this, VaniApp.CHANNEL_BACKGROUND)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Vani Reminder")
            .setContentText(title)
            .setSilent(true)
            .build()

        startForeground(7001, notif)

        tts = OfflineTtsManager(this)
        // Wait briefly for offline TTS engine initialization, then speak twice clearly
        handler.postDelayed({
            tts?.speak("Reminder: $title") {
                handler.postDelayed({ stopSelf() }, 600L)
            }
        }, 900L)

        // Safety auto-stop
        handler.postDelayed({ stopSelf() }, 12_000L)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
