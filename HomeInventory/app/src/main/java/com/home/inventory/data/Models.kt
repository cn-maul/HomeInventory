package com.home.inventory.data

/** 业务规则常量 */
object Rules {
    const val LEVEL_FOOD = "食蔬"
    const val LEVEL_DAILY = "日用品"
    val LEVELS = listOf(LEVEL_FOOD, LEVEL_DAILY)

    /** 库存与数量的存储上限（9 位整数，SQLite INTEGER 完全容纳） */
    const val MAX_QTY = 999_999_999L
    const val MAX_DIGITS = 9
}

/** 库存动作：流水里的 action 字段直接存中文标签 */
enum class StockAction(val label: String) {
    ADD("新增"),
    PURCHASE("购入"),
    CONSUME("消耗"),
    COUNT("盘点");

    companion object {
        fun fromLabel(label: String): StockAction? = entries.firstOrNull { it.label == label }
    }
}

data class Category(
    val id: Long,
    val name: String,
    val parent: String,
    val itemCount: Int = 0
)

data class Item(
    val id: Long,
    val name: String,
    val categoryId: Long?,
    val categoryName: String?,
    val categoryParent: String?,
    val stock: Long,
    val unit: String,
    val location: String,
    val purchaseDate: String?,
    /** 允许撤销的那一条流水；null 表示当前没有可撤销的操作 */
    val undoLedgerId: Long? = null,
    val shopping: Boolean = false,
    val restoreShopping: Boolean = false
) {
    val isZero: Boolean get() = stock == 0L

    val canUndo: Boolean get() = undoLedgerId != null

    val categoryText: String
        get() = when {
            categoryParent != null && categoryName != null -> "$categoryParent · $categoryName"
            categoryParent != null -> categoryParent
            else -> "未分类"
        }

    val stockText: String get() = "$stock $unit"

    val subText: String
        get() = if (location.isBlank()) categoryText else "$categoryText · $location"
}

/** 一条库存流水。prev* 字段保留撤销所需的原值 */
data class LedgerRow(
    val id: Long,
    val itemId: Long,
    val action: StockAction,
    val delta: Long,
    val remain: Long,
    val bizDate: String,
    val prevStock: Long,
    val prevPurchaseDate: String?,
    val newPurchaseDate: String?
)

/** 一次写操作的结论 */
data class OpOutcome(
    val success: Boolean,
    val message: String,
    val skipped: Boolean = false,
    val itemId: Long = 0L,
    val ledgerId: Long = 0L
)

/** 撤销前展示的预览 */
data class UndoPreview(
    val available: Boolean,
    val removesItem: Boolean = false,
    val title: String = "",
    val detail: String = "",
    val ledgerId: Long = 0L
)
