package com.group11.hometide.receiver

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.group11.hometide.HometideApp
import kotlinx.coroutines.launch

/**
 * 開機重排（FR-RMD-04、規格 10.2）：AlarmManager 的排程開機後會消失，
 * 觸發時間未過的重新排程；觸發時間已過但發車時間未過的立即發出通知。
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        // 開機，或使用者剛開啟「鬧鐘與提醒」（重排成精準鬧鐘，FR-RMD-02）
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED) return
        val app = context.applicationContext as HometideApp
        val pending = goAsync()
        app.appScope.launch {
            try {
                restore(app)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** 開機與 App 每次啟動都呼叫（強制停止也會清掉 AlarmManager 排程）；重複排程以同一 requestCode 取代，補發以狀態更新防重複 */
        suspend fun restore(app: HometideApp) {
            val due = app.container.reminderRepository.rescheduleAfterBoot(app.container.authRepository.currentUid)
            val now = System.currentTimeMillis()
            due.forEach { ReminderReceiver.notify(app, it, ReminderReceiver.minutesLeft(it, now)) }
        }
    }
}
