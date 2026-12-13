package com.home.inventory.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 数量解析与展示格式的单元测试 */
class FormatsTest {

    @Test
    fun quantityAcceptsPlainIntegers() {
        assertEquals(18L, Formats.quantity("18"))
        assertEquals(0L, Formats.quantity("0"))
        assertEquals(999_999_999L, Formats.quantity("999999999"))
        assertEquals(7L, Formats.quantity("  7 "))
    }

    @Test
    fun quantityRejectsEmptyDecimalNegativeAndOutOfRange() {
        assertNull(Formats.quantity(""))
        assertNull(Formats.quantity("   "))
        assertNull(Formats.quantity("1.5"))
        assertNull(Formats.quantity("-2"))
        assertNull(Formats.quantity("+3"))
        assertNull(Formats.quantity("1000000000"))
        assertNull(Formats.quantity("abc"))
        assertNull(Formats.quantity("12个"))
    }

    @Test
    fun signedUsesPlusAndMinusSigns() {
        assertEquals("+5", Formats.signed(5))
        assertEquals("-7", Formats.signed(-7))
        assertEquals("0", Formats.signed(0))
    }

    @Test
    fun displayDateDropsLeadingZeros() {
        assertEquals("2026-1-18", Formats.displayDate("2026-01-18"))
        assertEquals("2026-12-13", Formats.displayDate("2026-12-13"))
        assertEquals("未记录", Formats.displayDate(null))
        assertEquals("未记录", Formats.displayDate(""))
        assertEquals("乱码", Formats.displayDate("乱码"))
    }

    @Test
    fun storageDateIsZeroPadded() {
        assertEquals("2026-01-05", Formats.dateOf(2026, 1, 5))
        assertTrue(Formats.today().matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
    }
}
