package com.group11.hometide.ui.widget

import android.animation.Keyframe
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.graphics.Rect
import android.view.Choreographer
import android.view.View
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.TextView
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import com.google.android.material.textfield.TextInputLayout

// 5.4 的小型動畫；系統「移除動畫」時一律直接切換（TC-33）

private const val SHAKE_MS = 300L
private const val BANNER_MS = 200L
private const val BANNER_SMOOTH_FRAMES = 3
private const val BANNER_WAIT_MS = 500L
private const val SMOOTH_GAP_NS = 34_000_000L
private const val FLIP_HALF_MS = 150L
private const val PULSE_MS = 900L
private const val PULSE_SCALE = 1.06f

/** AN-16：設定錯誤文字；從沒有錯誤變成有錯誤（或換了一種錯誤）時左右抖動 */
fun TextInputLayout.setErrorWithShake(message: CharSequence?) {
    val changed = message != null && error?.toString() != message.toString()
    error = message
    if (!changed || !ValueAnimator.areAnimatorsEnabled()) return
    val px = resources.displayMetrics.density
    ObjectAnimator.ofPropertyValuesHolder(
        this,
        PropertyValuesHolder.ofKeyframe(
            View.TRANSLATION_X,
            *listOf(0f to 0f, .2f to -7f, .4f to 6f, .6f to -4f, .8f to 3f, 1f to 0f).map { (t, v) -> Keyframe.ofFloat(t, v * px) }.toTypedArray(),
        ),
    ).setDuration(SHAKE_MS).apply { interpolator = LinearInterpolator() }.start()
}

/** AN-16：離線橫幅出現時由上方滑下；隱藏時直接消失 */
fun View.showBanner(visible: Boolean) {
    if (visible == isVisible) return
    animate().cancel()
    translationY = 0f
    clipBounds = null
    isVisible = visible
    if (!visible || !ValueAnimator.areAnimatorsEnabled()) return
    doOnNextLayout {
        // 橫幅在標題下方，滑下時只露出自己範圍內的部分，不蓋到標題
        val clip = Rect(0, it.height, it.width, it.height)
        it.translationY = -it.height.toFloat()
        it.clipBounds = clip
        // 橫幅常和整頁內容同時出現，繪製會卡住約 0.3 秒（實測），立刻播會整段被跳過
        whenSmooth(BANNER_SMOOTH_FRAMES, BANNER_WAIT_MS) {
            if (it.translationY == 0f || !it.isVisible || !it.isAttachedToWindow) return@whenSmooth // 等待期間已隱藏或離開
            it.animate().translationY(0f).setDuration(BANNER_MS)
                .setUpdateListener { _ ->
                    clip.top = -it.translationY.toInt()
                    it.clipBounds = clip
                }
                .withEndAction { it.clipBounds = null }
                .start()
        }
    }
}

/** 連續 [frames] 格順暢後執行 [action]，最多等 [timeoutMs] */
fun whenSmooth(frames: Int, timeoutMs: Long, action: () -> Unit) {
    val begin = System.nanoTime()
    var last = 0L
    var smooth = 0
    Choreographer.getInstance().postFrameCallback(object : Choreographer.FrameCallback {
        override fun doFrame(t: Long) {
            smooth = if (last != 0L && t - last < SMOOTH_GAP_NS) smooth + 1 else 0
            last = t
            if (smooth >= frames || System.nanoTime() - begin > timeoutMs * 1_000_000) action()
            else Choreographer.getInstance().postFrameCallback(this)
        }
    })
}

/** AN-13：上下翻牌換字（前半翻走、換字、後半翻入）；[onSwap] 在換字的瞬間執行 */
fun TextView.flipTo(value: CharSequence, animate: Boolean, onSwap: () -> Unit) {
    animate().cancel()
    val swap = {
        text = value
        onSwap()
    }
    if (!animate || !ValueAnimator.areAnimatorsEnabled()) {
        rotationX = 0f
        swap()
        return
    }
    animate().rotationX(-90f).setDuration(FLIP_HALF_MS).setInterpolator(AccelerateInterpolator()).withEndAction {
        swap()
        rotationX = 90f
        animate().rotationX(0f).setDuration(FLIP_HALF_MS).setInterpolator(DecelerateInterpolator()).withEndAction(null).start()
    }.start()
}

/** AN-13：剩 5 分鐘內輕微脈動的循環動畫；由呼叫端 start／cancel */
fun pulseAnimator(view: View): ObjectAnimator = ObjectAnimator.ofPropertyValuesHolder(
    view,
    PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, PULSE_SCALE, 1f),
    PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, PULSE_SCALE, 1f),
).apply {
    duration = PULSE_MS
    repeatCount = ValueAnimator.INFINITE
}
