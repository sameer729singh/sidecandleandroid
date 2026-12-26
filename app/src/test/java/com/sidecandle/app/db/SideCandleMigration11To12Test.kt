package com.sidecandle.app.db

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SideCandleMigration11To12Test {

    @Test
    fun `migration 11 to 12 creates all 8 new tables and preserves trade history`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_11_12_test.db"
        ctx.deleteDatabase(dbName)

        val callback = object : SupportSQLiteOpenHelper.Callback(11) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `trade_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `instrument` TEXT NOT NULL,
                        `side` TEXT NOT NULL,
                        `lotSize` REAL NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("INSERT INTO `trade_history` (`instrument`, `side`, `lotSize`) VALUES ('XAUUSD', 'BUY', 0.05)")
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(dbName)
                .callback(callback)
                .build()
        )
        val db = helper.writableDatabase
        SideCandleDatabase.MIGRATION_11_12.migrate(db)

        val expectedTables = listOf(
            "broker_accounts",
            "credentials_metadata",
            "open_positions_cache",
            "pending_orders_cache",
            "trading_settings",
            "server_status",
            "service_events",
            "error_logs"
        )
        for (table in expectedTables) {
            db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='$table'").use { cursor ->
                assertTrue("Missing table $table after MIGRATION_11_12", cursor.moveToFirst())
            }
        }

        db.query("SELECT COUNT(*) FROM `trade_history` WHERE `instrument` = 'XAUUSD'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
        helper.close()
        ctx.deleteDatabase(dbName)
    }
}
