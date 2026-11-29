package com.group11.hometide.util

import androidx.appcompat.app.AppCompatDelegate
import com.group11.hometide.data.local.SettingsStore.ThemeMode

/** FR-SET-01：外觀設定 → AppCompat 的夜間模式 */
val ThemeMode.nightMode: Int
    get() = when (this) {
        ThemeMode.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        ThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
        ThemeMode.DARK -> AppCompatDelegate.MODE_NIGHT_YES
    }
