package dev.zophop.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

class AndroidSettingsStorage(
    context: Context,
    prefsName: String,
) : SettingsStorage {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    override fun getString(
        key: String,
        default: String,
    ): String = prefs.getString(key, default) ?: default

    override fun putString(
        key: String,
        value: String,
    ) {
        prefs.edit { putString(key, value) }
    }

    override fun getInt(
        key: String,
        default: Int,
    ): Int = prefs.getInt(key, default)

    override fun putInt(
        key: String,
        value: Int,
    ) {
        prefs.edit { putInt(key, value) }
    }

    override fun getBoolean(
        key: String,
        default: Boolean,
    ): Boolean = prefs.getBoolean(key, default)

    override fun putBoolean(
        key: String,
        value: Boolean,
    ) {
        prefs.edit { putBoolean(key, value) }
    }

    override fun remove(key: String) {
        prefs.edit { remove(key) }
    }
}
