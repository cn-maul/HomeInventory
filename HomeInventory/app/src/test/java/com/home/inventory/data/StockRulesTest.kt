package com.home.inventory.data

import com.home.inventory.data.StockRules.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 数量校验规则：界面与仓库共用的同一套判断 */
class StockRulesTest {

    @Test
    fun purchaseNeedsPositiveAmount() {
        assertNull(StockRules.checkPurchase(stock = 18, amount = 1))
        assertEquals(Problem.NOT_POSITIVE, StockRules.checkPurchase(18, 0))
        assertEquals(Problem.NOT_POSITIVE, StockRules.checkPurchase(18, -1))
    }

    @Test
    fun purchaseRejectsOverflowBeyondStorageRange() {
        assertNull(StockRules.checkPurchase(Rules.MAX_QTY - 1, 1))
        assertEquals(Problem.OVERFLOW, StockRules.checkPurchase(Rules.MAX_QTY, 1))
        assertEquals(Problem.OVERFLOW, StockRules.checkPurchase(1, Long.MAX_VALUE))
    }

    @Test
    fun consumeCannotExceedCurrentStock() {
        assertNull(StockRules.checkConsume(stock = 5, amount = 5))
        assertEquals(Problem.OVER_STOCK, StockRules.checkConsume(5, 6))
        assertEquals(Problem.NOT_POSITIVE, StockRules.checkConsume(5, 0))
    }

    @Test
    fun consumeOfZeroStockIsRejected() {
        assertEquals(Problem.OVER_STOCK, StockRules.checkConsume(0, 1))
        assertEquals(Problem.NOT_POSITIVE, StockRules.checkConsume(0, 0))
    }

    @Test
    fun countAllowsZeroAndDetectsNoChange() {
        assertNull(StockRules.checkCount(stock = 18, actual = 21))
        assertNull(StockRules.checkCount(stock = 18, actual = 0))
        assertEquals(Problem.NO_CHANGE, StockRules.checkCount(18, 18))
    }

    @Test
    fun countRejectsOutOfRange() {
        assertEquals(Problem.OVERFLOW, StockRules.checkCount(18, Rules.MAX_QTY + 1))
        assertEquals(Problem.OVERFLOW, StockRules.checkCount(18, -1))
    }

    @Test
    fun initialQuantityAllowsZero() {
        assertNull(StockRules.checkInitial(0))
        assertNull(StockRules.checkInitial(22))
        assertEquals(Problem.OVERFLOW, StockRules.checkInitial(-1))
        assertEquals(Problem.OVERFLOW, StockRules.checkInitial(Rules.MAX_QTY + 1))
    }

    @Test
    fun parseDelegatesToFormats() {
        assertEquals(18L, StockRules.parse("18"))
        assertNull(StockRules.parse(""))
        assertNull(StockRules.parse("1.5"))
    }
}
