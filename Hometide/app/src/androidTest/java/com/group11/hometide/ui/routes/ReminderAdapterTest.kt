package com.group11.hometide.ui.routes

import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.group11.hometide.R
import com.group11.hometide.data.local.entity.Operator
import com.group11.hometide.data.local.entity.ReminderStatus
import com.group11.hometide.data.local.entity.TripReminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 出發提醒車票的版面（FR-FAV-05、NFR-07）。只量測 View，不碰資料庫與登入狀態 */
@RunWith(AndroidJUnit4::class)
class ReminderAdapterTest {

    @Test
    fun shortStationNames_stayOnOneLine() = onRoute("桃園", "臺北") { assertEquals(1, it.lineCount) }

    @Test
    fun longStationNames_areComplete() = onRoute("臺北轉運站", "臺南轉運站") { assertComplete(it) }

    /** Pixel_8_Pro（448dp）：2026-12-25 的截圖少了最後的「站」 */
    @Test
    fun longStationNames_areCompleteOnWideScreen() = onRoute("臺北轉運站", "臺南轉運站", widthDp = 420) { assertComplete(it) }

    /** 360dp 手機、字體 1.3 倍 */
    @Test
    fun longStationNames_areCompleteAtLargeFont() = onRoute("臺北轉運站", "臺南轉運站", 1.3f) { assertComplete(it) }

    /** 三行也放不下時要有「…」，不可直接消失 */
    @Test
    fun veryLongStationNames_showEllipsis() = onRoute("很長的站名".repeat(6), "很長的站名".repeat(6)) {
        assertEquals(3, it.lineCount)
        assertTrue(it.layout.getEllipsisCount(2) > 0)
    }

    private fun assertComplete(v: TextView) {
        val lines = 0 until v.lineCount
        assertTrue("超過三行", v.lineCount <= 3)
        assertTrue("文字超出欄寬被截斷", lines.all { v.layout.getLineWidth(it) <= v.width })
        assertEquals("站名被省略", 0, lines.sumOf { v.layout.getEllipsisCount(it) })
        // maxLines 太小時 lineCount 仍是全部行數，多的行只是被高度蓋住，所以要比高度
        assertTrue("有文字被蓋住：${v.layout.height} > ${v.height}", v.layout.height <= v.height)
        val shown = lines.map { v.text.substring(v.layout.getLineStart(it), v.layout.getLineEnd(it)).replace("\u2060", "") }
        assertTrue("站名中間斷行：$shown", listOf("臺北轉運站", "臺南轉運站").all { name -> shown.any { name in it } })
    }

    private fun onRoute(from: String, to: String, scale: Float = 1f, widthDp: Int = ROW_DP, check: (TextView) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var error: Throwable? = null
        instrumentation.runOnMainSync {
            error = runCatching {
                val base = instrumentation.targetContext
                val config = Configuration(base.resources.configuration).apply { fontScale = scale }
                val ctx = ContextThemeWrapper(base.createConfigurationContext(config), R.style.Theme_Hometide)
                val adapter = ReminderAdapter { 0L }
                adapter.submitList(listOf(TripReminder(1, "u", Operator.BUS, "7500", "和欣客運 7500", from, to, DEPART, 15, DEPART - 900_000, ReminderStatus.SCHEDULED)))
                val holder = adapter.onCreateViewHolder(FrameLayout(ctx), 0)
                adapter.onBindViewHolder(holder, 0)
                val v = holder.itemView
                val width = (widthDp * ctx.resources.displayMetrics.density).toInt()
                v.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
                v.layout(0, 0, v.measuredWidth, v.measuredHeight)
                check(holder.binding.tvReminderRoute)
            }.exceptionOrNull()
        }
        error?.let { throw it }
    }

    private companion object {
        const val DEPART = 1_800_000_000_000L
        const val ROW_DP = 332 // 360dp 手機扣掉左右頁邊各 14dp
    }
}
