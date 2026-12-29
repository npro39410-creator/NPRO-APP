package com.npro.youtubedownloader.data

import android.content.Context

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("npro_yt_settings", Context.MODE_PRIVATE)

    var quality: String
        get() = prefs.getString("quality", "best") ?: "best"
        set(v) = prefs.edit().putString("quality", v).apply()

    var format: String
        get() = prefs.getString("format", "mp4") ?: "mp4"
        set(v) = prefs.edit().putString("format", v).apply()

    var notifications: Boolean
        get() = prefs.getBoolean("notifications", true)
        set(v) = prefs.edit().putBoolean("notifications", v).apply()

    /** neon / gold / purple */
    var updateRepo: String
        get() = prefs.getString("update_repo", "npro39410-creator/NPRO-APP") ?: ""
        set(value) { prefs.edit().putString("update_repo", value).apply() }

    var lastUpdateCheck: Long
        get() = prefs.getLong("last_update_check", 0L)
        set(value) { prefs.edit().putLong("last_update_check", value).apply() }

    var themeMode: String
        get() = prefs.getString("themeMode", "dark") ?: "dark"
        set(v) = prefs.edit().putString("themeMode", v).apply()

    var playerSpeed: String
        get() = prefs.getString("playerSpeed", "1") ?: "1"
        set(v) = prefs.edit().putString("playerSpeed", v).apply()

    var theme: String
        get() = prefs.getString("theme", "neon") ?: "neon"
        set(v) = prefs.edit().putString("theme", v).apply()
}
