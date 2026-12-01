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
        assertFalse(Numbers.isWords("4096"))
    }
}
