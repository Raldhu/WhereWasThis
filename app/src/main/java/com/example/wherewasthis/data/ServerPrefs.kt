package com.example.wherewasthis.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Backend URL, editable in-app so the same build works on the emulator and a real phone. */
class ServerPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("server", Context.MODE_PRIVATE)
    private val _baseUrl = MutableStateFlow(prefs.getString(KEY, null) ?: DEFAULT)
    val baseUrl: StateFlow<String> = _baseUrl

    fun setBaseUrl(url: String) {
        val clean = url.trim().trimEnd('/')
        prefs.edit().putString(KEY, clean).apply()
        _baseUrl.value = clean
    }

    companion object {
        private const val KEY = "base_url"
        /**
         * Emulator: 10.0.2.2 is its alias for the host machine's localhost.
         * Real device over USB: `adb reverse tcp:8000 tcp:8000` makes the phone's localhost:8000 reach the PC.
         */
        val DEFAULT: String
            get() = if (isEmulator()) "http://10.0.2.2:8000" else "http://localhost:8000"

        private fun isEmulator() =
            Build.FINGERPRINT.contains("generic") || Build.HARDWARE.contains("ranchu") ||
                Build.PRODUCT.contains("sdk")
    }
}
