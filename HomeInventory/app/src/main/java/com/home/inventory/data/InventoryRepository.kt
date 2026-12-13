package com.home.inventory.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import android.os.Handler
import android.os.Looper
import com.home.inventory.util.Formats
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/**
 * 全部数据读写。
 *
 * - 写操作（库存变动、流水、撤销资格）在同一事务中提交，调用方在主线程同步执行，
 *   保证「点一次确认只写一条」并且失败时界面还能保留输入重试。
 * - 查询、排序通过 [queryAsync] 放到单线程执行器，主线程只接收结果。
 */
class InventoryRepository(context: Context, dbName: String = InventoryDb.DB_NAME) {

    private val helper = InventoryDb(context.applicationContext, dbName)
    private val db: SQLiteDatabase get() = helper.writableDatabase

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 后台执行查询与排序，结果回到主线程；调用方用令牌丢弃过期结果 */
    fun <T> queryAsync(
        task: () -> T,
        onResult: (T) -> Unit,
        onError: (Exception) -> Unit
    ) {
        ioExecutor.execute {
            try {
                val value = task()
                mainHandler.post { onResult(value) }
            } catch (e: Exception) {
                mainHandler.post { onError(e) }
            }
        }
    }

    // ---------------------------------------------------------------- 物品

    /**
     * 按名称部分匹配 + 一级分类 + 二级分类筛选。
     * 零库存物品排在末尾，其余按名称（中文拼音序）排列。
     */
    fun queryItems(
        keyword: String = "", level1: String? = null, categoryId: Long? = null,
        recent: Boolean = false, shoppingOnly: Boolean = false
    ): List<Item> {
        val sql = StringBuilder("SELECT $ITEM_COLUMNS FROM item i LEFT JOIN category c ON c.id = i.category_id WHERE 1=1")
        val args = mutableListOf<String>()
        val kw = keyword.trim()
        if (kw.isNotEmpty()) {
            sql.append(" AND i.name LIKE ? ESCAPE '\\'")
            args.add("%" + escapeLike(kw) + "%")
        }
        if (level1 != null) {
            sql.append(" AND c.parent = ?")
            args.add(level1)
        }
        if (categoryId != null) {
            sql.append(" AND i.category_id = ?")
            args.add(categoryId.toString())
        }

        if (shoppingOnly) sql.append(" AND i.shopping = 1")
        if (recent) sql.append(" ORDER BY (SELECT MAX(id) FROM ledger WHERE item_id = i.id) DESC, i.id DESC")
        val result = mutableListOf<Item>()
        db.rawQuery(sql.toString(), args.toTypedArray()).use { cursor ->
            while (cursor.moveToNext()) result.add(cursor.toItem())
        }
        return if (recent) result else ItemSorter.sort(result)
    }

    fun setShopping(id: Long, enabled: Boolean): Boolean {
        val values = ContentValues().apply {
            put("shopping", enabled)
            // 手动改过清单后，撤销旧购入不能覆盖用户的新选择。
            put("restore_shopping", false)
        }
        return try {
            db.update("item", values, "id=?", arrayOf(id.toString())) == 1
        } catch (_: android.database.SQLException) {
            false
        }
    }

    fun suggestions(): Pair<List<String>, List<String>> {
        fun frequent(column: String): List<String> = db.rawQuery(
            "SELECT $column FROM item WHERE $column != '' GROUP BY $column ORDER BY COUNT(*) DESC, MAX(id) DESC",
            null
        ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }
        return frequent("unit") to frequent("location")
    }

