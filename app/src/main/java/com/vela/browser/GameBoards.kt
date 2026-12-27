package com.vela.browser

import kotlin.math.abs

internal class MineBoard {
    companion object {
        const val SIZE = 8
        const val MINES = 10
    }

    val mines = mutableSetOf<Int>()
    val flags = mutableSetOf<Int>()
    val opened = mutableSetOf<Int>()
    var hit: Int? = null
        private set
    val won get() = opened.size == SIZE * SIZE - MINES
    val finished get() = won || hit != null

    private fun neighbors(cell: Int) = (0 until SIZE * SIZE).filter {
        it != cell && abs(it / SIZE - cell / SIZE) <= 1 && abs(it % SIZE - cell % SIZE) <= 1
    }

    fun count(cell: Int) = neighbors(cell).count { it in mines }

    fun flag(cell: Int) {
        if (finished || cell in opened) return
        if (!flags.remove(cell) && flags.size < MINES) flags.add(cell)
    }

    fun open(cell: Int) {
        if (finished || cell in flags || cell in opened) return
        if (mines.isEmpty()) {
            val safe = neighbors(cell) + cell
            mines.addAll((0 until SIZE * SIZE).filterNot { it in safe }.shuffled().take(MINES))
        }
        if (cell in mines) {
            hit = cell
            return
        }
        opened.add(cell)
        if (count(cell) == 0) neighbors(cell).forEach(::open)
    }
}

internal class MergeBoard {
    companion object { const val SIZE = 4 }

    val tiles = IntArray(SIZE * SIZE)
    var score = 0
        private set
    val stuck get() = tiles.indices.all { i ->
        tiles[i] != 0 &&
            (i % SIZE == SIZE - 1 || tiles[i] != tiles[i + 1]) &&
            (i + SIZE >= tiles.size || tiles[i] != tiles[i + SIZE])
    }

    init { repeat(2) { spawn() } }

    private fun spawn() {
        val empty = tiles.indices.filter { tiles[it] == 0 }
        tiles[empty.random()] = if ((0..9).random() == 0) 4 else 2
    }

    // Read each line from the destination edge, consuming each tile at most once.
    fun move(vertical: Boolean, reverse: Boolean): Boolean {
        val before = tiles.copyOf()
        repeat(SIZE) { line ->
            val indices = List(SIZE) {
                val offset = if (reverse) SIZE - 1 - it else it
                if (vertical) offset * SIZE + line else line * SIZE + offset
            }
            val values = indices.map { tiles[it] }.filter { it != 0 }
            var read = 0
            for (index in indices) {
                var value = values.getOrNull(read++) ?: 0
                if (value == values.getOrNull(read)) {
                    read++
                    value *= 2
                    score += value
                }
                tiles[index] = value
            }
        }
        if (before.contentEquals(tiles)) return false
        spawn()
        return true
    }
}
