package com.home.inventory.util

import com.home.inventory.data.Rules
import java.time.LocalDate
import java.time.format.DateTimeFormatter

object Formats {

    private val STORE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    /** 业务日期（存储格式） */
    fun today(): String = LocalDate.now().format(STORE)

    fun dateOf(year: Int, month: Int, day: Int): String =
        LocalDate.of(year, month, day).format(STORE)

    /** 显示格式：年-月-日，不补零，如 2026-1-18 */
    fun displayDate(stored: String?): String {
        if (stored.isNullOrBlank()) return "未记录"
        return try {
            val date = LocalDate.parse(stored, STORE)
            "${date.year}-${date.monthValue}-${date.dayOfMonth}"
        } catch (e: Exception) {
            stored
        }
    }

    /** 正数带加号，负数带减号，0 不带符号 */
    fun signed(value: Long): String = when {
        value > 0 -> "+$value"
        value < 0 -> "-${-value}"
        else -> "0"
    }

    /**
     * 解析用户输入的数量。
     * 空值、小数、负数、非数字、超过存储范围一律返回 null，由调用方拒绝。
     */
    fun quantity(text: String): Long? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > Rules.MAX_DIGITS) return null
        if (!trimmed.all { it.isDigit() }) return null
        return trimmed.toLong()
    }
}