    /** JSON snapshot is captured under one read transaction for consistent cross-table state. */
    fun exportBackup(): String = inTransaction {
        val root = JSONObject().put("format", "home-inventory-backup").put("version", 1)
        fun rows(sql: String, columns: List<String>): JSONArray {
            val array = JSONArray()
            db.rawQuery(sql, null).use { cursor ->
                while (cursor.moveToNext()) {
                    val row = JSONObject()
                    columns.forEachIndexed { index, column ->
                        if (cursor.isNull(index)) row.put(column, JSONObject.NULL)
                        else when (cursor.getType(index)) {
                            Cursor.FIELD_TYPE_INTEGER -> row.put(column, cursor.getLong(index))
                            Cursor.FIELD_TYPE_FLOAT -> row.put(column, cursor.getDouble(index))
                            else -> row.put(column, cursor.getString(index))
                        }
                    }
                    array.put(row)
                }
            }
            return array
        }
        root.put("category", rows("SELECT id,name,parent FROM category ORDER BY id", listOf("id", "name", "parent")))
        root.put("item", rows("SELECT id,name,category_id,stock,unit,location,purchase_date,undo_ledger_id,shopping,restore_shopping FROM item ORDER BY id",
            listOf("id", "name", "category_id", "stock", "unit", "location", "purchase_date", "undo_ledger_id", "shopping", "restore_shopping")))
        root.put("ledger", rows("SELECT id,item_id,action,delta,remain,biz_date,prev_stock,prev_purchase_date,new_purchase_date FROM ledger ORDER BY id",
            listOf("id", "item_id", "action", "delta", "remain", "biz_date", "prev_stock", "prev_purchase_date", "new_purchase_date")))
        root.toString(2)
    }

    /** Validate structure and all IDs/references before replacing data. The transaction rolls back any SQL constraint failure. */
    fun importBackup(json: String): Pair<Int, Int> {
        val root = try { JSONObject(json) } catch (e: Exception) { throw IllegalArgumentException("备份文件格式无效") }
        require(root.optString("format") == "home-inventory-backup" && root.optInt("version") == 1) { "不支持此备份格式" }
        val category = root.getJSONArray("category")
        val item = root.getJSONArray("item")
        val ledger = root.getJSONArray("ledger")
        require(category.length() <= 10000 && item.length() <= 100000 && ledger.length() <= 1000000) { "备份内容超出允许范围" }
        fun requireFields(array: JSONArray, fields: List<String>) {
            for (i in 0 until array.length()) {
                val row = array.getJSONObject(i)
                fields.forEach { require(row.has(it)) { "备份内容缺少字段 $it" } }
            }
        }
        requireFields(category, listOf("id", "name", "parent"))
        requireFields(item, listOf("id", "name", "category_id", "stock", "unit", "location", "purchase_date", "undo_ledger_id", "shopping", "restore_shopping"))
        requireFields(ledger, listOf("id", "item_id", "action", "delta", "remain", "biz_date", "prev_stock", "prev_purchase_date", "new_purchase_date"))
        fun uniqueIds(array: JSONArray): Set<Long> = buildSet {
            for (i in 0 until array.length()) {
                val id = array.getJSONObject(i).getLong("id")
                require(id > 0 && add(id)) { "备份中存在重复或无效 ID" }
            }
        }
        val categoryIds = uniqueIds(category)
        val itemIds = uniqueIds(item)
        val ledgerIds = uniqueIds(ledger)
        val ledgerForItem = mutableMapOf<Long, MutableSet<Long>>()
        for (i in 0 until category.length()) {
            require(category.getJSONObject(i).getString("parent") in Rules.LEVELS) { "备份包含无效分类" }
        }
        for (i in 0 until item.length()) {
            val row = item.getJSONObject(i)
            require(row.getString("name").isNotBlank() && row.getString("unit").isNotBlank())
            require(row.getLong("stock") in 0..Rules.MAX_QTY)
            val categoryId = row.optLong("category_id", -1)
            require(categoryId < 0 || categoryId in categoryIds) { "物品引用了不存在的分类" }
            val undoId = row.optLong("undo_ledger_id", -1)
            require(undoId < 0 || undoId in ledgerIds) { "撤销记录不存在" }
        }
        val currentStocks = mutableMapOf<Long, Long>()
        for (i in 0 until ledger.length()) {
            val row = ledger.getJSONObject(i)
            val itemId = row.getLong("item_id")
            require(itemId in itemIds && row.getString("action") in StockAction.entries.map { it.label }) { "流水记录无效" }
            ledgerForItem.getOrPut(itemId) { mutableSetOf() }.add(row.getLong("id"))
            val remain = row.getLong("remain")
            require(remain in 0..Rules.MAX_QTY && row.getLong("prev_stock") in 0..Rules.MAX_QTY) { "流水库存超出范围" }
            currentStocks[itemId] = remain
        }
        for (i in 0 until item.length()) {
            val row = item.getJSONObject(i)
            val undoId = row.optLong("undo_ledger_id", -1)
            require(undoId < 0 || undoId in ledgerForItem[row.getLong("id")].orEmpty()) { "撤销记录与物品不匹配" }
            if (ledgerForItem[row.getLong("id")].orEmpty().isNotEmpty()) {
                require(currentStocks[row.getLong("id")] == row.getLong("stock")) { "流水与当前库存不一致" }
            }
        }
        inTransaction {
            db.delete("ledger", null, null)
            db.delete("item", null, null)
            db.delete("category", null, null)
            fun restore(table: String, array: JSONArray) {
                for (i in 0 until array.length()) {
                    val row = array.getJSONObject(i)
                    val values = ContentValues()
                    row.keys().forEach { key ->
                        when {
                            row.isNull(key) -> values.putNull(key)
                            row.get(key) is Boolean -> values.put(key, if (row.getBoolean(key)) 1 else 0)
                            row.get(key) is Number -> values.put(key, row.getLong(key))
                            else -> values.put(key, row.getString(key))
                        }
                    }
                    db.insertOrThrow(table, null, values)
                }
            }
            restore("category", category)
            restore("item", item)
            restore("ledger", ledger)
            db.rawQuery("PRAGMA foreign_key_check", null).use { cursor ->
                check(!cursor.moveToFirst()) { "备份中存在无效的关联记录" }
            }
        }
        return item.length() to ledger.length()
    }

