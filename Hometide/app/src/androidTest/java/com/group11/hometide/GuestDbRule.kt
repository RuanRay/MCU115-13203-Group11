package com.group11.hometide

import android.database.Cursor
import androidx.test.core.app.ApplicationProvider
import org.junit.Assume.assumeTrue
import org.junit.rules.ExternalResource

/**
 * 給會寫真正資料庫的測試：會員登入時整個略過（不碰會員資料）；訪客時先備份 [TABLES]，測完放回。
 * 2026-11-30 曾在會員登入的模擬器上把假車站、假票價留在真正的快取裡。
 */
class GuestDbRule : ExternalResource() {

    private val db get() = ApplicationProvider.getApplicationContext<HometideApp>().container.database.openHelper.writableDatabase
    private var saved = emptyMap<String, List<Map<String, Any?>>>()

    override fun before() {
        val auth = ApplicationProvider.getApplicationContext<HometideApp>().container.authRepository
        assumeTrue("只在沒有登入的專用模擬器執行", auth.currentUid == null)
        saved = TABLES.associateWith { table -> db.query("SELECT * FROM $table").use { c -> List(c.count) { c.moveToNext(); c.row() } } }
    }

    override fun after() {
        if (saved.isEmpty()) return
        db.beginTransaction()
        try {
            saved.forEach { (table, rows) ->
                db.execSQL("DELETE FROM $table")
                rows.forEach { r -> db.execSQL("INSERT INTO $table (${r.keys.joinToString()}) VALUES (${r.keys.joinToString { "?" }})", r.values.toTypedArray()) }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun Cursor.row(): Map<String, Any?> = columnNames.withIndex().associate { (i, name) ->
        name to when (getType(i)) {
            Cursor.FIELD_TYPE_NULL -> null
            Cursor.FIELD_TYPE_INTEGER -> getLong(i)
            Cursor.FIELD_TYPE_FLOAT -> getDouble(i)
            else -> getString(i)
        }
    }

    private companion object {
        val TABLES = listOf("station", "timetable_cache", "fare_cache")
    }
}
