package com.superiptv.app.data

import android.content.Context

/** App preferences. Small, synchronous and cheap: all values are read from one SharedPreferences. */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("super_iptv_prefs", Context.MODE_PRIVATE)

    var activeProviderId: Long
        get() = sp.getLong("active_provider", 0L)
        set(v) = sp.edit().putLong("active_provider", v).apply()

    /** saver / balanced / large */
    var bufferProfile: String
        get() = sp.getString("buffer_profile", BALANCED) ?: BALANCED
        set(v) = sp.edit().putString("buffer_profile", v).apply()

    var userAgent: String
        get() = sp.getString("user_agent", DEFAULT_UA) ?: DEFAULT_UA
        set(v) = sp.edit().putString("user_agent", v.trim().ifEmpty { DEFAULT_UA }).apply()

    var autoEpg: Boolean
        get() = sp.getBoolean("auto_epg", true)
        set(v) = sp.edit().putBoolean("auto_epg", v).apply()

    var autoRefreshOnOpen: Boolean
        get() = sp.getBoolean("auto_refresh_open", true)
        set(v) = sp.edit().putBoolean("auto_refresh_open", v).apply()

    var resumeLastChannel: Boolean
        get() = sp.getBoolean("resume_last", true)
        set(v) = sp.edit().putBoolean("resume_last", v).apply()

    var pipEnabled: Boolean
        get() = sp.getBoolean("pip_enabled", true)
        set(v) = sp.edit().putBoolean("pip_enabled", v).apply()

    var showChannelNumbers: Boolean
        get() = sp.getBoolean("show_numbers", true)
        set(v) = sp.edit().putBoolean("show_numbers", v).apply()

    /** 0 = fit, 1 = zoom (fill without stretching), 2 = stretch (fill). */
    var aspectMode: Int
        get() = sp.getInt("aspect_mode", 0).coerceIn(0, 2)
        set(v) = sp.edit().putInt("aspect_mode", v.coerceIn(0, 2)).apply()

    var pendingOpenLive: Boolean
        get() = sp.getBoolean("pending_open_live", false)
        set(v) = sp.edit().putBoolean("pending_open_live", v).apply()

    fun lastChannel(providerId: Long): Long = sp.getLong("last_channel_$providerId", 0L)

    fun setLastChannel(providerId: Long, mediaId: Long) {
        sp.edit().putLong("last_channel_$providerId", mediaId).apply()
    }

    companion object {
        const val SAVER = "saver"
        const val BALANCED = "balanced"
        const val LARGE = "large"
        const val DEFAULT_UA = "SuperIPTV/1.0 (Android)"
    }
}
