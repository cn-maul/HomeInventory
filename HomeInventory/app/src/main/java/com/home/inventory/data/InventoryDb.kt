package com.home.inventory.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * 系统 SQLite + SQLiteOpenHelper。
 * 三张表：二级分类、物品、库存流水。库存与流水在同一事务中提交。
 *
 * 版本 2：item 增加 undo_ledger_id，记录该物品当前允许撤销的那一条流水。
 * 旧库升级时把每件物品的最新流水填进该列，升级后仍保留一步撤销。
 */
class InventoryDb(context: Context, dbName: String = DB_NAME) :
    SQLiteOpenHelper(context, dbName, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE category (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                parent TEXT NOT NULL,
                UNIQUE (name, parent)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE item (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                category_id INTEGER,
                stock INTEGER NOT NULL DEFAULT 0,
                unit TEXT NOT NULL,
                location TEXT NOT NULL DEFAULT '',
                purchase_date TEXT,
                undo_ledger_id INTEGER,
                shopping INTEGER NOT NULL DEFAULT 0,
                restore_shopping INTEGER NOT NULL DEFAULT 0,
                FOREIGN KEY (category_id) REFERENCES category(id) ON DELETE SET NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE ledger (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                item_id INTEGER NOT NULL,
                action TEXT NOT NULL,
                delta INTEGER NOT NULL,
                remain INTEGER NOT NULL,
                biz_date TEXT NOT NULL,
                prev_stock INTEGER NOT NULL,
                prev_purchase_date TEXT,
                new_purchase_date TEXT,
                FOREIGN KEY (item_id) REFERENCES item(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )

        db.execSQL("CREATE INDEX idx_item_category ON item(category_id)")
        db.execSQL("CREATE INDEX idx_ledger_item ON ledger(item_id, id DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE item ADD COLUMN undo_ledger_id INTEGER")
            // 旧库升级：每件物品保留最近一条流水作为唯一可撤销的一步
            db.execSQL(
                """
                UPDATE item SET undo_ledger_id = (
                    SELECT MAX(l.id) FROM ledger l WHERE l.item_id = item.id
                )
                """.trimIndent()
            )
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE item ADD COLUMN shopping INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE item ADD COLUMN restore_shopping INTEGER NOT NULL DEFAULT 0")
        }
    }

    // 沿用 SQLiteOpenHelper 默认的降级保护，拒绝打开新版库并保留全部原始数据。
    companion object {
        const val DB_NAME = "home_inventory.db"
        const val DB_VERSION = 3
    }
}
