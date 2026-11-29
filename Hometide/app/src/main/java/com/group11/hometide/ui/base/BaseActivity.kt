package com.group11.hometide.ui.base

import android.animation.ValueAnimator
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import com.group11.hometide.HometideApp
import com.group11.hometide.ui.widget.BouncingDotsDrawable
import androidx.core.view.doOnDetach
import com.group11.hometide.R

/**
 * 所有頁面的父類別（規格 4.1）。onResume／onPause 記錄頁面停留（FR-USG-02）。
 */
abstract class BaseActivity : AppCompatActivity() {

    /** Snackbar：3 秒、藏青底（規格 4.1） */
    fun showSnackbar(@StringRes message: Int, anchor: View? = null) = showSnackbar(getText(message), anchor)

    /** 4.1 Snackbar：藏青底、3 秒；[action] 例如「復原」 */
    fun showSnackbar(
        message: CharSequence,
        anchor: View? = null,
        @StringRes actionText: Int? = null,
        action: (() -> Unit)? = null,
    ) {
        Snackbar.make(findViewById(android.R.id.content), message, SNACKBAR_MS)
            .setBackgroundTint(ContextCompat.getColor(this, R.color.color_primary))
            .setTextColor(ContextCompat.getColor(this, R.color.color_on_primary))
            .setActionTextColor(ContextCompat.getColor(this, R.color.color_accent))
            .setAnchorView(anchor)
            .apply { if (actionText != null && action != null) setAction(actionText) { action() } }
            .show()
    }

    private companion object {
        const val SNACKBAR_MS = 3_000
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
    }

    protected val usageTracker get() = (application as HometideApp).container.usageTracker

    /** FR-USG-02 的 page_name；MainActivity 改為目前分頁的 Fragment 名稱 */
    protected open val pageName: String? get() = javaClass.simpleName

    override fun onResume() {
        super.onResume()
        pageName?.let(usageTracker::enterPage)
    }

    override fun onPause() {
        usageTracker.leavePage()
        super.onPause()
    }

    /** 系統「移除動畫」開啟時為 false，所有自訂動畫都要先檢查（規格 4.1）。 */
    protected val animationsEnabled: Boolean
        get() = ValueAnimator.areAnimatorsEnabled()

    /** 內容避開系統列。有底部導覽列的頁面不加底部內距，由 BottomNavigationView 自己處理。 */
    protected fun applySystemBarInsets(root: View, padBottom: Boolean = true) {
        // 疊加在 layout 原本的內距上（例如頁面左右邊距），不覆蓋
        val left = root.paddingLeft
        val top = root.paddingTop
        val right = root.paddingRight
        val bottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(
                left + bars.left,
                top + bars.top,
                right + bars.right,
                bottom + if (padBottom) bars.bottom else 0,
            )
            insets
        }
    }
}

/**
 * 按鈕處理中：停用並以三點跳動取代文字（FR-AUTH-01「按鈕顯示進度並停用」、4.2、AN-15）。
 */
fun MaterialButton.showLoading(loading: Boolean, @StringRes text: Int) {
    isEnabled = !loading
    if (loading) {
        if (icon is BouncingDotsDrawable) return
        showDots(BouncingDotsDrawable(currentTextColor, resources.getDimension(R.dimen.parse_dot_size)))
    } else {
        hideDots()
        setText(text)
    }
}

/** AN-15：以三點取代文字；按鈕離開畫面時停止（循環動畫會一直持有 Activity） */
fun MaterialButton.showDots(dots: BouncingDotsDrawable) {
    hideDots()
    text = ""
    icon = dots
    iconTint = null
    iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
    iconPadding = 0
    dots.start()
    doOnDetach { dots.stop() }
}

fun MaterialButton.hideDots() {
    (icon as? BouncingDotsDrawable)?.stop()
    icon = null
}
