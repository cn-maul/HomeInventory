package com.home.inventory.data

import java.text.Collator
import java.util.Locale

/**
 * 列表排序：零库存物品排在末尾，其余按名称中文拼音序，再按 id 稳定兜底。
 * 抽成独立对象，便于单元测试直接覆盖排序规则。
 */
object ItemSorter {

    private val collator: Collator = Collator.getInstance(Locale.CHINA)

    val comparator: Comparator<Item> = compareBy<Item> { it.isZero }
        .thenComparator { a, b -> collator.compare(a.name, b.name) }
        .thenBy { it.id }

    fun sort(items: List<Item>): List<Item> = items.sortedWith(comparator)
}

/** 分类排序：一级固定顺序（食蔬、日用品），二级按名称中文拼音序 */
object CategorySorter {

    private val collator: Collator = Collator.getInstance(Locale.CHINA)
    private val parentOrder: Map<String, Int> =
        Rules.LEVELS.withIndex().associate { it.value to it.index }

    val comparator: Comparator<Category> = compareBy<Category> { parentOrder[it.parent] ?: Int.MAX_VALUE }
        .thenComparator { a, b -> collator.compare(a.name, b.name) }

    fun sort(categories: List<Category>): List<Category> = categories.sortedWith(comparator)
}
