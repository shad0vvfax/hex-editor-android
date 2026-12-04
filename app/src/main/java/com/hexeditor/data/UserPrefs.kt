package com.hexeditor.data

import android.content.Context

/**
 * App-wide user preferences stored in SharedPreferences. Thin wrapper
 * so the ViewModel doesn't talk to Android APIs directly.
 */
class UserPrefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("hex_editor_prefs", Context.MODE_PRIVATE)

    var hexFontSize: Int
        get() = sp.getInt(KEY_FONT, DEFAULT_FONT)
            .coerceIn(MIN_FONT, MAX_FONT)
        set(value) {
            sp.edit().putInt(KEY_FONT, value.coerceIn(MIN_FONT, MAX_FONT)).apply()
        }

    companion object {
        private const val KEY_FONT = "hex_font_size"
        const val DEFAULT_FONT = 16
        const val MIN_FONT = 10
        const val MAX_FONT = 22
    }
}
