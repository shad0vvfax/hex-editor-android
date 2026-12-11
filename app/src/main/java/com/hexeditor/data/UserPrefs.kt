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

    /**
     * User-chosen bytes-per-row. `null` (encoded as 0) means auto-fit the
     * available width. A positive value is pinned regardless of width —
     * the grid falls back to horizontal scroll when it doesn't fit.
     */
    var bytesPerRowOverride: Int?
        get() {
            val v = sp.getInt(KEY_BPR, 0)
            return if (v in BPR_CHOICES) v else null
        }
        set(value) {
            val v = if (value != null && value in BPR_CHOICES) value else 0
            sp.edit().putInt(KEY_BPR, v).apply()
        }

    companion object {
        private const val KEY_FONT = "hex_font_size"
        private const val KEY_BPR = "hex_bytes_per_row"
        const val DEFAULT_FONT = 16
        const val MIN_FONT = 10
        const val MAX_FONT = 22

        /** Values offered in the Settings dialog (plus "Auto"). */
        val BPR_CHOICES = listOf(4, 8, 16, 24, 32)
    }
}
