package com.vani.offlineassistant.automation

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.telephony.SmsManager
import android.view.accessibility.AccessibilityManager
import androidx.core.content.ContextCompat
import com.vani.offlineassistant.data.PreferencesStore
import com.vani.offlineassistant.engine.FuzzyMatcher
import com.vani.offlineassistant.engine.VolumeDirection
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DeviceActionExecutor(
    private val context: Context,
    private val prefs: PreferencesStore
) {

    fun isWhatsAppAccessibilityEnabled(): Boolean {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return false
        val enabledServices = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        return enabledServices.any {
            it.resolveInfo.serviceInfo.packageName == context.packageName &&
                it.resolveInfo.serviceInfo.name.contains("WhatsAppBotService")
        }
    }

    fun getPreferredWhatsAppPackage(): String {
        val business = "com.whatsapp.w4b"
        val standard = "com.whatsapp"
        return if (prefs.useWhatsAppBusiness && isPackageInstalled(business)) {
            business
        } else if (isPackageInstalled(standard)) {
            standard
        } else if (isPackageInstalled(business)) {
            business
        } else {
            standard
        }
    }

    fun isPackageInstalled(pkg: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(pkg, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun placeDirectCall(phone: String): Boolean {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return false

        val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$phone")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return true
    }

    /**
     * Returns null on success, or an actionable error message if WhatsApp or Accessibility isn't ready.
     */
    fun sendWhatsAppAutomated(displayName: String, phone: String?, message: String): String? {
        val pkg = getPreferredWhatsAppPackage()
        if (!isPackageInstalled(pkg)) {
            return "Is phone mein WhatsApp install nahi hai."
        }
        if (!isWhatsAppAccessibilityEnabled()) {
            return "Auto-Send aur Auto-Close ke liye Setup tab mein 'WhatsApp Automation' Accessibility Service on karein."
        }

        return try {
            if (!phone.isNullOrBlank()) {
                WhatsAppTaskQueue.enqueueDirectPhone(
                    context = context,
                    phoneWithCountryCode = phone,
                    message = message,
                    packageName = pkg,
                    returnHome = prefs.returnHomeAfterWhatsApp
                )
            } else {
                val ok = WhatsAppTaskQueue.enqueueSearchAndSend(
                    context = context,
                    chatOrGroupName = displayName,
                    message = message,
                    packageName = pkg,
                    returnHome = prefs.returnHomeAfterWhatsApp
                )
                if (!ok) return "WhatsApp launch nahi ho saka."
            }
            null
        } catch (e: Exception) {
            WhatsAppTaskQueue.reset()
            "WhatsApp automation shuru karne mein error aaya: ${e.message}"
        }
    }

    fun sendOfflineSms(phoneNumbers: List<String>, message: String): Int {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted || phoneNumbers.isEmpty() || message.isBlank()) return 0

        val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        } ?: return 0

        var sent = 0
        for (number in phoneNumbers.distinct()) {
            try {
                val parts = smsManager.divideMessage(message)
                if (parts.size > 1) {
                    smsManager.sendMultipartTextMessage(number, null, parts, null, null)
                } else {
                    smsManager.sendTextMessage(number, null, message, null, null)
                }
                sent++
            } catch (_: Exception) {
            }
        }
        return sent
    }

    fun setTorch(enable: Boolean): Boolean {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return false
            cm.setTorchMode(cameraId, enable)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun adjustVolume(direction: VolumeDirection): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return when (direction) {
            VolumeDirection.UP -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                "Volume badha diya hai."
            }
            VolumeDirection.DOWN -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                "Volume kam kar diya hai."
            }
            VolumeDirection.MUTE -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                "Audio mute kar diya hai."
            }
            VolumeDirection.MAX -> {
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, max, AudioManager.FLAG_SHOW_UI)
                "Volume full kar diya hai."
            }
        }
    }

    fun openInstalledApp(spokenAppName: String): String? {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(mainIntent, 0)
        val best = apps
            .map { resolveInfo ->
                val label = resolveInfo.loadLabel(pm).toString()
                val score = FuzzyMatcher.similarityScore(spokenAppName, label)
                Triple(label, resolveInfo.activityInfo.packageName, score)
            }
            .filter { it.third >= 0.55f }
            .maxByOrNull { it.third } ?: return null

        val launch = pm.getLaunchIntentForPackage(best.second) ?: return null
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)
        return best.first
    }

    fun getTimeAndDateSpeech(): String {
        val now = Date()
        val timeFmt = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(now)
        val dateFmt = SimpleDateFormat("EEEE, dd MMMM", Locale.getDefault()).format(now)
        return "Abhi $timeFmt baje hain, aur aaj $dateFmt hai."
    }

    fun getBatterySpeech(): String {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = status?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = status?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        return if (pct >= 0) "Phone ki battery $pct percent hai." else "Battery level check nahi ho paaya."
    }
}
