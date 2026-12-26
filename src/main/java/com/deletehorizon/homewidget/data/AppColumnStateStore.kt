package com.deletehorizon.homewidget.data

import android.content.Context

/**
 * Last applied app-column signatures (see AppColumnRolling.signature), one
 * per widget id and responsive entry size. The renderer compares the new
 * signature against the stored one: a changed signature (app list, order
 * or entry size changed) resets the collection scroll to the middle lap,
 * while an unchanged signature leaves the launcher's scroll position
 * alone across ordinary clock/weather re-renders.
 */
class AppColumnStateStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun lastSignature(key: String): String? = prefs.getString(key, null)

    fun saveSignature(key: String, signature: String) {
        prefs.edit().putString(key, signature).apply()
    }

    fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    /** Forgets every signature (boot / package-replaced resets). */
    fun clearAll() {
        prefs.edit().clear().apply()
    }

    fun clearWidget(widgetId: Int) {
        val prefix = "$widgetId@"
        val editor = prefs.edit()
        for (key in prefs.all.keys) {
            if (key.startsWith(prefix)) editor.remove(key)
        }
        editor.apply()
    }

    companion object {
        private const val FILE = "widget_app_column_state"

        fun key(widgetId: Int, widthDp: Double, heightDp: Double): String =
            "$widgetId@${widthDp.toInt()}x${heightDp.toInt()}"
    }
}
