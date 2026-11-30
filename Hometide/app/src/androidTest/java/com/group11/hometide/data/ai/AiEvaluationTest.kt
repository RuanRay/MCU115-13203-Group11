package com.group11.hometide.data.ai

import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.group11.hometide.HometideApp
import com.group11.hometide.R
import com.group11.hometide.data.local.dao.AiQueryLogDao
import com.group11.hometide.data.local.entity.AiQueryLog
import com.group11.hometide.data.local.entity.FareClass
import com.group11.hometide.data.local.entity.Operator
import com.group11.hometide.data.repository.AiOutcome
import com.group11.hometide.data.repository.AiRepository
import com.group11.hometide.data.repository.TripDraft
import com.group11.hometide.ui.main.MainActivity
import com.group11.hometide.util.Passengers
import com.group11.hometide.util.Result
import com.group11.hometide.util.StationNameNormalizer
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * TC-28（規格 9.6）：38 句實際呼叫 Gemini，基準日固定為規格的 2026-11-06、預設運具台鐵。
 * 整句所有欄位都符合才算對；逾時、失敗、限流一律算錯，不重試。
 * 會花真實額度，只有帶參數 aiEval=true 才執行；紀錄與限流時間窗只在記憶體，不寫進 App。
 */
@RunWith(AndroidJUnit4::class)
class AiEvaluationTest {

    private val base = LocalDate.of(2026, 11, 6)

    /** 句子沒提到乘客時應沿用預設：用一組不會被猜中的預設值判斷 */
    private val unsetPax = Passengers.ofOrNull(mapOf(FareClass.DISABLED to 2))!!

    private class Case(val input: String, val op: String, val from: String?, val to: String?, val day: Int, val t1: String? = null, val t2: String? = null, val pax: Map<FareClass, Int>? = null)

    private val night = "18:00" to "23:59"
    private val morning = "06:00" to "12:00"
    private val afternoon = "12:00" to "18:00"

    private fun c(input: String, op: String, from: String?, to: String?, day: Int, t: Pair<String, String?>? = null, pax: Map<FareClass, Int>? = null) =
        Case(input, op, from, to, day, t?.first, t?.second, pax)

    private val cases = listOf(
        c("明天下午從桃園回台南", "TRA", "桃園", "臺南", 1, afternoon),
        c("今天晚上高鐵台北到左營", "THSR", "臺北", "左營", 0, night),
        c("這週日從台南回桃園", "TRA", "臺南", "桃園", 2),
        c("下週五傍晚新竹到台中", "TRA", "新竹", "臺中", 7, "16:00" to "19:00"),
        c("後天早上搭自強號從板橋到花蓮", "TRA", "板橋", "花蓮", 2, morning),
        c("高鐵 南港 到 台南 明天", "THSR", "南港", "臺南", 1),
        c("5 點以後從中壢回彰化", "TRA", "中壢", "彰化", 0, "17:00" to null),
        c("我要從台中搭高鐵去桃園", "THSR", "臺中", "桃園", 0),
        c("11/20 嘉義到高雄", "TRA", "嘉義", "高雄", 14),
        c("明天中午樹林到苗栗", "TRA", "樹林", "苗栗", 1, "11:00" to "14:00"),
        c("週六從宜蘭回台北", "TRA", "宜蘭", "臺北", 1),
        c("今晚屏東到台南的區間車", "TRA", "屏東", "臺南", 0, night),
        c("明天高鐵新竹去嘉義", "THSR", "新竹", "嘉義", 1),
        c("從台東回高雄，明天早上", "TRA", "臺東", "高雄", 1, morning),
        c("基隆到台北", "TRA", "基隆", "臺北", 0),
        c("下禮拜一早上台中回新竹", "TRA", "臺中", "新竹", 3, morning),
        c("高鐵左營到台中晚上 7 點以後", "THSR", "左營", "臺中", 0, "19:00" to null),
        c("明天從桃園站到台南站", "TRA", "桃園", "臺南", 1),
        c("雲林高鐵站到台北", "THSR", "雲林", "臺北", 0),
        c("後天下午 2 點以後花蓮到台北", "TRA", "花蓮", "臺北", 2, "14:00" to null),
        c("回家", "", null, null, 0),
        c("今天天氣好嗎", "", null, null, 0),
        c("明天從火星到台南", "TRA", null, "臺南", 1),
        c("台南到台南", "TRA", "臺南", "臺南", 0),
        c("去年 1/1 台北到高雄", "TRA", "臺北", "高雄", 0),
        c("tomorrow afternoon Taoyuan to Tainan", "TRA", "桃園", "臺南", 1, afternoon),
        c("明天 苗栗→台中 莒光", "TRA", "苗栗", "臺中", 1),
        c("週五晚上高鐵桃園回台南", "THSR", "桃園", "臺南", 0, night),
        c("鶯歌到新竹早上", "TRA", "鶯歌", "新竹", 0, morning),
        c("下週三從高雄搭高鐵回台北下午", "THSR", "左營", "臺北", 5, afternoon),
        c("明天下午搭統聯從台北回台南", "BUS", "臺北轉運站", "臺南", 1, afternoon),
        c("國光客運 台中到台北 今晚", "BUS", "臺中", "臺北", 0, night),
        c("週日坐客運從嘉義回桃園", "BUS", "嘉義", "桃園", 2),
        c("客運 高雄到台南 早上", "BUS", "高雄", "臺南", 0, morning),
        c("後天從台北轉運站搭客運去新竹", "BUS", "臺北轉運站", "新竹", 2),
        c("明天帶兩個小孩坐高鐵從台北回台南", "THSR", "臺北", "臺南", 1, pax = mapOf(FareClass.ADULT to 1, FareClass.CHILD to 2)),
        c("週六跟我媽坐火車回彰化，她有敬老卡", "TRA", null, "彰化", 1, pax = mapOf(FareClass.ADULT to 1, FareClass.SENIOR to 1)),
        c("學生票 台北到新竹 今天晚上", "TRA", "臺北", "新竹", 0, night, mapOf(FareClass.STUDENT to 1)),
    )

