package com.home.inventory.data

import com.home.inventory.util.Formats

/**
 * 数量校验规则。界面、仓库和测试共用同一套判断，避免两处规则漂移。
 * 返回 null 表示通过。
 */
object StockRules {

    enum class Problem {
        /** 空值、小数、负数、非数字或超出存储范围 */
        INVALID_INPUT,

        /** 购入、消耗要求大于 0 */
        NOT_POSITIVE,

        /** 超出存储上限 */
        OVERFLOW,

        /** 消耗量超过当前库存 */
        OVER_STOCK,

        /** 盘点数量与当前库存相同，不写流水 */
        NO_CHANGE
    }

    /** 解析输入文本；空值、小数、负数、超范围一律返回 null */
    fun parse(text: String): Long? = Formats.quantity(text)

    fun checkPurchase(stock: Long, amount: Long): Problem? = when {
        amount <= 0 -> Problem.NOT_POSITIVE
        amount > Rules.MAX_QTY - stock -> Problem.OVERFLOW
        else -> null
    }

    fun checkConsume(stock: Long, amount: Long): Problem? = when {
        amount <= 0 -> Problem.NOT_POSITIVE
        amount > stock -> Problem.OVER_STOCK
        else -> null
    }

    fun checkCount(stock: Long, actual: Long): Problem? = when {
        actual < 0 || actual > Rules.MAX_QTY -> Problem.OVERFLOW
        actual == stock -> Problem.NO_CHANGE
        else -> null
    }

    fun checkInitial(initial: Long): Problem? =
        if (initial < 0 || initial > Rules.MAX_QTY) Problem.OVERFLOW else null
}
