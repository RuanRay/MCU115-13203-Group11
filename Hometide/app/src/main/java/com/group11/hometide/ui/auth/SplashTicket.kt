package com.group11.hometide.ui.auth

import android.animation.Keyframe
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Activity
import android.content.res.ColorStateList
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import com.group11.hometide.R
import com.group11.hometide.databinding.LayoutSplashTicketBinding
import com.group11.hometide.util.DateUtils
import java.time.LocalDate

/**
 * AN-01 售票機出票（約 900 ms，規格 5.4）：冷啟動時蓋在第一個畫面上。指示燈亮、機器輕震，車票分段印出後下垂，
 * 最後淡出露出底下的頁面。已登入時蓋在 MainActivity 上（先開首頁再播，淡出時首頁已經畫好，中間不會空白）。
 */
object SplashTicket {

    private const val PRINT_MS = 900L
    // 取得焦點後再等系統啟動畫面的淡出播完
    private const val PRINT_DELAY_MS = 350L
    private const val BUZZ_MS = 810L
    private const val BUZZ_LEAD_MS = 120L // 機器先震、再出票
    private const val HOLD_MS = 150L
    private const val FADE_MS = 250L
    private const val FOCUS_TIMEOUT_MS = 1_500L
    private const val MAX_SHOW_MS = 5_500L
    private const val SMOOTH_FRAMES = 6
    private const val SMOOTH_GAP_NS = 34_000_000L
    private const val SMOOTH_TIMEOUT_MS = 2_000L

    /** 只在 App 程序剛啟動時播一次（實作者確認） */
    private var played = false

    fun consumeColdStart(): Boolean = !played.also { played = true }

    fun show(activity: Activity) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        val b = LayoutSplashTicketBinding.inflate(activity.layoutInflater, content, false)
        content.addView(b.root)
        b.tvSplashDate.text = DateUtils.rocDate(LocalDate.now())
        b.printerSplash.hideTicket()
        // 視窗取得焦點（系統啟動畫面已交棒）才開始，否則開頭會被擋住；一直沒有焦點時不能卡住畫面
        var started = false
        val start = Runnable {
            if (!started && b.root.isAttachedToWindow) {
                started = true
                whenSmooth { if (b.root.isAttachedToWindow) play(activity, b) { content.removeView(b.root) } }
            }
        }
        b.root.viewTreeObserver.addOnWindowFocusChangeListener { focused -> if (focused) start.run() }
        b.root.postDelayed(start, FOCUS_TIMEOUT_MS)
        // 覆蓋層會擋住觸控：無論如何到時間就移除
        b.root.postDelayed({ content.removeView(b.root) }, MAX_SHOW_MS)
    }

    /** 首頁載入會卡住主執行緒約 0.5～0.8 秒（實測），先等連續 [SMOOTH_FRAMES] 格順暢再播，最多等 [SMOOTH_TIMEOUT_MS] */
    private fun whenSmooth(action: () -> Unit) {
        val begin = System.nanoTime()
        var last = 0L
        var smooth = 0
        Choreographer.getInstance().postFrameCallback(object : Choreographer.FrameCallback {
            override fun doFrame(t: Long) {
                smooth = if (last != 0L && t - last < SMOOTH_GAP_NS) smooth + 1 else 0
                last = t
                if (smooth >= SMOOTH_FRAMES || System.nanoTime() - begin > SMOOTH_TIMEOUT_MS * 1_000_000) action()
                else Choreographer.getInstance().postFrameCallback(this)
            }
        })
    }

    private fun play(activity: Activity, b: LayoutSplashTicketBinding, onGone: () -> Unit) {
        b.vLamp.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(activity, R.color.color_accent))
        // 機器輕震（±1dp，90 ms 一次）
        val px = activity.resources.displayMetrics.density
        ObjectAnimator.ofPropertyValuesHolder(
            b.vMachine,
            PropertyValuesHolder.ofKeyframe(
                View.TRANSLATION_X,
                *(0..36).map { i -> Keyframe.ofFloat(i / 36f, if (i % 4 == 1) px else if (i % 4 == 3) -px else 0f) }.toTypedArray(),
            ),
        ).apply {
            startDelay = PRINT_DELAY_MS - BUZZ_LEAD_MS
            interpolator = LinearInterpolator()
        }.setDuration(BUZZ_MS).start()
        b.printerSplash.print(PRINT_MS, PRINT_DELAY_MS) {
            b.vLamp.backgroundTintList = null
            b.root.animate().alpha(0f).setStartDelay(HOLD_MS).setDuration(FADE_MS).withEndAction(onGone).start()
        }
    }
}
