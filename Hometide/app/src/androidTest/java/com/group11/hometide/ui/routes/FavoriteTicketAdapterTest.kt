package com.group11.hometide.ui.routes

import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.group11.hometide.R
import com.group11.hometide.data.local.entity.FavoriteRoute
import com.group11.hometide.data.local.entity.Operator
import com.group11.hometide.ui.auth.RegisterActivity
import com.group11.hometide.util.NextTrain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 車票夾橫向車票的版面（FR-SRCH-04）。只量測 View，不碰資料庫與登入狀態 */
@RunWith(AndroidJUnit4::class)
class FavoriteTicketAdapterTest {

    private val card = card(1, "臺北轉運站", "臺南轉運站")

    private fun card(id: Long, from: String, to: String) =
        FavoriteCard(FavoriteRoute(id, "u", Operator.BUS, "A$id", "B$id", "$from → $to", 0, 0L), from, to, NextTrain.NoneToday)

    /** 切換深色重建畫面時，收藏比第一次排版更早送進來，此時 RecyclerView 的寬度還是 0 */
    @Test
    fun cardHasWidth_whenBoundBeforeFirstLayout() = onRow(listOf(card)) { rv, width ->
        assertEquals((width * 0.82f).toInt(), rv.getChildAt(0).width)
    }

    /** 站名過長時換行，不可直接截斷，一般字體下兩行放得下 */
    @Test
    fun longStationNames_wrapToTwoLines() = onRow(listOf(card)) { rv, _ ->
        val text = rv.getChildAt(0).findViewById<TextView>(R.id.tvRouteStations)
        assertEquals(2, text.lineCount)
        assertEquals("第二行不可省略", 0, text.layout.getEllipsisCount(1))
        assertTrue((0 until text.lineCount).all { text.layout.getLineMax(it) <= text.width })
    }

    /** NFR-07：360dp 手機、字體 1.3 倍時需要三行，迄站仍要完整（實作者 2026-12-25 放寬為三行） */
    @Test
    fun longStationNames_notEllipsizedAtLargeFont() = onRow(listOf(card), fontScale = 1.3f) { rv, _ ->
        val text = rv.getChildAt(0).findViewById<TextView>(R.id.tvRouteStations)
        assertEquals("站名被省略", 0, (0 until text.lineCount).sumOf { text.layout.getEllipsisCount(it) })
        assertEquals(3, text.lineCount)
    }

    /** 後面才出現的兩行車票比前面高時，清單要跟著變高，不可裁掉底部 */
    @Test
    fun tallerCardScrolledIn_isNotClipped() {
        val short = listOf(card(1, "桃園", "臺北"), card(2, "桃園", "臺南"), card(3, "桃園", "新竹"))
        ActivityScenario.launch(RegisterActivity::class.java).use { scenario ->
            lateinit var rv: RecyclerView
            scenario.onActivity { rv = row(it, short + card); it.setContentView(FrameLayout(it).apply { addView(rv) }) }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { rv.scrollBy(100_000, 0) }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity {
                val last = rv.findViewHolderForAdapterPosition(3)!!.itemView
                val got = last.height
                last.measure(MeasureSpec.makeMeasureSpec(last.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
                assertEquals("車票高度被清單壓縮", last.measuredHeight, got)
            }
        }
    }

    private fun row(base: Context, cards: List<FavoriteCard>, scale: Float = 1f): RecyclerView {
        val config = Configuration(base.resources.configuration).apply { fontScale = scale }
        val ctx = ContextThemeWrapper(base.createConfigurationContext(config), R.style.Theme_Hometide)
        return RecyclerView(ctx).apply {
            layoutManager = LinearLayoutManager(ctx, RecyclerView.HORIZONTAL, false)
            adapter = FavoriteTicketAdapter(horizontal = true, onQuery = { _, _ -> }).apply { submitList(cards) }
            layoutParams = FrameLayout.LayoutParams((ROW_DP * ctx.resources.displayMetrics.density).toInt(), FrameLayout.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun onRow(cards: List<FavoriteCard>, fontScale: Float = 1f, check: (RecyclerView, Int) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var error: Throwable? = null
        instrumentation.runOnMainSync {
            error = runCatching {
                val rv = row(instrumentation.targetContext, cards, fontScale)
                val width = rv.layoutParams.width
                rv.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
                rv.layout(0, 0, rv.measuredWidth, rv.measuredHeight)
                check(rv, width)
            }.exceptionOrNull()
        }
        error?.let { throw it }
    }

    private companion object {
        const val ROW_DP = 332 // 360dp 手機扣掉左右頁邊各 14dp
    }
}
