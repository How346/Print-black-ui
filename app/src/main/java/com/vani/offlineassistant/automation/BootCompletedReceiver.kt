package com.vani.offlineassistant.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vani.offlineassistant.data.VaniDatabaseHelper

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) {
            val db = VaniDatabaseHelper(context)
            val scheduler = ReminderScheduler(context)
            db.getPendingFutureReminders().forEach { reminder ->
                scheduler.schedule(reminder)
            }
        }
    }
}
