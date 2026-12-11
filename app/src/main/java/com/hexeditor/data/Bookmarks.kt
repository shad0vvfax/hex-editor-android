package com.hexeditor.data

data class Bookmark(val offset: Long, val label: String)

class Bookmarks {
    private val _items = mutableListOf<Bookmark>()
    val items: List<Bookmark> get() = _items.toList()

    var onChanged: (() -> Unit)? = null

    fun add(offset: Long, label: String) {
        if (_items.any { it.offset == offset }) return
        _items.add(Bookmark(offset, label))
        _items.sortBy { it.offset }
        onChanged?.invoke()
    }

    fun remove(offset: Long) {
        if (_items.removeAll { it.offset == offset }) onChanged?.invoke()
    }

    fun clear() { if (_items.isNotEmpty()) { _items.clear(); onChanged?.invoke() } }

    fun replaceAll(items: List<Bookmark>) {
        _items.clear()
        _items.addAll(items.sortedBy { it.offset })
    }
}
