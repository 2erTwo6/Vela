package com.vela.browser.tabs

/** Offsets are relative to the current history entry, never to the tab list. */
internal object HistoryPolicy {
    fun pressureWindow(level: Int, selected: Boolean): IntRange? = when (level) {
        10 -> if (selected) null else -2..1
        in 11..15, 60 -> if (selected) -2..1 else -1..0
        in 61..Int.MAX_VALUE -> if (selected) -1..0 else 0..0
        else -> null
    }

    fun release(offset: Int, ageMillis: Long, pressure: IntRange?): Boolean {
        if (offset == 0) return false
        if (pressure != null) return offset !in pressure
        return offset !in -3..2 || ageMillis > 300_000L
    }

    fun savedRange(index: Int, lastIndex: Int) = maxOf(0, index - 6)..minOf(lastIndex, index + 3)
}
