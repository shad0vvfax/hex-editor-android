package com.hexeditor.data

import android.content.Context

/**
 * Persists bookmarks per opened file. Keyed by URI string; stored as a
 * single pipe-and-newline encoded string in SharedPreferences so we
 * don't drag in a JSON dep. "offset|label" per line.
 */
class BookmarksStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("hex_editor_bookmarks", Context.MODE_PRIVATE)

    fun load(uri: String): List<Bookmark> {
        val raw = sp.getString(uri, null) ?: return emptyList()
        return raw.split('\n').mapNotNull {
            val sep = it.indexOf('|')
            if (sep <= 0) return@mapNotNull null
            val off = it.substring(0, sep).toLongOrNull() ?: return@mapNotNull null
            Bookmark(off, it.substring(sep + 1))
        }
    }

    fun save(uri: String, items: List<Bookmark>) {
        if (items.isEmpty()) { sp.edit().remove(uri).apply(); return }
        val raw = items.joinToString("\n") { "${it.offset}|${it.label.replace('\n', ' ')}" }
        sp.edit().putString(uri, raw).apply()
    }
}
