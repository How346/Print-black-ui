package com.vani.offlineassistant.automation

import android.content.Context
import android.content.Intent
import android.net.Uri

object WhatsAppTaskQueue {

    enum class Step {
        IDLE,
        OPEN_SEARCH,
        TYPE_TARGET,
        PICK_CHAT,
        TYPE_MESSAGE,
        CLICK_SEND,
        CLOSING
    }

    @Volatile var step: Step = Step.IDLE
    @Volatile var targetName: String = ""
    @Volatile var messageText: String = ""
    @Volatile var targetPackage: String = "com.whatsapp"
    @Volatile var returnHomeAfterSend: Boolean = true
    @Volatile var startedAtMillis: Long = 0L

    fun enqueueDirectPhone(
        context: Context,
        phoneWithCountryCode: String,
        message: String,
        packageName: String,
        returnHome: Boolean
    ) {
        targetName = ""
        messageText = message
        targetPackage = packageName
        returnHomeAfterSend = returnHome
        step = Step.CLICK_SEND
        startedAtMillis = System.currentTimeMillis()

        val uri = Uri.parse("whatsapp://send?phone=$phoneWithCountryCode&text=${Uri.encode(message)}")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        context.startActivity(intent)
    }

    fun enqueueSearchAndSend(
        context: Context,
        chatOrGroupName: String,
        message: String,
        packageName: String,
        returnHome: Boolean
    ): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        targetName = chatOrGroupName
        messageText = message
        targetPackage = packageName
        returnHomeAfterSend = returnHome
        step = Step.OPEN_SEARCH
        startedAtMillis = System.currentTimeMillis()

        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        context.startActivity(launchIntent)
        return true
    }

    fun isTimedOut(timeoutMs: Long = 16_000L): Boolean {
        return step != Step.IDLE && (System.currentTimeMillis() - startedAtMillis) > timeoutMs
    }

    fun reset() {
        step = Step.IDLE
        targetName = ""
        messageText = ""
        startedAtMillis = 0L
    }
}
