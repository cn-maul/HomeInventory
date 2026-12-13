package com.home.inventory.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** 列表排序：零库存置底、名称按中文拼音序 */
class SortersTest {

    private fun item(id: Long, name: String, stock: Long): Item =
        Item(
            id = id,
            name = name,
            categoryId = null,
            categoryName = null,
            categoryParent = null,
            stock = stock,
            unit = "个",
            location = "",
            purchaseDate = null
        )

    @Test
    fun zeroStockItemsGoLast() {
        val list = listOf(item(1, "鸡蛋", 0), item(2, "牛奶", 3), item(3, "白菜", 0))
        // 有库存的在前；零库存的按拼音序排在末尾（白菜 bai 在 鸡蛋 ji 之前）
        assertEquals(listOf(2L, 3L, 1L), ItemSorter.sort(list).map { it.id })
    }

    @Test
    fun namesAreSortedByPinyin() {
        val list = listOf(item(1, "牛奶", 1), item(2, "鸡蛋", 1), item(3, "白菜", 1))
        assertEquals(listOf("白菜", "鸡蛋", "牛奶"), ItemSorter.sort(list).map { it.name })
    }

    @Test
    fun sameNameFallsBackToId() {
        val list = listOf(item(9, "鸡蛋", 1), item(2, "鸡蛋", 1))
        assertEquals(listOf(2L, 9L), ItemSorter.sort(list).map { it.id })
    }

    @Test
    fun categoriesSortByLevelThenName() {
        val list = listOf(
            Category(1, "纸品", Rules.LEVEL_DAILY),
            Category(2, "蛋奶", Rules.LEVEL_FOOD),
            Category(3, "果蔬", Rules.LEVEL_FOOD)
        )
        assertEquals(listOf(2L, 3L, 1L), CategorySorter.sort(list).map { it.id })
    }
}
