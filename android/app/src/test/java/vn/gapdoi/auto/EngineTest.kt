package vn.gapdoi.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineTest {
    @Test
    fun botPicksTheSameColumnAsTheJsBot() {
        val text = javaClass.classLoader!!.getResource("bot_cases.txt").readText()
        var n = 0
        for (line in text.lines()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val (head, grid, expected) = line.split(" | ")
            val (cols, rows, current, next) = head.split(" ").map { it.toLong() }
            val cells = grid.split(";").map { col -> col.split(",").map { it.toLong() }.toLongArray() }.toTypedArray()
            val b = Board(cols.toInt(), rows.toInt(), cells)
            assertEquals("thế bàn số $n: $line", expected.toInt(), Bot.choose(b, current, next))
            n++
        }
        assertTrue(n > 1000)
        println("bot Kotlin chọn giống bot JS ở $n thế bàn")
    }

    @Test
    fun mergesAndChains() {
        // 4 bắn vào cột [8, 4]: 4+4 = 8, rồi 8 gặp 8 phía trên = 16
        val b = Board(5, 7, Array(5) { LongArray(7) })
        b.cells[0][0] = 8; b.cells[0][1] = 4
        b.drop(0, 4)
        assertEquals(16L, b.cells[0][0])
        assertEquals(0L, b.cells[0][1])
        assertEquals(24L, b.score)
    }

    @Test
    fun fullColumnTakesOnlyTheSameValue() {
        val b = Board(5, 7, Array(5) { c -> LongArray(7) { r -> if (c == 0) 1L shl (r + 1) else 0 } })
        assertEquals(false, b.canDrop(0, 4))
        assertEquals(true, b.canDrop(0, 128))
    }
}
