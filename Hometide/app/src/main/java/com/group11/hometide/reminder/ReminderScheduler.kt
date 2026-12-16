package com.group11.hometide.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.group11.hometide.data.local.entity.TripReminder
import com.group11.hometide.receiver.ReminderReceiver

/**
 * AlarmManager 包裝（FR-RMD-02）：可用精準鬧鐘時 `setExactAndAllowWhileIdle(RTC_WAKEUP, …)`；
 * 使用者未開啟「鬧鐘與提醒」（SCHEDULE_EXACT_ALARM）時退回 `setAndAllowWhileIdle`（可能延遲數分鐘）。
 * PendingIntent 以 reminderId 為 requestCode，FLAG_IMMUTABLE | FLAG_UPDATE_CURRENT。
 */
class ReminderScheduler(context: Context) {

    private val app = context.applicationContext
    private val alarms = app.getSystemService(AlarmManager::class.java)

    fun schedule(reminder: TripReminder) {
        val pi = pendingIntent(reminder.id)
        if (canExact(app)) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.triggerAt, pi)
                return
            } catch (_: SecurityException) {
                // 檢查後到排程前權限剛被撤銷：退回非精準
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.triggerAt, pi)
    }

    fun cancel(reminderId: Long) {
        alarms.cancel(pendingIntent(reminderId))
    }

    companion object {
        /** Android 12 以下不需權限；12 以上看使用者是否開啟「鬧鐘與提醒」 */
        fun canExact(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

        /** P5 橫幅「前往設定 ›」：本 App 的「鬧鐘與提醒」設定頁 */
        fun settingsIntent(context: Context): Intent =
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
    }

    private fun pendingIntent(id: Long): PendingIntent = PendingIntent.getBroadcast(
        app,
        id.toInt(),
        Intent(app, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION).putExtra(ReminderReceiver.EXTRA_ID, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
