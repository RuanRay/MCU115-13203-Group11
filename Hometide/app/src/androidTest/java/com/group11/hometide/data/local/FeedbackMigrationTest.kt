package com.group11.hometide.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.group11.hometide.data.local.entity.AiStatus
import com.group11.hometide.data.local.entity.FareCache
import com.group11.hometide.data.local.entity.FareClass
import com.group11.hometide.data.local.entity.Feedback
import com.group11.hometide.data.local.entity.FeedbackCategory
import com.group11.hometide.data.local.entity.Operator
import com.group11.hometide.data.local.entity.SearchHistory
import com.group11.hometide.data.local.entity.SearchSource
import com.group11.hometide.data.local.entity.Sentiment
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** v4→v5（TC-25）與 v3→v4（CR-01）：由 Room 實際執行 migration 並驗證 schema，既有資料保留。用獨立的測試檔，不碰 hometide.db */
// 退回舊版用到 DROP COLUMN（SQLite 3.35，API 34 起）
@SdkSuppress(minSdkVersion = 34)
@RunWith(AndroidJUnit4::class)
class FeedbackMigrationTest {

    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    @Before
    @After
    fun clean() {
        ctx.deleteDatabase(NAME)
    }

    private fun open() = Room.databaseBuilder(ctx, AppDatabase::class.java, NAME)
        .addMigrations(AppDatabase.MIGRATION_3_4, AppDatabase.MIGRATION_4_5).build()

    private fun row(content: String, synced: Boolean) = Feedback(
        uid = null, deviceId = "d", rating = 5, category = FeedbackCategory.BUG, content = content, attachUsage = true,
        aiStatus = AiStatus.PENDING, appVersion = "1.0", createdAt = 1, synced = synced,
    )

    @Test
    fun v4ToV5_keepsRows_andBackfillQueriesWork() {
        runBlocking {
            open().apply {
                feedbackDao().insert(row("old", synced = true))
                feedbackDao().insert(row("waiting", synced = false))
                close()
            }
            // 退回 v4：移除 remote_id、版本改 4
            SQLiteDatabase.openDatabase(ctx.getDatabasePath(NAME).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.execSQL("ALTER TABLE feedback DROP COLUMN remote_id")
                db.version = 4
            }
            val db = open()
            val dao = db.feedbackDao()
            assertEquals("old", dao.get(1)?.content)
            assertNull(dao.get(1)?.remoteId)
            assertEquals(listOf("waiting"), dao.unsynced(200).map { it.content })

            dao.markUploaded(listOf(2), mapOf(2L to "doc2"))
            assertEquals(0, dao.toBackfill().size) // AI 還沒完成
            dao.updateAi(2, FeedbackCategory.OTHER, Sentiment.NEUTRAL, "摘要", AiStatus.DONE)
            assertEquals(listOf("doc2"), dao.toBackfill().map { it.remoteId })
            dao.setRemoteId(2, null)
            assertEquals(0, dao.toBackfill().size)
            db.close()
        }
    }

    /** v3→v4：查詢紀錄保留、passengers_json 為 NULL、fare_cache 清空（再升到 v5 讓 Room 驗證 schema） */
    @Test
    fun v3ToV4_keepsHistory_addsNullPassengers_clearsFares() {
        runBlocking {
            open().apply {
                searchHistoryDao().insert(SearchHistory(0, "u1", Operator.TRA, "1080", "4220", "2026-11-18", SearchSource.FAVORITE, 123, null))
                fareDao().insertAll(listOf(FareCache(Operator.TRA, "1080", "4220", "3", FareClass.ADULT, 826, fetchedAt = 1)))
                close()
            }
            // 退回 v3：移除 v4、v5 加的欄位、版本改 3
            SQLiteDatabase.openDatabase(ctx.getDatabasePath(NAME).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.execSQL("ALTER TABLE feedback DROP COLUMN remote_id")
                db.execSQL("ALTER TABLE search_history DROP COLUMN passengers_json")
                db.version = 3
                assertEquals(1, db.count("search_history")) // 升級前確實有資料，清空的檢查才有意義
                assertEquals(1, db.count("fare_cache"))
            }
            val db = open()
            db.query("SELECT uid, operator, origin_id, dest_id, travel_date, source, searched_at, passengers_json FROM search_history", null).use { c ->
                assertEquals(1, c.count)
                c.moveToFirst()
                assertEquals(listOf("u1", "TRA", "1080", "4220", "2026-11-18", "FAVORITE", "123", null), List(8) { c.getString(it) })
            }
            db.query("SELECT COUNT(*) FROM fare_cache", null).use { c ->
                c.moveToFirst()
                assertEquals(0, c.getInt(0))
            }
            db.close()
        }
    }

    private fun SQLiteDatabase.count(table: String) = rawQuery("SELECT COUNT(*) FROM $table", null).use { it.moveToFirst(); it.getInt(0) }

    private companion object {
        const val NAME = "migration_test.db"
    }
}
