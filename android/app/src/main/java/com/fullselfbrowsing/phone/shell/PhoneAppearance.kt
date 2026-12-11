package com.fullselfbrowsing.phone.shell

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

internal data class PhoneAppearance(
    val theme: String = "System",
    val bottom: Boolean = false,
    val highlights: Boolean = true,
    val ripples: Boolean = true,
    val recording: Boolean = true,
) {
    fun save(context: Context) {
        prefs(context).edit().putString("theme", theme).putBoolean("bottom", bottom)
            .putBoolean("highlights", highlights).putBoolean("ripples", ripples)
            .putBoolean("recording", recording).apply()
    }

    companion object {
        fun prefs(context: Context): SharedPreferences = context.getSharedPreferences("phone-appearance", Context.MODE_PRIVATE)
        fun read(context: Context) = with(prefs(context)) {
            PhoneAppearance(getString("theme", "System") ?: "System", getBoolean("bottom", false),
                getBoolean("highlights", true), getBoolean("ripples", true), getBoolean("recording", true))
        }
    }
}

@Composable
internal fun appearance(): PhoneAppearance {
    val context = LocalContext.current
    var value by remember { mutableStateOf(PhoneAppearance.read(context)) }
    DisposableEffect(context) {
        val prefs = PhoneAppearance.prefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> value = PhoneAppearance.read(context) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return value
}
