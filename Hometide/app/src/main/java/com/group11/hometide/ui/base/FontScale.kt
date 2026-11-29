package com.group11.hometide.ui.base

import android.content.res.Resources
import android.os.Build
import android.util.TypedValue
import android.widget.TextView

/** NFR-07：1.3 倍以內照系統字體；更大時只有固定寬度的欄位（時刻、票價、提醒鈕）停在 1.3 倍，避免折行或被切掉（TC-27，實作者確認） */
private const val MAX_FIXED_COLUMN_SCALE = 1.3f

val Resources.fontScale: Float get() = configuration.fontScale

fun capFontScale(vararg views: TextView) {
    if (views.first().resources.fontScale <= MAX_FIXED_COLUMN_SCALE) return
    views.forEach {
        // Android 14 起大字的放大不是線性的：先換回設計的 sp，再乘上限
        val dm = it.resources.displayMetrics
        val sp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            TypedValue.deriveDimension(TypedValue.COMPLEX_UNIT_SP, it.textSize, dm)
        } else {
            @Suppress("DEPRECATION")
            it.textSize / dm.scaledDensity
        }
        it.setTextSize(TypedValue.COMPLEX_UNIT_PX, minOf(it.textSize, sp * MAX_FIXED_COLUMN_SCALE * dm.density))
    }
}
