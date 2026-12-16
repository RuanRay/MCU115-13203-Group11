package com.group11.hometide.data.repository

import com.group11.hometide.data.local.dao.FeedbackDao
import com.group11.hometide.data.local.dao.PageTotal
import com.group11.hometide.data.local.dao.UsageDao
import com.group11.hometide.data.local.entity.AiStatus
import com.group11.hometide.data.local.entity.AppSession
import com.group11.hometide.data.local.entity.Feedback
import com.group11.hometide.data.local.entity.FeedbackCategory
import com.group11.hometide.data.local.entity.Operator
import com.group11.hometide.data.local.entity.PageVisit
import com.group11.hometide.data.local.entity.Sentiment
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** FR-SYNC-02、FR-FB-04；TC-25（資料層） */
class SyncRepositoryTest {

    private class FakeFeedback : FeedbackDao {
        val rows = mutableListOf<Feedback>()
        override suspend fun insert(feedback: Feedback): Long = TODO()
        override suspend fun get(id: Long) = rows.firstOrNull { it.id == id }
        override suspend fun updateAi(id: Long, category: FeedbackCategory?, sentiment: Sentiment?, summary: String?, status: AiStatus) = Unit
        override suspend fun pendingAi() = rows.filter { it.aiStatus == AiStatus.PENDING }
        override suspend fun unsynced(limit: Int) = rows.filter { !it.synced }.take(limit)
        override suspend fun dropFailedBackfill() {
            rows.replaceAll { if (it.aiStatus == AiStatus.FAILED) it.copy(remoteId = null) else it }
        }
        override suspend fun toBackfill() = rows.filter { it.synced && it.remoteId != null && it.aiStatus == AiStatus.DONE }
        override suspend fun setRemoteId(id: Long, remoteId: String?) {
            rows.replaceAll { if (it.id == id) it.copy(remoteId = remoteId) else it }
        }
        override suspend fun markSynced(ids: List<Long>) {
            rows.replaceAll { if (it.id in ids) it.copy(synced = true) else it }
        }
    }

    private class FakeUsage : UsageDao {
        val sessions = mutableListOf<AppSession>()
        val visits = mutableListOf<PageVisit>()
        override suspend fun openSession(session: AppSession): Long = TODO()
        override suspend fun closeSession(id: Long, endAt: Long) = Unit
        override suspend fun insertVisit(visit: PageVisit): Long = TODO()
        override suspend fun fixUnclosed() = 0
        override suspend fun claimSession(id: Long, uid: String) = Unit
        override suspend fun sessionCount(uid: String?, from: Long) = sessions.count { it.uid == uid && it.startAt >= from }
        override suspend fun totalDuration(uid: String?, from: Long) = sessions.filter { it.uid == uid && it.startAt >= from }.sumOf { it.durationMs }
        override suspend fun topPages(uid: String?, from: Long, limit: Int) = listOf(PageTotal("SearchFragment", 1_000))
        override suspend fun unsyncedSessions(limit: Int) = sessions.filter { !it.synced && it.endAt != null }.take(limit)
        override suspend fun visitsOf(sessionIds: List<Long>) = visits.filter { it.sessionId in sessionIds }
        override suspend fun markSessionsSynced(ids: List<Long>) {
            sessions.replaceAll { if (it.id in ids) it.copy(synced = true) else it }
        }
        override suspend fun markVisitsSynced(sessionIds: List<Long>) {
            visits.replaceAll { if (it.sessionId in sessionIds) it.copy(synced = true) else it }
        }
    }

    private val now = 10 * 24 * 3_600_000L
    private val fb = FakeFeedback()
    private val usage = FakeUsage()
    private val uploads = mutableListOf<Pair<String, List<Map<String, Any?>>>>()
    private val analyzed = mutableListOf<Long>()
    private val refreshed = mutableListOf<Operator>()
    private var online = true
    private var startedAt: Long? = null
    private var upload: suspend (String, List<Map<String, Any?>>) -> Unit = { c, d -> uploads += c to d }