    fun getItem(id: Long): Item? {
        val sql = "SELECT $ITEM_COLUMNS FROM item i LEFT JOIN category c ON c.id = i.category_id WHERE i.id = ?"
        db.rawQuery(sql, arrayOf(id.toString())).use { cursor ->
            return if (cursor.moveToFirst()) cursor.toItem() else null
        }
    }

    fun existsName(name: String, excludeId: Long?): Boolean {
        val sql = if (excludeId == null) {
            "SELECT COUNT(*) FROM item WHERE name = ? COLLATE NOCASE"
        } else {
            "SELECT COUNT(*) FROM item WHERE name = ? COLLATE NOCASE AND id <> ?"
        }
        val args = if (excludeId == null) arrayOf(name) else arrayOf(name, excludeId.toString())
        db.rawQuery(sql, args).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) > 0
        }
    }

    /** 首次建档：库存写入初始数量，历史只写一条「新增」，并开放一次撤销 */
    fun addItem(
        name: String,
        categoryId: Long?,
        unit: String,
        location: String,
        initial: Long,
        purchaseDate: String?
    ): OpOutcome {
        val cleanName = name.trim()
        val cleanUnit = unit.trim()
        if (cleanName.isEmpty()) return OpOutcome(false, "请填写名称")
        if (cleanUnit.isEmpty()) return OpOutcome(false, "请填写单位")
        StockRules.checkInitial(initial)?.let { return OpOutcome(false, problemMessage(it, null)) }
        return try {
            inTransaction {
                if (existsName(cleanName, null)) {
                    return@inTransaction OpOutcome(false, "已存在同名物品「$cleanName」")
                }
                val values = ContentValues().apply {
                    put("name", cleanName)
                    if (categoryId == null) putNull("category_id") else put("category_id", categoryId)
                    put("stock", initial)
                    put("unit", cleanUnit)
                    put("location", location.trim())
                    put("purchase_date", purchaseDate)
                }
                val id = db.insertOrThrow("item", null, values)
                val ledgerId = insertLedger(
                    itemId = id,
                    action = StockAction.ADD,
                    delta = initial,
                    remain = initial,
                    bizDate = purchaseDate ?: Formats.today(),
                    prevStock = 0L,
                    prevPurchaseDate = null,
                    newPurchaseDate = purchaseDate
                )
                setUndoLedgerId(id, ledgerId)
                OpOutcome(true, "已新增「$cleanName」$initial $cleanUnit", itemId = id, ledgerId = ledgerId)
            }
        } catch (e: Exception) {
            OpOutcome(false, "保存失败，请重试")
        }
    }

    /** 只改资料，不动库存、不动撤销资格——库存调整统一走批量操作页 */
    fun updateItemInfo(
        id: Long,
        name: String,
        categoryId: Long?,
        unit: String,
        location: String
    ): OpOutcome {
        val cleanName = name.trim()
        val cleanUnit = unit.trim()
        if (cleanName.isEmpty()) return OpOutcome(false, "请填写名称")
        if (cleanUnit.isEmpty()) return OpOutcome(false, "请填写单位")
        return try {
            inTransaction {
                if (existsName(cleanName, id)) {
                    return@inTransaction OpOutcome(false, "已存在同名物品「$cleanName」")
                }
                val values = ContentValues().apply {
                    put("name", cleanName)
                    put("category_id", categoryId)
                    put("unit", cleanUnit)
                    put("location", location.trim())
                }
                val rows = db.update("item", values, "id=?", arrayOf(id.toString()))
                if (rows == 0) OpOutcome(false, "物品不存在")
                else OpOutcome(true, "已保存「$cleanName」", itemId = id)
            }
        } catch (e: Exception) {
            OpOutcome(false, "保存失败，请重试")
        }
    }

    fun deleteItem(id: Long): OpOutcome {
        return try {
            inTransaction {
                val item = getItem(id) ?: return@inTransaction OpOutcome(false, "物品不存在")
                db.delete("ledger", "item_id=?", arrayOf(id.toString()))
                check(db.delete("item", "id=?", arrayOf(id.toString())) == 1)
                OpOutcome(true, "已删除「${item.name}」")
            }
        } catch (e: Exception) {
            OpOutcome(false, "删除失败，请重试")
        }
    }

    // ---------------------------------------------------------------- 库存动作

    fun purchase(itemId: Long, amount: Long, date: String): OpOutcome =
        changeStock(itemId, StockAction.PURCHASE, amount, date)

    fun consume(itemId: Long, amount: Long, date: String): OpOutcome =
        changeStock(itemId, StockAction.CONSUME, amount, date)

    fun count(itemId: Long, actual: Long, date: String): OpOutcome =
        changeStock(itemId, StockAction.COUNT, actual, date)

    // 在同一事务内读取原值、校验并登记流水，避免并发提交覆盖前一次变动。
    private fun changeStock(itemId: Long, action: StockAction, amount: Long, date: String): OpOutcome {
        return try {
            inTransaction {
                val item = getItem(itemId) ?: return@inTransaction OpOutcome(false, "物品不存在")
                val problem = when (action) {
                    StockAction.PURCHASE -> StockRules.checkPurchase(item.stock, amount)
                    StockAction.CONSUME -> StockRules.checkConsume(item.stock, amount)
                    StockAction.COUNT -> StockRules.checkCount(item.stock, amount)
                    StockAction.ADD -> error("新增需先建立物品")
                }
                if (problem != null) {
                    return@inTransaction OpOutcome(
                        false, problemMessage(problem, item),
                        skipped = problem == StockRules.Problem.NO_CHANGE, itemId = itemId
                    )
                }
                val delta = when (action) {
                    StockAction.PURCHASE -> amount
                    StockAction.CONSUME -> -amount
                    StockAction.COUNT -> amount - item.stock
                    StockAction.ADD -> error("新增需先建立物品")
                }
                val remain = item.stock + delta
                val purchaseDate = if (action == StockAction.PURCHASE) date else item.purchaseDate
                val ledgerId = insertLedger(
                    itemId = itemId,
                    action = action,
                    delta = delta,
                    remain = remain,
                    bizDate = date,
                    prevStock = item.stock,
                    prevPurchaseDate = item.purchaseDate,
                    newPurchaseDate = purchaseDate
                )
                val values = ContentValues().apply {
                    put("stock", remain)
                    put("purchase_date", purchaseDate)
                    put("undo_ledger_id", ledgerId)
                    put("restore_shopping", action == StockAction.PURCHASE && item.shopping)
                    if (action == StockAction.PURCHASE) put("shopping", false)
                }
                check(db.update("item", values, "id=?", arrayOf(itemId.toString())) == 1)
                OpOutcome(
                    true,
                    "已${action.label}「${item.name}」${Formats.signed(delta)} ${item.unit}，库存 $remain ${item.unit}",
                    itemId = itemId,
                    ledgerId = ledgerId
                )
            }
        } catch (e: Exception) {
            OpOutcome(false, "保存失败，请重试")
        }
    }

    // ---------------------------------------------------------------- 流水与撤销

    /** 按录入顺序倒排，最近操作在最前 */
    fun ledgerOf(itemId: Long): List<LedgerRow> {
        val rows = mutableListOf<LedgerRow>()
        db.rawQuery(
            "SELECT $LEDGER_COLUMNS FROM ledger WHERE item_id = ? ORDER BY id DESC",
            arrayOf(itemId.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) rows.add(cursor.toLedgerRow())
        }
        return rows
    }

    fun ledgerById(itemId: Long, ledgerId: Long): LedgerRow? {
        db.rawQuery(
            "SELECT $LEDGER_COLUMNS FROM ledger WHERE id = ? AND item_id = ?",
            arrayOf(ledgerId.toString(), itemId.toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.toLedgerRow() else null
        }
    }

    fun ledgerCount(itemId: Long): Int {
        db.rawQuery("SELECT COUNT(*) FROM ledger WHERE item_id = ?", arrayOf(itemId.toString())).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    /**
     * 每件物品只允许撤销一步：只认 item.undo_ledger_id 指向的那一条。
     * 撤销成功后清空资格，直到下一笔有效变动重新开放。
     */
    fun undoPreview(itemId: Long): UndoPreview {
        val item = getItem(itemId) ?: return UndoPreview(false)
        val ledgerId = item.undoLedgerId ?: return UndoPreview(false)
        val row = ledgerById(itemId, ledgerId) ?: return UndoPreview(false)

        if (row.action == StockAction.ADD && ledgerCount(itemId) == 1) {
            return UndoPreview(
                available = true,
                removesItem = true,
                title = "撤销新增",
                detail = "将一并移除刚建立的物品「${item.name}」及其新增记录。",
                ledgerId = row.id
            )
        }

        val detail = buildString {
            append("「${item.name}」库存将从 ${item.stock} ${item.unit} 恢复为 ${row.prevStock} ${item.unit}")
            if (row.action == StockAction.PURCHASE && row.prevPurchaseDate != row.newPurchaseDate) {
                append("，购入日期恢复为 ${Formats.displayDate(row.prevPurchaseDate)}")
            }
            append("。")
        }
        return UndoPreview(
            available = true,
            title = "撤销最近一次${row.action.label}",
            detail = detail,
            ledgerId = row.id
        )
    }

    /**
     * 撤销指定的那一条流水。传入的流水 ID 必须仍是该物品当前可撤销的那一条，
     * 否则拒绝——旧提示不会撤销后续操作。
     */
    fun undo(itemId: Long, ledgerId: Long): OpOutcome {
        return try {
            inTransaction {
                val item = getItem(itemId) ?: return@inTransaction OpOutcome(false, "物品不存在")
                if (item.undoLedgerId != ledgerId) {
                    return@inTransaction OpOutcome(false, "没有可撤销的操作")
                }
                val row = ledgerById(itemId, ledgerId)
                    ?: return@inTransaction OpOutcome(false, "没有可撤销的操作")
                if (row.action == StockAction.ADD && ledgerCount(itemId) == 1) {
                    db.delete("ledger", "item_id=?", arrayOf(itemId.toString()))
                    db.delete("item", "id=?", arrayOf(itemId.toString()))
                    OpOutcome(true, "已撤销新增，「${item.name}」已移除", itemId = itemId)
                } else {
                    db.delete("ledger", "id=?", arrayOf(ledgerId.toString()))
                    val values = ContentValues().apply {
                        put("stock", row.prevStock)
                        put("purchase_date", row.prevPurchaseDate)
                        putNull("undo_ledger_id")
                        if (item.restoreShopping) put("shopping", true)
                        put("restore_shopping", false)
                    }
                    db.update("item", values, "id=?", arrayOf(itemId.toString()))
                    OpOutcome(
                        true,
                        "已撤销${row.action.label}，「${item.name}」库存恢复为 ${row.prevStock} ${item.unit}",
                        itemId = itemId
                    )
                }
            }
        } catch (e: Exception) {
            OpOutcome(false, "撤销失败，请重试")
        }
    }

    // ---------------------------------------------------------------- 分类

    fun categories(parent: String? = null): List<Category> {
        val sql = StringBuilder(
            "SELECT c.id, c.name, c.parent, COUNT(i.id) FROM category c " +
                "LEFT JOIN item i ON i.category_id = c.id WHERE 1=1"
        )
        val args = mutableListOf<String>()
        if (parent != null) {
            sql.append(" AND c.parent = ?")
            args.add(parent)
        }
        sql.append(" GROUP BY c.id, c.name, c.parent")
        val list = mutableListOf<Category>()
        db.rawQuery(sql.toString(), args.toTypedArray()).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(
                    Category(
                        id = cursor.getLong(0),
                        name = cursor.getString(1),
                        parent = cursor.getString(2),
                        itemCount = cursor.getInt(3)
                    )
                )
            }
        }
        return CategorySorter.sort(list)
    }

    fun addCategory(name: String, parent: String): OpOutcome {
        val clean = name.trim()
        if (clean.isEmpty()) return OpOutcome(false, "请填写分类名称")
        return try {
            val values = ContentValues().apply {
                put("name", clean)
                put("parent", parent)
            }
            val id = db.insertOrThrow("category", null, values)
            OpOutcome(true, "已新增分类「$clean」", itemId = id)
        } catch (e: SQLiteConstraintException) {
            OpOutcome(false, "「$parent」下已存在同名分类")
        } catch (e: Exception) {
            OpOutcome(false, "保存失败，请重试")
        }
    }

    fun renameCategory(id: Long, newName: String): OpOutcome {
        val clean = newName.trim()
        if (clean.isEmpty()) return OpOutcome(false, "请填写分类名称")
        return try {
            val values = ContentValues().apply { put("name", clean) }
            val rows = db.update("category", values, "id=?", arrayOf(id.toString()))
            if (rows <= 0) OpOutcome(false, "分类不存在") else OpOutcome(true, "已重命名为「$clean」", itemId = id)
        } catch (e: SQLiteConstraintException) {
            OpOutcome(false, "同级下已存在同名分类")
        } catch (e: Exception) {
            OpOutcome(false, "保存失败，请重试")
        }
    }

    /** 重新核对分类使用情况，防止按旧列表中的空分类状态误删在用分类。 */
    fun deleteCategory(id: Long, transferToId: Long?): OpOutcome {
        if (transferToId == id) return OpOutcome(false, "不能转移到自身")
        return try {
            inTransaction {
                val all = categories()
                val category = all.firstOrNull { it.id == id }
                    ?: return@inTransaction OpOutcome(false, "分类不存在")
                if (category.itemCount > 0) {
                    if (all.none { it.id == transferToId }) {
                        return@inTransaction OpOutcome(false, "请先选择可用的转移分类")
                    }
                    val values = ContentValues().apply { put("category_id", transferToId) }
                    check(db.update("item", values, "category_id=?", arrayOf(id.toString())) == category.itemCount)
                }
                check(db.delete("category", "id=?", arrayOf(id.toString())) == 1)
                OpOutcome(true, "已删除分类「${category.name}」")
            }
        } catch (e: Exception) {
            OpOutcome(false, "删除失败，请重试")
        }
    }

    // ---------------------------------------------------------------- 内部工具

    /** 释放数据库连接（测试与进程退出时使用） */
    fun close() {
        ioExecutor.shutdown()
        helper.close()
    }

    private fun problemMessage(problem: StockRules.Problem, item: Item?): String = when (problem) {
        StockRules.Problem.INVALID_INPUT -> "请输入 0 到 ${Rules.MAX_QTY} 之间的整数"
        StockRules.Problem.NOT_POSITIVE -> "请输入大于 0 的整数"
        StockRules.Problem.OVERFLOW -> "超出可存储范围"
        StockRules.Problem.OVER_STOCK -> "最多可消耗 ${item?.stock ?: 0} ${item?.unit ?: ""}"
        StockRules.Problem.NO_CHANGE -> "「${item?.name ?: ""}」库存无变化，未写入"
    }

    private fun <T> inTransaction(block: () -> T): T {
        val database = db
        database.beginTransaction()
        try {
            val result = block()
            database.setTransactionSuccessful()
            return result
        } finally {
            database.endTransaction()
        }
    }

    private fun insertLedger(
        itemId: Long,
        action: StockAction,
        delta: Long,
        remain: Long,
        bizDate: String,
        prevStock: Long,
        prevPurchaseDate: String?,
        newPurchaseDate: String?
    ): Long {
        val values = ContentValues().apply {
            put("item_id", itemId)
            put("action", action.label)
            put("delta", delta)
            put("remain", remain)
            put("biz_date", bizDate)
            put("prev_stock", prevStock)
            put("prev_purchase_date", prevPurchaseDate)
            put("new_purchase_date", newPurchaseDate)
        }
        return db.insertOrThrow("ledger", null, values)
    }

    /** 写入流水后开放一次撤销：指向刚写入的这一条 */
    private fun setUndoLedgerId(itemId: Long, ledgerId: Long) {
        val values = ContentValues().apply { put("undo_ledger_id", ledgerId) }
        db.update("item", values, "id=?", arrayOf(itemId.toString()))
    }

    private fun Cursor.toItem(): Item = Item(
        id = getLong(0),
        name = getString(1),
        categoryId = if (isNull(2)) null else getLong(2),
        categoryName = if (isNull(3)) null else getString(3),
        categoryParent = if (isNull(4)) null else getString(4),
        stock = getLong(5),
        unit = getString(6) ?: "",
        location = if (isNull(7)) "" else getString(7),
        purchaseDate = if (isNull(8)) null else getString(8),
        undoLedgerId = if (isNull(9)) null else getLong(9),
        shopping = getInt(10) == 1,
        restoreShopping = getInt(11) == 1
    )

    private fun Cursor.toLedgerRow(): LedgerRow = LedgerRow(
        id = getLong(0),
        itemId = getLong(1),
        action = StockAction.fromLabel(getString(2)) ?: StockAction.COUNT,
        delta = getLong(3),
        remain = getLong(4),
        bizDate = getString(5) ?: "",
        prevStock = getLong(6),
        prevPurchaseDate = if (isNull(7)) null else getString(7),
        newPurchaseDate = if (isNull(8)) null else getString(8)
    )

    private fun escapeLike(input: String): String =
        input.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    companion object {
        private const val ITEM_COLUMNS =
            "i.id, i.name, i.category_id, c.name, c.parent, i.stock, i.unit, i.location, " +
                "i.purchase_date, i.undo_ledger_id, i.shopping, i.restore_shopping"

        private const val LEDGER_COLUMNS =
            "id, item_id, action, delta, remain, biz_date, prev_stock, prev_purchase_date, new_purchase_date"

        @Volatile
        private var instance: InventoryRepository? = null

        fun get(context: Context): InventoryRepository =
            instance ?: synchronized(this) {
                instance ?: InventoryRepository(context).also { instance = it }
            }
    }
}
