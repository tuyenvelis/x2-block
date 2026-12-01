package vn.gapdoi.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoLearnTest {
    private val chain = setOf(2L, 4, 8, 16, 32, 64)
    private fun board(vararg cols: LongArray) = Board(5, 7, Array(5) { c -> cols.getOrNull(c)?.copyOf(7) ?: LongArray(7) })

    @Test fun chainGivesNextDoubling() = assertEquals(128L, AutoLearn.nextInChain(chain))

    @Test fun gapInChainMeansAsk() = assertNull(AutoLearn.nextInChain(setOf(2L, 4, 8, 32, 64)))

    @Test fun newBlockInQueueSlotUsesChain() = assertEquals(128L, AutoLearn.guess(chain, null))

    @Test fun simulatedMoveCatchesASkippedValue() {
        // 64 bắn vào giữa hai 64: ghép ×4 ra 256, bỏ qua 128
        val b = board(longArrayOf(8, 64), longArrayOf(32), longArrayOf(16, 64))
        b.drop(1, 64)
        assertEquals(256L, AutoLearn.guess(chain, b))
    }

    @Test fun simulationWithNothingNewFallsBackToChain() {
        val b = board(longArrayOf(8, 4))
        b.drop(0, 2)
        assertEquals(128L, AutoLearn.guess(chain, b))
    }

    @Test fun nothingKnownMeansAsk() = assertNull(AutoLearn.guess(emptySet(), null))
}
