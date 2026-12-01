package vn.gapdoi.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NumbersTest {
    @Test fun plainPowersOfTwo() {
        assertEquals(2L, Numbers.parse("2"))
        assertEquals(4096L, Numbers.parse("4096"))
        assertEquals(8192L, Numbers.parse(" 8192 "))
    }

    @Test fun ocrLookalikes() {
        assertEquals(1024L, Numbers.parse("1O24"))
        assertEquals(16L, Numbers.parse("l6"))
        assertEquals(512L, Numbers.parse("5I2"))
    }

    @Test fun x2BlocksTruncatedThousands() {
        assertEquals(131072L, Numbers.parse("131K"))
        assertEquals(262144L, Numbers.parse("262K"))
        assertEquals(32768L, Numbers.parse("32K"))
        assertEquals(16384L, Numbers.parse("16K"))
        assertEquals(1L shl 23, Numbers.parse("8M"))
        assertEquals(1L shl 19, Numbers.parse("524K"))
        assertEquals(1L shl 20, Numbers.parse("1M"))
        assertEquals(1L shl 27, Numbers.parse("134M"))
        assertEquals(1L shl 33, Numbers.parse("8B"))
        assertEquals(131072L, Numbers.parse("131 K"))
        assertEquals(131072L, Numbers.parse("130K")) // OCR đọc lệch 1 chữ số vẫn ra đúng khối (quy tắc K = 1024, lệch ≤ 3%)
        assertNull(Numbers.parse("300K")) // không gần lũy thừa nào của 2
    }

    @Test fun suffixesEitherThousandOr1024() {
        assertEquals(16384L, Numbers.parse("16K"))
        assertEquals(1048576L, Numbers.parse("1M"))
        assertEquals(536870912L, Numbers.parse("512M"))
        assertEquals(1L shl 30, Numbers.parse("1B"))
        assertEquals(1L shl 31, Numbers.parse("2.1B"))
    }

    @Test fun rejectsNonBlocks() {
        assertNull(Numbers.parse("124")) // điểm số, không phải lũy thừa của 2
        assertNull(Numbers.parse("2,060"))
        assertNull(Numbers.parse("50"))
        assertNull(Numbers.parse("LEVEL"))
        assertNull(Numbers.parse("1"))
    }

    @Test fun popupWords() {
        assertTrue(Numbers.isWords("LEVEL UP"))
        assertTrue(Numbers.isWords("2X"))
        assertTrue(Numbers.isWords("NEW BLOCK UNLOCK"))
        assertFalse(Numbers.isWords("16K"))
        assertFalse(Numbers.isWords("W")) // vương miện đọc nhầm
        assertFalse(Numbers.isWords("8M W"))
        assertFalse(Numbers.isWords("13 K"))
        assertFalse(Numbers.isWords("4096"))
    }

    @Test fun labelsLikeTheGame() {
        assertEquals("8192", Numbers.label(8192))
        assertEquals("16K", Numbers.label(16384))
        assertEquals("131K", Numbers.label(131072))
        assertEquals("262K", Numbers.label(262144))
        assertEquals("8M", Numbers.label(1L shl 23))
        assertEquals("1B", Numbers.label(1L shl 30))
        for (e in 1..60) assertEquals(1L shl e, Numbers.parse(Numbers.label(1L shl e))) // đọc lại đúng số
    }

    @Test fun recoversADroppedUnit() {
        assertEquals(1L shl 23, Numbers.recoverUnit("8", 262144)) // "8M" đọc thành "8"; 8K quá nhỏ
        assertEquals(131072L, Numbers.recoverUnit("131", 65536))
        assertNull(Numbers.recoverUnit("8M", 262144)) // đã có đơn vị
        assertEquals(8192L, Numbers.recoverUnit("8", 4096))
    }
}
