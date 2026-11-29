package com.group11.hometide.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.group11.hometide.data.local.entity.AiStatus
import com.group11.hometide.data.local.entity.Feedback
import com.group11.hometide.data.local.entity.FeedbackCategory
import com.group11.hometide.data.local.entity.Sentiment
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** v4→v5（TC-25）：由 Room 實際執行 migration 並驗證 schema，既有回饋保留。用獨立的測試檔，不碰 hometide.db */
// 退回 v4 用到 DROP COLUMN（SQLite 3.35，API 34 起）
@SdkSuppress(minSdkVersion = 34)
@RunWith(AndroidJUnit4::class)
class FeedbackMigrationTest {

    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    @Before
    @After
    fun clean() {
        ctx.deleteDatabase(NAME)
    }

    private fun open() = Room.databaseBuilder(ctx, AppDatabase::class.java, NAME).addMigrations(AppDatabase.MIGRATION_4_5).build()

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

    private companion object {
        const val NAME = "migration_test.db"
    }
}
