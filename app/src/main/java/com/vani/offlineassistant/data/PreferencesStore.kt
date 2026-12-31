package com.vani.offlineassistant.data

import android.content.Context

class PreferencesStore(context: Context) {

    private val prefs = context.getSharedPreferences("vani_settings", Context.MODE_PRIVATE)

    var autoConfirmExact: Boolean
        get() = prefs.getBoolean("auto_confirm_exact", false)
        set(value) = prefs.edit().putBoolean("auto_confirm_exact", value).apply()

    var returnHomeAfterWhatsApp: Boolean
        get() = prefs.getBoolean("return_home_after_wa", true)
        set(value) = prefs.edit().putBoolean("return_home_after_wa", value).apply()

    var useWhatsAppBusiness: Boolean
        get() = prefs.getBoolean("use_wa_business", false)
        set(value) = prefs.edit().putBoolean("use_wa_business", value).apply()

    var speakReplies: Boolean
        get() = prefs.getBoolean("speak_replies", true)
        set(value) = prefs.edit().putBoolean("speak_replies", value).apply()

    /** 0 = Follow System, 1 = Paper Light, 2 = Charcoal Dark */
    var themeMode: Int
        get() = prefs.getInt("theme_mode", 1)
        set(value) = prefs.edit().putInt("theme_mode", value).apply()
}
