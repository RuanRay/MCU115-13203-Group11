package com.group11.hometide.ui.result

import android.animation.ValueAnimator
import android.content.Context
import androidx.core.view.doOnDetach
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.recyclerview.widget.RecyclerView
import com.group11.hometide.R

/**
 * 「現在 HH:mm」紅線（規格 4.6 `vNowLine`、FR-RES-03、result.png）：插在 [index] 這一班之前，
 * 留出一行高度畫文字與橫線。index 為 null 時不畫（非今天）。AN-14：跨過一班時由舊位置往下移（600 ms）。
 */
class NowLineDecoration(context: Context) : RecyclerView.ItemDecoration() {

    private var index: Int? = null
    private var count = 0
    var label: String = ""

    // AN-14：上次畫線的位置、移動的起點與進度
    private var lastY = NOT_DRAWN // 這一格沒畫出來（例如捲到看不到）
    private var fromY = 0f
    private var fraction = 1f
    private var mover: ValueAnimator? = null

    /** 同一份清單裡往下移才播放（排序、篩選、捲動造成的位置改變不播） */
    fun moveTo(newIndex: Int?, newCount: Int, parent: RecyclerView) {
        if (newIndex == index && newCount == count) return // 狀態更新但位置沒變：不可中斷進行中的移動
        val old = index
        val forward = old != null && newIndex != null && newIndex == old + 1 && newCount == count // 一次越過多班時直接切換
        index = newIndex
        count = newCount
        mover?.cancel()
        fraction = 1f
        if (!forward || lastY == NOT_DRAWN || !parent.isShown || !ValueAnimator.areAnimatorsEnabled()) return
        fromY = lastY
        fraction = 0f
        mover = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = MOVE_MS
            addUpdateListener {
                fraction = it.animatedValue as Float
                parent.invalidate()
            }
            start()
        }
        parent.doOnDetach { mover?.cancel() }
    }

    private val gap = context.resources.getDimensionPixelSize(R.dimen.now_line_gap)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.color_stamp)
        strokeWidth = context.resources.getDimension(R.dimen.now_line_width)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.color_stamp)
        textSize = context.resources.getDimension(R.dimen.now_line_text)
        typeface = runCatching { ResourcesCompat.getFont(context, R.font.noto_serif_tc_bold) }.getOrNull() ?: Typeface.SERIF
    }
    private val textGap = context.resources.getDimension(R.dimen.now_line_text_gap)

    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        val pos = parent.getChildAdapterPosition(view)
        val i = index ?: return
        val count = parent.adapter?.itemCount ?: 0
        if (pos == i) outRect.top = gap
        if (i >= count && pos == count - 1) outRect.bottom = gap // 全部已開出：畫在最後
    }

    override fun onDrawOver(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        val i = index ?: return
        val count = parent.adapter?.itemCount ?: return
        lastY = NOT_DRAWN
        if (count == 0) return
        for (k in 0 until parent.childCount) {
            val child = parent.getChildAt(k)
            val pos = parent.getChildAdapterPosition(child)
            val target = when {
                pos == i -> child.top - gap / 2f
                i >= count && pos == count - 1 -> child.bottom + gap / 2f
                else -> continue
            }
            val y = fromY + (target - fromY) * if (fraction >= 1f) 1f else fraction
            lastY = y
            val baseline = y - (textPaint.ascent() + textPaint.descent()) / 2
            val left = parent.paddingLeft.toFloat()
            c.drawText(label, left, baseline, textPaint)
            c.drawLine(left + textPaint.measureText(label) + textGap, y, (parent.width - parent.paddingRight).toFloat(), y, linePaint)
        }
    }

    private companion object {
        const val MOVE_MS = 600L
        const val NOT_DRAWN = Float.NEGATIVE_INFINITY
    }
}
