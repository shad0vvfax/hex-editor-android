package com.hexeditor.data

data class Bookmark(val offset: Long, val label: String)

class Bookmarks {
    private val _items = mutableListOf<Bookmark>()
    val items: List<Bookmark> get() = _items.toList()

    fun add(offset: Long, label: String) {
        if (_items.any { it.offset == offset }) return
        _items.add(Bookmark(offset, label))
        _items.sortBy { it.offset }
    }

    fun remove(offset: Long) {
        _items.removeAll { it.offset == offset }
    }

    fun clear() = _items.clear()
}
