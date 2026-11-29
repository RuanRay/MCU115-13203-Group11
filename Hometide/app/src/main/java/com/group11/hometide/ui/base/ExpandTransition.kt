package com.group11.hometide.ui.base

import android.animation.ValueAnimator
import android.app.Activity
import android.app.ActivityOptions
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.transition.Transition
import android.transition.TransitionListenerAdapter
import android.view.View
import android.view.Window
import java.lang.ref.WeakReference
import androidx.core.content.ContextCompat
import com.google.android.material.transition.platform.MaterialContainerTransform
import com.google.android.material.transition.platform.MaterialContainerTransformSharedElementCallback
import com.group11.hometide.R

/**
 * AN-03 車票展開成結果頁（300 ms）：MaterialContainerTransform 共享元素轉場。
 * 開啟端在 super.onCreate 前呼叫 [enableExpandExit]，結果頁呼叫 [enableExpandEnter]，用 [startExpanding] 開啟。
 * 系統「移除動畫」時一般開啟（TC-33）。
 */
object ExpandTransition {
    private const val NAME = "route_ticket"
    private const val ENTER_MS = 300L
    private const val RETURN_MS = 250L
    private const val TRANSLUCENT_MAX_MS = 3_000L
    private const val EXTRA_EXPAND = "expand"
    private var last: WeakReference<View>? = null

    fun enableExpandExit(activity: Activity) {
        activity.window.requestFeature(Window.FEATURE_ACTIVITY_TRANSITIONS)
        activity.setExitSharedElementCallback(MaterialContainerTransformSharedElementCallback())
        activity.window.sharedElementsUseOverlay = false
    }

    /** 重建（[savedInstanceState] 非 null）時沒有進場轉場，不可再變成半透明 */
    fun enableExpandEnter(activity: Activity, savedInstanceState: Bundle?) {
        if (savedInstanceState != null) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !activity.intent.getBooleanExtra(EXTRA_EXPAND, false)) return
        activity.window.requestFeature(Window.FEATURE_ACTIVITY_TRANSITIONS)
        activity.findViewById<View>(android.R.id.content).transitionName = NAME
        activity.setEnterSharedElementCallback(MaterialContainerTransformSharedElementCallback())
        val background = ContextCompat.getColor(activity, R.color.color_background)
        activity.window.sharedElementEnterTransition = MaterialContainerTransform().apply {
            addTarget(android.R.id.content)
            duration = ENTER_MS
            setAllContainerColors(background)
        }
        // 展開期間保持半透明，底下的頁面才會繼續繪製；否則會露出黑底約 0.3 秒（實測 8 次有 7 次，改後 0 次）
        activity.setTranslucent(true)
        val restore = Runnable { if (!activity.isFinishing && !activity.isDestroyed) activity.setTranslucent(false) }
        activity.window.decorView.postDelayed(restore, TRANSLUCENT_MAX_MS) // 保底：轉場沒有播放時
        activity.window.sharedElementEnterTransition.addListener(object : TransitionListenerAdapter() {
            override fun onTransitionCancel(transition: Transition) = onTransitionEnd(transition)

            override fun onTransitionEnd(transition: Transition) {
                activity.window.decorView.removeCallbacks(restore)
                activity.window.decorView.post(restore)
            }
        })
        activity.window.sharedElementReturnTransition = MaterialContainerTransform().apply {
            addTarget(android.R.id.content)
            duration = RETURN_MS
            setAllContainerColors(background)
        }
    }

    /** [from] 為被點的車票；為 null、動畫關閉、API 29 以下（無法執行期切換半透明，會露出黑底）時一般開啟 */
    fun startExpanding(activity: Activity, intent: Intent, from: View?) {
        if (from == null || !from.isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            activity.startActivity(intent)
            return
        }
        // RecyclerView 會重用車票：先清掉上一張的名稱，避免返回轉場找到別張
        last?.get()?.takeIf { it !== from }?.transitionName = null
        last = WeakReference(from)
        from.transitionName = NAME
        intent.putExtra(EXTRA_EXPAND, true)
        activity.startActivity(intent, ActivityOptions.makeSceneTransitionAnimation(activity, from, NAME).toBundle())
    }
}
