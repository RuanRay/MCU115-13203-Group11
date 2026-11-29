package com.group11.hometide.ui.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.util.AttributeSet
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import com.group11.hometide.R

/** AN-11 骨架車票閃光（1.2 秒循環）：漸層由左往右掃過，只亮在子 View 有內容的地方；看不到時停止 */
class ShimmerLayout @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {

    private val paint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) }
    private val shift = Matrix()
    private var shader: LinearGradient? = null
    private var fraction = 0f
    private var animator: ValueAnimator? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0) return
        val light = ContextCompat.getColor(context, R.color.color_surface)
        val clear = light and 0x00FFFFFF
        shader = LinearGradient(0f, 0f, w * BAND, 0f, intArrayOf(clear, light, clear), null, Shader.TileMode.CLAMP)
        paint.shader = shader
    }

    override fun dispatchDraw(canvas: Canvas) {
        val s = shader
        if (animator == null || s == null) return super.dispatchDraw(canvas)
        val save = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        super.dispatchDraw(canvas)
        shift.setTranslate(width * (-BAND + fraction * (1 + BAND)), 0f)
        s.setLocalMatrix(shift)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        canvas.restoreToCount(save)
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible && animator == null && ValueAnimator.areAnimatorsEnabled()) {
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = CYCLE_MS
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    fraction = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else if (!isVisible) {
            stop()
        }
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    private fun stop() {
        animator?.cancel()
        animator = null
    }

    private companion object {
        const val CYCLE_MS = 1_200L
        const val BAND = 0.5f
    }
}