    private val backfilled = mutableListOf<Pair<String, Map<String, Any?>>>()
    private var updateAi: suspend (String, Map<String, Any?>) -> Unit = { id, f -> backfilled += id to f }

    private val repo = SyncRepository(
        feedbackDao = fb,
        usageDao = usage,
        analyze = { analyzed += it },
        refreshStations = { refreshed += it },
        upload = { c, d -> upload(c, d); d.indices.map { "$c-$it" } },
        updateAi = { id, f -> updateAi(id, f) },
        online = { online },
        markStarted = { startedAt = it },
        now = { now },
    )

    private fun feedback(id: Long, attach: Boolean, status: AiStatus = AiStatus.DONE) = Feedback(
        id = id, uid = "u1", deviceId = "d", rating = 4, category = FeedbackCategory.BUG, content = "內容$id",
        attachUsage = attach, aiCategory = FeedbackCategory.BUG, aiSentiment = Sentiment.NEGATIVE, aiSummary = "摘要",
        aiStatus = status, appVersion = "1.0", createdAt = now,
    )

    /** TC-25（資料層）：送出的回饋與已結束的 session 都上傳並標記；使用中的 session 不傳；AI 還沒結果也照樣上傳 */
    @Test
    fun runAll_uploadsAndMarks() = runBlocking {
        fb.rows += feedback(1, attach = true)
        fb.rows += feedback(2, attach = false)
        fb.rows += feedback(3, attach = false, status = AiStatus.PENDING)
        usage.sessions += AppSession(1, "u1", "d", now - 5_000, now - 1_000, 4_000)
        usage.sessions += AppSession(2, "u1", "d", now, null, 0)
        usage.visits += PageVisit(1, 1, "u1", "SearchFragment", now - 5_000, now - 4_000, 1_000)

        assertEquals(emptyList<String>(), repo.runAll())
        assertEquals(now, startedAt)
        assertEquals(listOf(3L), analyzed)
        assertEquals(Operator.entries, refreshed)
        assertEquals(listOf(SyncRepository.FEEDBACK, SyncRepository.USAGE), uploads.map { it.first })

        val (withUsage, without) = uploads[0].second
        assertEquals(3, uploads[0].second.size)
        assertEquals("BUG", withUsage["category"])
        assertEquals(mapOf("openCount" to 2, "totalMs" to 4_000L, "pages" to listOf(mapOf("pageName" to "SearchFragment", "durationMs" to 1_000L))), withUsage["usageSummary"])
        assertFalse(without.containsKey("usageSummary"))
        assertEquals(listOf(true, true, true), fb.rows.map { it.synced })
        assertEquals(listOf(null, null, "feedback-2"), fb.rows.map { it.remoteId })
        assertTrue(backfilled.isEmpty())

        val session = uploads[1].second.single()
        assertEquals(listOf(mapOf("pageName" to "SearchFragment", "durationMs" to 1_000L)), session["pages"])
        assertEquals(listOf(true, false), usage.sessions.map { it.synced })
        assertTrue(usage.visits.single().synced)
    }

    /** FR-SYNC-02：每批最多 200 筆 */
    @Test
    fun batchesOf200() = runBlocking {
        repeat(450) { fb.rows += feedback(it + 1L, attach = false) }
        repo.runAll()
        assertEquals(listOf(200, 200, 50), uploads.filter { it.first == SyncRepository.FEEDBACK }.map { it.second.size })
    }

    /** 任一步驟失敗不影響其他步驟；失敗的資料維持 synced = 0（含逾時） */
    @Test
    fun failedStep_keepsUnsynced_othersContinue() = runBlocking {
        fb.rows += feedback(1, attach = false)
        usage.sessions += AppSession(1, null, "d", 0, 1_000, 1_000)
        upload = { c, d -> if (c == SyncRepository.FEEDBACK) throw IOException("x") else uploads += c to d }
        assertEquals(listOf("feedback"), repo.runAll())
        assertFalse(fb.rows.single().synced)
        assertTrue(usage.sessions.single().synced)

        upload = { _, _ -> withTimeout(1) { delay(1_000) } }
        usage.sessions += AppSession(2, null, "d", 0, 1_000, 1_000)
        assertEquals(listOf("feedback", "usage"), repo.runAll())
        assertFalse(usage.sessions[1].synced)
    }

