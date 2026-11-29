package com.group11.hometide.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.group11.hometide.data.local.entity.AiStatus
import com.group11.hometide.data.local.entity.Feedback
import com.group11.hometide.data.local.entity.FeedbackCategory
import com.group11.hometide.data.local.entity.Sentiment

@Dao
interface FeedbackDao {

    @Insert
    suspend fun insert(feedback: Feedback): Long

    @Query("SELECT * FROM feedback WHERE id = :id")
    suspend fun get(id: Long): Feedback?

    /** FR-FB-03：寫回 AI 結果（失敗時只改 ai_status） */
    @Query("UPDATE feedback SET ai_category = :category, ai_sentiment = :sentiment, ai_summary = :summary, ai_status = :status WHERE id = :id")
    suspend fun updateAi(id: Long, category: FeedbackCategory?, sentiment: Sentiment?, summary: String?, status: AiStatus)

    @Query("SELECT * FROM feedback WHERE ai_status = 'PENDING' ORDER BY created_at")
    suspend fun pendingAi(): List<Feedback>

    @Query("SELECT * FROM feedback WHERE synced = 0 ORDER BY created_at LIMIT :limit")
    suspend fun unsynced(limit: Int): List<Feedback>

    /** 上傳成功：標記已同步；[remoteIds] 為需要之後補寫 AI 的（id → 雲端文件 ID） */
    @Transaction
    suspend fun markUploaded(ids: List<Long>, remoteIds: Map<Long, String>) {
        markSynced(ids)
        remoteIds.forEach { (id, remoteId) -> setRemoteId(id, remoteId) }
    }

    /** FR-FB-03：雲端那筆還沒有 AI 結果、本機已補做完成 */
    @Query("SELECT * FROM feedback WHERE synced = 1 AND remote_id IS NOT NULL AND ai_status = 'DONE' ORDER BY created_at")
    suspend fun toBackfill(): List<Feedback>

    /** 上傳後 AI 才判定失敗：沒有結果可補，不再保留 */
    @Query("UPDATE feedback SET remote_id = NULL WHERE ai_status = 'FAILED'")
    suspend fun dropFailedBackfill()

    @Query("UPDATE feedback SET remote_id = :remoteId WHERE id = :id")
    suspend fun setRemoteId(id: Long, remoteId: String?)

    @Query("UPDATE feedback SET synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)
}