    private class MemoryLog : AiQueryLogDao {
        var last: AiQueryLog? = null
        override suspend fun insert(log: AiQueryLog): Long {
            last = log
            return 1
        }
        override suspend fun markEdited(id: Long) = Unit
    }

    /** FR-BUS-06：國道客運的縣市名，接受對應的主要轉運站（實作者確認） */
    private fun sameStation(op: String, expected: String?, actual: String?) =
        actual == expected || (op == "BUS" && expected != null && actual != null && actual == StationNameNormalizer.alias(Operator.BUS, expected))

    /** 第 21 句：實際在首頁輸入並解析，畫面要看得到提示 */
    private fun noStationHintShown(input: String): Boolean {
        val hints = listOf(R.string.ai_failed, R.string.ai_unrelated, R.string.ai_error_no_station)
        ActivityScenario.launch(MainActivity::class.java).use {
            onView(withId(R.id.etAiQuery)).perform(replaceText(input))
            onView(withId(R.id.btnParse)).perform(click())
            repeat(40) {
                Thread.sleep(250)
                if (hints.any { h -> runCatching { onView(withText(h)).check(matches(isDisplayed())) }.isSuccess }) return true
            }
        }
        return false
    }

    /** 空字串＝正確；否則為不符的欄位 */
    private fun check(n: Int, e: Case, o: AiOutcome): String {
        val d: TripDraft = (o as? AiOutcome.Ticket)?.draft ?: return when {
            n == 21 && o != AiOutcome.RateLimited && o != AiOutcome.Failed -> ""
            n == 22 && o == AiOutcome.Unrelated -> ""
            else -> "outcome=$o"
        }
        if (n == 21) return if (d.origin == null && d.dest == null) "" else "stations"
        if (n == 22) return "not unrelated"
        return listOfNotNull(
            "operator".takeIf { d.operator.name != e.op },
            "origin".takeIf { !sameStation(e.op, e.from, d.origin?.nameZh) },
            "dest".takeIf { !sameStation(e.op, e.to, d.dest?.nameZh) },
            "date".takeIf { d.date != base.plusDays(e.day.toLong()) || d.dateReset != (n == 25) },
            "time".takeIf { d.timeFrom != e.t1 || d.timeTo != e.t2 },
            "passengers".takeIf { d.passengers != (e.pax?.let(Passengers::ofOrNull) ?: unsetPax) },
            "sameStation".takeIf { d.sameStation != (n == 24) },
        ).joinToString("+")
    }

    @Test
    fun tc28_accuracyAtLeast85Percent() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("aiEval") == "true")
        val c = ApplicationProvider.getApplicationContext<HometideApp>().container
        val model = GeminiClient.jsonModel(GeminiClient.tripSchema)
        val dao = MemoryLog()
        var window = ""
        val repo = AiRepository(
            logDao = dao,
            findStation = { op, name -> (c.transitRepository.findStation(op, name) as? Result.Success)?.data },
            loadWindow = { window },
            saveWindow = { window = it },
            generate = { model.generateContent(it).text },
            today = { base },
        )
        var ok = 0
        cases.forEachIndexed { i, e ->
            dao.last = null
            val outcome = (repo.parse(e.input, null, Operator.TRA, unsetPax) as Result.Success).data
            val diff = check(i + 1, e, outcome).ifEmpty { if (i + 1 == 21 && !noStationHintShown(e.input)) "no hint on screen" else "" }
            if (diff.isEmpty()) ok++
            val d = (outcome as? AiOutcome.Ticket)?.draft
            Log.i(TAG, "${i + 1}|${if (diff.isEmpty()) "OK" else "NG $diff"}|${d?.origin?.nameZh}>${d?.dest?.nameZh}|${dao.last?.result}|${dao.last?.latencyMs}|${dao.last?.parsedJson?.replace(Regex("\\s+"), " ")}")
            delay(PACE_MS)
        }
        Log.i(TAG, "TOTAL $ok/${cases.size}")
        assertTrue("accuracy $ok/${cases.size}", cases.size == 38 && ok * 100 >= cases.size * 85)
    }

    private companion object {
        const val TAG = "AIEVAL"
        const val PACE_MS = 13_000L // 每分鐘 5 次以內
    }
}
