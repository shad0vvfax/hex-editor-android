package com.hexeditor.data

import android.content.Context

/**
 * App-wide user preferences stored in SharedPreferences. Thin wrapper
 * so the ViewModel doesn't talk to Android APIs directly.
 */
class UserPrefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("hex_editor_prefs", Context.MODE_PRIVATE)

    var hexFontSize: Int
        get() = sp.getInt(KEY_FONT, DEFAULT_FONT).coerceIn(MIN_FONT, MAX_FONT)
        set(value) {
            sp.edit().putInt(KEY_FONT, value.coerceIn(MIN_FONT, MAX_FONT)).apply()
        }

    /** User-chosen bytes-per-row. [DEFAULT_BPR] on first launch, or
     *  null if the user explicitly picked auto-fit (stored as -1). */
    var bytesPerRowOverride: Int?
        get() {
            val v = sp.getInt(KEY_BPR, DEFAULT_BPR)
            return when {
                v < 0 -> null
                v in BPR_CHOICES -> v
                else -> DEFAULT_BPR
            }
        }
        set(value) {
            val v = if (value == null) -1
            else if (value in BPR_CHOICES) value
            else DEFAULT_BPR
            sp.edit().putInt(KEY_BPR, v).apply()
        }

    /** Encoding used to render the ASCII column of the hex grid. */
    var asciiEncoding: AsciiEncoding
        get() = AsciiEncoding.fromKey(sp.getString(KEY_ENC, AsciiEncoding.PRINTABLE.key) ?: "")
        set(value) { sp.edit().putString(KEY_ENC, value.key).apply() }

    /** Theme choice: System, Light, Dark. */
    var themeMode: ThemeMode
        get() = ThemeMode.fromKey(sp.getString(KEY_THEME, ThemeMode.SYSTEM.key) ?: "")
        set(value) { sp.edit().putString(KEY_THEME, value.key).apply() }

    /**
     * Recently opened content:// URIs, newest first. Capped at
     * [RECENT_LIMIT]. Stored as a pipe-joined string because
     * SharedPreferences Set<String> has no ordering guarantees.
     */
    var recentFiles: List<RecentFile>
        get() {
            val raw = sp.getString(KEY_RECENT, "") ?: ""
            if (raw.isEmpty()) return emptyList()
            return raw.split('\n').mapNotNull {
                val parts = it.split('|', limit = 2)
                if (parts.size != 2) null else RecentFile(parts[0], parts[1])
            }
        }
        set(value) {
            val trimmed = value.take(RECENT_LIMIT)
            val raw = trimmed.joinToString("\n") { "${it.uri}|${it.name}" }
            sp.edit().putString(KEY_RECENT, raw).apply()
        }

    fun pushRecent(uri: String, name: String) {
        val existing = recentFiles.filter { it.uri != uri }
        recentFiles = (listOf(RecentFile(uri, name)) + existing).take(RECENT_LIMIT)
    }

    fun clearRecent() { sp.edit().remove(KEY_RECENT).apply() }

    companion object {
        private const val KEY_FONT = "hex_font_size"
        private const val KEY_BPR = "hex_bytes_per_row"
        private const val KEY_ENC = "ascii_encoding"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_RECENT = "recent_files"
        const val DEFAULT_FONT = 15
        const val MIN_FONT = 10
        const val MAX_FONT = 22
        const val DEFAULT_BPR = 8
        const val RECENT_LIMIT = 12

        val BPR_CHOICES = listOf(4, 8, 16, 24, 32)
    }
}

data class RecentFile(val uri: String, val name: String)

enum class AsciiEncoding(val key: String, val label: String) {
    PRINTABLE("printable", "Printable ASCII"),
    LATIN1("latin1", "Latin-1"),
    CP437("cp437", "CP437"),
    ;
    companion object {
        fun fromKey(k: String): AsciiEncoding = values().firstOrNull { it.key == k } ?: PRINTABLE
    }
}

enum class ThemeMode(val key: String, val label: String) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark"),
    ;
    companion object {
        fun fromKey(k: String): ThemeMode = values().firstOrNull { it.key == k } ?: SYSTEM
    }
}
