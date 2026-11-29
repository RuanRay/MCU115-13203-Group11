package com.group11.hometide.ui.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.group11.hometide.R
import kotlin.math.PI
import kotlin.math.acos

/**
 * AN-12 小火車下拉指示器（animations.html）：藏青車頭＋兩節車廂沿軌道由左往右。下拉時跟著手指的距離前進，
 * 更新中循環行駛（1.4 秒），完成後淡出。疊在列表上方；SwipeRefreshLayout 原本的圓圈只是變透明，手勢仍由它處理。
 * 系統「移除動畫」時不接管，沿用原本的圓圈（TC-33）。
 */
class TrainRefreshView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val train = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(context, R.color.color_primary) }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.color_outline)
        strokeWidth = 3 * density
    }
    private val background = ContextCompat.getColor(context, R.color.color_background)
    private var swipe: SwipeRefreshLayout? = null
    private var circle: View? = null
    private var fraction = 0f
    private var loop: ValueAnimator? = null
    private var showing = false

    private val watcher = ViewTreeObserver.OnPreDrawListener {
        update()
        true
    }

    fun attachTo(layout: SwipeRefreshLayout) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        swipe = layout
        circle = layout.children.firstOrNull { it is ImageView }?.apply { alpha = 0f }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(watcher)
    }

    override fun onDetachedFromWindow() {
        if (viewTreeObserver.isAlive) viewTreeObserver.removeOnPreDrawListener(watcher)
        stopLoop()
        super.onDetachedFromWindow()
    }

    private fun update() {
        val s = swipe ?: return
        val c = circle ?: return
        val refreshing = s.isRefreshing && s.isShown
        val pulled = s.isShown && c.isVisible && c.bottom > 0
        when {
            refreshing -> {
                show()
                startLoop()
            }
            pulled && loop == null -> {
                show()
                val f = (c.bottom / s.progressViewEndOffset.toFloat()).coerceIn(0f, 1f) * PULL_MAX
                if (f != fraction) {
                    fraction = f
                    invalidate()
                }
            }
            else -> hide()
        }
    }

    private fun show() {
        if (showing) return
        showing = true
        animate().cancel()
        alpha = 1f
        visibility = VISIBLE
    }

    private fun hide() {
        if (!showing) return
        showing = false
        animate().alpha(0f).setDuration(FADE_MS).withEndAction {
            if (!showing) {
                stopLoop()
                fraction = 0f
                visibility = INVISIBLE
            }
        }.start()
    }

    private fun startLoop() {
        if (loop != null) return
        val from = fraction
        loop = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = CYCLE_MS
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                fraction = it.animatedValue as Float
                invalidate()
            }
            start()
            // 從手指放開的位置接著開：位置經過加減速，反推回動畫的進度
            setCurrentFraction((acos(1.0 - 2.0 * from) / PI).toFloat())
        }
    }

    private fun stopLoop() {
        loop?.cancel()
        loop = null
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(background)
        val rail = height - 10 * density
        canvas.drawLine(0f, rail, width.toFloat(), rail, track)
        // 由左到右依序為車廂、車廂、車頭（往右開）
        val total = (CAR * 2 + HEAD + GAP * 2) * density
        var x = -total + (width + total) * fraction
        val top = rail - CAR_HEIGHT * density - 2 * density
        val bottom = rail - 2 * density
        repeat(2) {
            canvas.drawRoundRect(x, top, x + CAR * density, bottom, 3 * density, 3 * density, train)
            x += (CAR + GAP) * density
        }
        canvas.drawRoundRect(x, top, x + HEAD * density, bottom, 6 * density, 6 * density, train)
    }

    private companion object {
        const val CYCLE_MS = 1_400L
        const val FADE_MS = 200L
        const val PULL_MAX = 0.5f // 拉到底時停在畫面中央
        const val CAR = 18f
        const val HEAD = 22f
        const val GAP = 2f
        const val CAR_HEIGHT = 16f
    }
}
