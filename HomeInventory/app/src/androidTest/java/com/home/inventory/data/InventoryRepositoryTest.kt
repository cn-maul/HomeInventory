package com.home.inventory.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 库存、流水与撤销的回归测试。
 * 使用独立数据库文件，不触碰真实数据；需要设备或模拟器（androidTest）。
 */
@RunWith(AndroidJUnit4::class)
class InventoryRepositoryTest {

    private lateinit var context: Context
    private lateinit var dbName: String
    private lateinit var repo: InventoryRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = "test_${System.nanoTime()}.db"
        repo = InventoryRepository(context, dbName)
    }

    @After
    fun tearDown() {
        repo.close()
        context.deleteDatabase(dbName)
    }

    private fun addEgg(stock: Long = 22L, date: String? = "2026-01-10"): Long =
        repo.addItem("鸡蛋", null, "个", "冰箱", stock, date).itemId

    // ------------------------------------------------------------ 场景 1

    @Test
    fun eggLifecycleMatchesPlanExample() {
        val id = addEgg(22)
        assertEquals(22L, repo.getItem(id)!!.stock)

        assertTrue(repo.consume(id, 2, "2026-01-11").success)
        assertEquals(20L, repo.getItem(id)!!.stock)

        assertTrue(repo.purchase(id, 5, "2026-01-12").success)
        assertEquals(25L, repo.getItem(id)!!.stock)

        assertTrue(repo.count(id, 18, "2026-01-18").success)
        assertEquals(18L, repo.getItem(id)!!.stock)

        val rows = repo.ledgerOf(id)
        assertEquals(4, rows.size)
        assertEquals(StockAction.COUNT, rows[0].action)
        assertEquals(-7L, rows[0].delta)
        assertEquals(18L, rows[0].remain)
        assertEquals(StockAction.PURCHASE, rows[1].action)
        assertEquals(5L, rows[1].delta)
        assertEquals(25L, rows[1].remain)
        assertEquals(StockAction.CONSUME, rows[2].action)
        assertEquals(-2L, rows[2].delta)
        assertEquals(20L, rows[2].remain)
        assertEquals(StockAction.ADD, rows[3].action)
        assertEquals(22L, rows[3].delta)
        assertEquals(22L, rows[3].remain)
    }

    @Test
    fun sameDayOperationsKeepInsertionOrder() {
        val id = addEgg(10)
        repo.consume(id, 1, "2026-01-11")
        repo.consume(id, 2, "2026-01-11")
        val rows = repo.ledgerOf(id)
        // 最近录入的排最前
        assertEquals(-2L, rows[0].delta)
        assertEquals(-1L, rows[1].delta)
        assertEquals(7L, repo.getItem(id)!!.stock)
    }

    // ------------------------------------------------------------ 场景 2

    @Test
    fun countSkipsNoChangeThenRecordsChanges() {
        val id = addEgg(18)

        val same = repo.count(id, 18, "2026-01-19")
        assertTrue(same.skipped)
        assertFalse(same.success)
        assertEquals(1, repo.ledgerOf(id).size)

        assertTrue(repo.count(id, 21, "2026-01-20").success)
        assertTrue(repo.count(id, 0, "2026-01-21").success)

        val rows = repo.ledgerOf(id)
        assertEquals(3, rows.size)
        assertEquals(-21L, rows[0].delta)
        assertEquals(0L, rows[0].remain)
        assertEquals(3L, rows[1].delta)
        assertEquals(21L, rows[1].remain)
    }

    @Test
    fun zeroStockSortsLastAndStaysSearchable() {
        val egg = addEgg(0)
        repo.addItem("牛奶", null, "盒", "", 3, null)

        val all = repo.queryItems()
        assertEquals(egg, all.last().id)
        assertTrue(all.last().isZero)

        val searched = repo.queryItems("鸡")
        assertEquals(1, searched.size)
        assertEquals(egg, searched[0].id)

        assertTrue(repo.purchase(egg, 2, "2026-01-22").success)
        val after = repo.queryItems()
        assertEquals(egg, after.first().id)
    }

    // ------------------------------------------------------------ 场景 3

    @Test
    fun invalidInputKeepsStockAndLedger() {
        val id = addEgg(5)
        val before = repo.ledgerOf(id).size

        assertFalse(repo.consume(id, 6, "2026-01-12").success)
        assertFalse(repo.consume(id, 0, "2026-01-12").success)
        assertFalse(repo.consume(id, -1, "2026-01-12").success)
        assertFalse(repo.purchase(id, 0, "2026-01-12").success)
        assertFalse(repo.purchase(id, Rules.MAX_QTY, "2026-01-12").success)
        assertFalse(repo.count(id, Rules.MAX_QTY + 1, "2026-01-12").success)
        assertFalse(repo.addItem("鸡蛋", null, "个", "", -1, null).success)

        assertEquals(5L, repo.getItem(id)!!.stock)
        assertEquals(before, repo.ledgerOf(id).size)
    }

    // ------------------------------------------------------------ 场景 4：每件物品只允许撤销一步

    @Test
    fun undoIsLimitedToOneStep() {
        val id = addEgg(20)
        repo.purchase(id, 10, "2026-01-12")
        repo.consume(id, 5, "2026-01-13")
        assertEquals(25L, repo.getItem(id)!!.stock)

        val preview = repo.undoPreview(id)
        assertTrue(preview.available)
        assertEquals("撤销最近一次消耗", preview.title)
        assertTrue(preview.detail.contains("恢复为 30"))

        assertTrue(repo.undo(id, preview.ledgerId).success)
        assertEquals(30L, repo.getItem(id)!!.stock)

        // 撤销后不再有资格：不能连着往前撤
        assertFalse(repo.undoPreview(id).available)
        assertFalse(repo.undo(id, preview.ledgerId).success)
        assertEquals(30L, repo.getItem(id)!!.stock)
        assertEquals(2, repo.ledgerOf(id).size)

        // 下一笔有效变动重新开放一次撤销
        repo.consume(id, 1, "2026-01-14")
        val reopened = repo.undoPreview(id)
        assertTrue(reopened.available)
        assertTrue(repo.undo(id, reopened.ledgerId).success)
        assertEquals(30L, repo.getItem(id)!!.stock)
    }

    @Test
    fun undoRestoresPurchaseDate() {
        val id = addEgg(10, "2026-01-10")
        repo.purchase(id, 5, "2026-02-01")
        assertEquals("2026-02-01", repo.getItem(id)!!.purchaseDate)

        val preview = repo.undoPreview(id)
        assertTrue(preview.detail.contains("2026-1-10"))
        assertTrue(repo.undo(id, preview.ledgerId).success)
        assertEquals("2026-01-10", repo.getItem(id)!!.purchaseDate)
        assertEquals(10L, repo.getItem(id)!!.stock)
    }

    @Test
    fun undoQualificationIsPerItem() {
        val egg = addEgg(10)
        val milk = repo.addItem("牛奶", null, "盒", "", 4, null).itemId

        repo.purchase(egg, 2, "2026-01-12")
        repo.consume(milk, 1, "2026-01-12")

        val eggPreview = repo.undoPreview(egg)
        val milkPreview = repo.undoPreview(milk)
        assertTrue(eggPreview.available)
        assertTrue(milkPreview.available)

        assertTrue(repo.undo(egg, eggPreview.ledgerId).success)
        assertEquals(10L, repo.getItem(egg)!!.stock)
        assertFalse(repo.undoPreview(egg).available)

        // 牛奶的撤销资格和记录不受影响
        assertTrue(repo.undoPreview(milk).available)
        assertEquals(2, repo.ledgerOf(milk).size)
        assertTrue(repo.undo(milk, milkPreview.ledgerId).success)
        assertEquals(4L, repo.getItem(milk)!!.stock)
    }

    @Test
    fun undoOfFreshAddRemovesItem() {
        val id = addEgg(5)
        val preview = repo.undoPreview(id)
        assertTrue(preview.available)
        assertTrue(preview.removesItem)

        assertTrue(repo.undo(id, preview.ledgerId).success)
        assertNull(repo.getItem(id))
        assertEquals(0, repo.ledgerOf(id).size)
    }

    @Test
    fun undoOfAddAfterLaterChangesOnlyRevertsLatest() {
        val id = addEgg(5)
        repo.purchase(id, 3, "2026-01-12")
        val preview = repo.undoPreview(id)
        assertTrue(preview.available)
        assertFalse(preview.removesItem)

        assertTrue(repo.undo(id, preview.ledgerId).success)
        assertEquals(5L, repo.getItem(id)!!.stock)
        assertEquals(1, repo.ledgerOf(id).size)
    }

    @Test
    fun noChangeCountKeepsUndoQualification() {
        val id = addEgg(18)
        repo.purchase(id, 2, "2026-01-12")
        val before = repo.undoPreview(id)
        assertTrue(before.available)

        assertTrue(repo.count(id, 20, "2026-01-13").skipped)

        val after = repo.undoPreview(id)
        assertEquals(before.ledgerId, after.ledgerId)
        assertEquals(2, repo.ledgerOf(id).size)
    }

    @Test
    fun staleLedgerIdCannotUndoLaterOperation() {
        val id = addEgg(10)
        repo.purchase(id, 2, "2026-01-12")
        val first = repo.undoPreview(id)

        // 提示还在，但用户已经又做了一笔：旧提示不得撤销后续操作
        repo.consume(id, 1, "2026-01-13")
        assertFalse(repo.undo(id, first.ledgerId).success)
        assertEquals(11L, repo.getItem(id)!!.stock)
        assertEquals(3, repo.ledgerOf(id).size)
    }

    @Test
    fun undoStateSurvivesRestart() {
        val id = addEgg(20)
        repo.purchase(id, 10, "2026-01-12")
        val preview = repo.undoPreview(id)
        assertTrue(repo.undo(id, preview.ledgerId).success)

        repo.close()
        repo = InventoryRepository(context, dbName)

        assertEquals(20L, repo.getItem(id)!!.stock)
        assertFalse(repo.undoPreview(id).available)
    }

    // ------------------------------------------------------------ 分类

    @Test
    fun deleteCategoryTransfersItemsInOneTransaction() {
        val dairy = repo.addCategory("蛋奶", Rules.LEVEL_FOOD).itemId
        val veggie = repo.addCategory("果蔬", Rules.LEVEL_FOOD).itemId
        val egg = repo.addItem("鸡蛋", dairy, "个", "冰箱", 22, "2026-01-10").itemId
        val milk = repo.addItem("牛奶", dairy, "盒", "冰箱", 4, null).itemId

        assertTrue(repo.deleteCategory(dairy, veggie).success)
        assertEquals(veggie, repo.getItem(egg)!!.categoryId)
        assertEquals(veggie, repo.getItem(milk)!!.categoryId)
        assertEquals(22L, repo.getItem(egg)!!.stock)
        assertEquals(1, repo.ledgerOf(egg).size)
        assertTrue(repo.categories().none { it.id == dairy })
    }

    @Test
    fun deleteCategoryRejectsSelfTransfer() {
        val dairy = repo.addCategory("蛋奶", Rules.LEVEL_FOOD).itemId
        repo.addItem("鸡蛋", dairy, "个", "", 1, null)
        assertFalse(repo.deleteCategory(dairy, dairy).success)
        assertTrue(repo.categories().any { it.id == dairy })
    }

    @Test
    fun duplicateCategoryNameIsRejected() {
        repo.addCategory("蛋奶", Rules.LEVEL_FOOD)
        assertFalse(repo.addCategory("蛋奶", Rules.LEVEL_FOOD).success)
        // 不同一级分类下同名允许
        assertTrue(repo.addCategory("蛋奶", Rules.LEVEL_DAILY).success)
    }

    @Test
    fun updateItemInfoKeepsStockAndHistory() {
        val id = addEgg(10)
        assertTrue(repo.updateItemInfo(id, "土鸡蛋", null, "枚", "冷藏室").success)
        val item = repo.getItem(id)!!
        assertEquals("土鸡蛋", item.name)
        assertEquals("枚", item.unit)
        assertEquals("冷藏室", item.location)
        assertEquals(10L, item.stock)
        assertEquals(1, repo.ledgerOf(id).size)
    }

    @Test
    fun duplicateItemNameIsRejected() {
        addEgg(1)
        assertFalse(repo.addItem("鸡蛋", null, "个", "", 5, null).success)
    }

    // ------------------------------------------------------------ 旧库升级

    @Test
    fun concurrentPurchasesPreserveEveryChange() {
        val id = addEgg(0)
        val pool = Executors.newFixedThreadPool(4)
        try {
            val results = List(12) {
                pool.submit<Boolean> { repo.purchase(id, 1, "2026-01-12").success }
            }
            results.forEach { assertTrue(it.get(10, TimeUnit.SECONDS)) }
            assertEquals(12L, repo.getItem(id)!!.stock)
            assertEquals((12L downTo 0L).toList(), repo.ledgerOf(id).map { it.remain })
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun failedStockUpdateRollsBackLedgerAndAllowsRetry() {
        val id = addEgg(3)
        val original = repo.getItem(id)
        InventoryDb(context, dbName).use { helper ->
            val db = helper.writableDatabase
            db.execSQL("CREATE TRIGGER stop_update BEFORE UPDATE OF stock ON item " +
                "BEGIN SELECT RAISE(ABORT, 'test failure'); END")
            assertFalse(repo.purchase(id, 2, "2026-01-12").success)
            assertEquals(original, repo.getItem(id))
            assertEquals(1, repo.ledgerCount(id))
            db.execSQL("DROP TRIGGER stop_update")
        }
        assertTrue(repo.purchase(id, 2, "2026-01-12").success)
        assertEquals(5L, repo.getItem(id)!!.stock)
        assertEquals(2, repo.ledgerCount(id))
    }

    @Test
    fun newerDatabaseIsPreservedWhenOpenIsRejected() {
        val id = addEgg(12)
        repo.close()
        val path = context.getDatabasePath(dbName)
        SQLiteDatabase.openOrCreateDatabase(path, null).use { it.version = InventoryDb.DB_VERSION + 1 }
        InventoryDb(context, dbName).use { helper ->
            try {
                helper.writableDatabase
                throw AssertionError("不应重建新版数据库")
            } catch (_: SQLiteException) {
                // 验证拒绝打开后原始版本和数据仍在。
            }
        }
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            assertEquals(InventoryDb.DB_VERSION + 1, db.version)
            db.rawQuery("SELECT stock, remain FROM item JOIN ledger ON item.id = ledger.item_id WHERE item.id = ?",
                arrayOf(id.toString())).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(12L, cursor.getLong(0))
                assertEquals(12L, cursor.getLong(1))
            }
        }
    }

    @Test
    fun inUseCategoryRequiresExistingDestination() {
        val source = repo.addCategory("蛋奶", Rules.LEVEL_FOOD).itemId
        val id = repo.addItem("牛奶", source, "盒", "", 4, null).itemId
        assertFalse(repo.deleteCategory(source, null).success)
        assertFalse(repo.deleteCategory(source, source + 1).success)
        assertEquals(source, repo.getItem(id)!!.categoryId)
        assertEquals(1, repo.categories().single().itemCount)
    }

    @Test
    fun legacyDatabaseUpgradeKeepsOneUndoStep() {
        val legacyName = "legacy_${System.nanoTime()}.db"
        val path = context.getDatabasePath(legacyName)
        path.parentFile?.mkdirs()

        // 手工造一个版本 1 的库
        val legacy = SQLiteDatabase.openOrCreateDatabase(path, null)
        legacy.execSQL(
            "CREATE TABLE category (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, " +
                "parent TEXT NOT NULL, UNIQUE (name, parent))"
        )
        legacy.execSQL(
            "CREATE TABLE item (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, " +
                "category_id INTEGER, stock INTEGER NOT NULL DEFAULT 0, unit TEXT NOT NULL, " +
                "location TEXT NOT NULL DEFAULT '', purchase_date TEXT)"
        )
        legacy.execSQL(
            "CREATE TABLE ledger (id INTEGER PRIMARY KEY AUTOINCREMENT, item_id INTEGER NOT NULL, " +
                "action TEXT NOT NULL, delta INTEGER NOT NULL, remain INTEGER NOT NULL, " +
                "biz_date TEXT NOT NULL, prev_stock INTEGER NOT NULL, prev_purchase_date TEXT, " +
                "new_purchase_date TEXT)"
        )
        legacy.execSQL("INSERT INTO item (name, stock, unit) VALUES ('鸡蛋', 25, '个')")
        val itemId = legacy.rawQuery("SELECT last_insert_rowid()", null).use { cursor ->
            cursor.moveToFirst()
            cursor.getLong(0)
        }
        legacy.execSQL(
            "INSERT INTO ledger (item_id, action, delta, remain, biz_date, prev_stock) " +
                "VALUES ($itemId, '新增', 22, 22, '2026-01-10', 0)"
        )
        legacy.execSQL(
            "INSERT INTO ledger (item_id, action, delta, remain, biz_date, prev_stock, " +
                "prev_purchase_date, new_purchase_date) " +
                "VALUES ($itemId, '购入', 3, 25, '2026-01-12', 22, '2026-01-10', '2026-01-12')"
        )
        legacy.version = 1
        legacy.close()

        val upgraded = InventoryRepository(context, legacyName)
        try {
            val item = upgraded.getItem(itemId)!!
            assertEquals(25L, item.stock)
            assertNotNull(item.undoLedgerId)

            val preview = upgraded.undoPreview(itemId)
            assertTrue(preview.available)
            assertEquals("撤销最近一次购入", preview.title)

            assertTrue(upgraded.undo(itemId, preview.ledgerId).success)
            assertEquals(22L, upgraded.getItem(itemId)!!.stock)
            assertEquals("2026-01-10", upgraded.getItem(itemId)!!.purchaseDate)
            assertFalse(upgraded.undoPreview(itemId).available)
        } finally {
            upgraded.close()
            context.deleteDatabase(legacyName)
        }
    }

    @Test
    fun backupRoundTripPreservesHistoryAndShoppingState() {
        val categoryId = repo.addCategory("蛋奶", Rules.LEVEL_FOOD).itemId
        val itemId = repo.addItem("鸡蛋", categoryId, "个", "冰箱", 12, "2026-01-10").itemId
        assertTrue(repo.setShopping(itemId, true))
        assertTrue(repo.purchase(itemId, 3, "2026-01-12").success)
        assertFalse(repo.getItem(itemId)!!.shopping)
        val backup = repo.exportBackup()
        assertEquals(1, repo.importBackup(backup).first)
        val restored = repo.getItem(itemId)!!
        assertEquals(15L, restored.stock)
        assertTrue(restored.shopping.not())
        assertEquals(2, repo.ledgerCount(itemId))
        assertTrue(repo.undo(itemId, restored.undoLedgerId!!).success)
        assertTrue(repo.getItem(itemId)!!.shopping)
    }

    @Test
    fun invalidBackupDoesNotReplaceCurrentData() {
        val id = addEgg(9)
        val original = repo.exportBackup()
        val invalid = original.replace("\"stock\": 9", "\"stock\": 999999999999")
        try {
            repo.importBackup(invalid)
            throw AssertionError("无效备份应被拒绝")
        } catch (_: IllegalArgumentException) {
            assertEquals(9L, repo.getItem(id)!!.stock)
        }
    }

    @Test
    fun shoppingPurchaseAutomaticallyClearsAndUndoRestoresFlag() {
        val id = addEgg(2)
        assertTrue(repo.setShopping(id, true))
        assertEquals(1, repo.queryItems(shoppingOnly = true).size)
        assertTrue(repo.purchase(id, 4, "2026-01-12").success)
        assertTrue(repo.queryItems(shoppingOnly = true).isEmpty())
        val item = repo.getItem(id)!!
        assertTrue(repo.undo(id, item.undoLedgerId!!).success)
        assertTrue(repo.getItem(id)!!.shopping)
    }
}