    private fun uploadedWithoutAi(id: Long) = feedback(id, attach = false).copy(synced = true, remoteId = "doc$id")

    /** 先上傳、AI 之後完成：只補寫三個 AI 欄位，且只補一次 */
    @Test
    fun backfill_onlyAiFields_once() = runBlocking {
        fb.rows += uploadedWithoutAi(1)
        repo.runAll()
        assertEquals(listOf("doc1" to mapOf("aiCategory" to "BUG", "aiSentiment" to "NEGATIVE", "aiSummary" to "摘要")), backfilled)
        assertNull(fb.rows.single().remoteId)
        repo.runAll()
        assertEquals(1, backfilled.size)
    }

    /** 上傳途中 AI 才完成：雲端那筆是空的，同一輪就補寫 */
    @Test
    fun aiFinishesDuringUpload_isBackfilled() = runBlocking {
        fb.rows += feedback(1, attach = false, status = AiStatus.PENDING)
        upload = { c, d ->
            uploads += c to d
            if (c == SyncRepository.FEEDBACK) fb.rows[0] = fb.rows[0].copy(aiStatus = AiStatus.DONE)
        }
        repo.runAll()
        assertEquals(listOf("feedback-0"), backfilled.map { it.first })
    }

    /** 補寫被拒絕：不影響上傳與其他筆，留到下次 */
    @Test
    fun backfillDenied_keepsForNextTime_othersContinue() = runBlocking {
        fb.rows += uploadedWithoutAi(1)
        fb.rows += uploadedWithoutAi(2)
        fb.rows += feedback(3, attach = false)
        updateAi = { id, f -> if (id == "doc1") throw IllegalStateException("PERMISSION_DENIED") else backfilled += id to f }
        assertEquals(listOf("backfill"), repo.runAll())
        assertEquals(listOf("doc2"), backfilled.map { it.first })
        assertEquals(listOf("doc1", null, null), fb.rows.map { it.remoteId })
        assertTrue(fb.rows.all { it.synced })
        assertEquals(Operator.entries, refreshed)
    }

    /** 補寫逾時：算這一步失敗、留到下次，車站更新照做 */
    @Test
    fun backfillTimeout_keepsForNextTime_stationsStillRun() = runBlocking {
        fb.rows += uploadedWithoutAi(1)
        updateAi = { _, _ -> withTimeout(1) { delay(1_000) } }
        assertEquals(listOf("backfill"), repo.runAll())
        assertEquals("doc1", fb.rows.single().remoteId)
        assertEquals(Operator.entries, refreshed)
        updateAi = { id, f -> backfilled += id to f } // 下次重送（規則允許內容相同的重送）
        assertEquals(emptyList<String>(), repo.runAll())
        assertNull(fb.rows.single().remoteId)
    }

    /** 上傳後 AI 判定失敗：不補寫也不殘留 */
    @Test
    fun failedAfterUpload_dropsRemoteId() = runBlocking {
        fb.rows += uploadedWithoutAi(1).copy(aiStatus = AiStatus.FAILED)
        repo.runAll()
        assertTrue(backfilled.isEmpty())
        assertNull(fb.rows.single().remoteId)
    }

    /** 沒有網路：只做車站更新 */
    @Test
    fun offline_skipsNetworkSteps() = runBlocking {
        online = false
        fb.rows += feedback(1, attach = false, status = AiStatus.PENDING)
        repo.runAll()
        assertTrue(analyzed.isEmpty() && uploads.isEmpty())
        assertEquals(Operator.entries, refreshed)
        assertNull(fb.rows.single().takeIf { it.synced })
    }
}
