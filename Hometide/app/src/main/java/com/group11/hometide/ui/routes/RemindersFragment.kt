package com.group11.hometide.ui.routes

import android.graphics.Canvas
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.os.Bundle
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.group11.hometide.R
import com.group11.hometide.databinding.FragmentRemindersBinding
import com.group11.hometide.ui.base.BaseActivity
import com.group11.hometide.reminder.ReminderScheduler
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.group11.hometide.ui.base.NotificationPermission
import com.group11.hometide.ui.base.asButtonForAccessibility
import kotlinx.coroutines.launch

/** P5「出發提醒」分頁（FR-FAV-05；reminders.png）：已預約的提醒可左滑取消（同時取消 AlarmManager） */
class RemindersFragment : Fragment(R.layout.fragment_reminders) {

    private val vm get() = (requireParentFragment() as MyRoutesFragment).vm

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = FragmentRemindersBinding.bind(view)
        val adapter = ReminderAdapter()
        b.rvReminders.adapter = adapter
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT) {
            override fun onMove(rv: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder) = false

            override fun getSwipeDirs(rv: RecyclerView, holder: RecyclerView.ViewHolder): Int {
                val pos = holder.bindingAdapterPosition
                return if (pos >= 0 && adapter.canCancel(pos)) ItemTouchHelper.LEFT else 0
            }

            override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) {
                adapter.currentList.getOrNull(holder.bindingAdapterPosition)?.let(vm::cancelReminder)
            }

            override fun onChildDraw(
                c: Canvas,
                rv: RecyclerView,
                holder: RecyclerView.ViewHolder,
                dX: Float,
                dY: Float,
                actionState: Int,
                isCurrentlyActive: Boolean,
            ) {
                val hb = (holder as ReminderAdapter.Holder).binding
                hb.vCancelBg.visibility = if (dX < 0) View.VISIBLE else View.INVISIBLE
                getDefaultUIUtil().onDraw(c, rv, hb.tkReminder, dX, dY, actionState, isCurrentlyActive)
            }

            override fun clearView(rv: RecyclerView, holder: RecyclerView.ViewHolder) {
                val hb = (holder as ReminderAdapter.Holder).binding
                hb.vCancelBg.visibility = View.INVISIBLE
                getDefaultUIUtil().clearView(hb.tkReminder)
            }
        }).attachToRecyclerView(b.rvReminders)

        b.tvPermissionBanner.setOnClickListener {
            val ctx = requireContext()
            val target = if (NotificationPermission.isEnabled(ctx)) ReminderScheduler.settingsIntent(ctx) else NotificationPermission.settingsIntent(ctx)
            try {
                startActivity(target)
            } catch (_: ActivityNotFoundException) {
                // 少數 OEM 沒有該設定頁：開 App 資訊頁
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
            }
        }
        b.tvPermissionBanner.asButtonForAccessibility()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // 從系統設定回來時重新檢查
                // 通知未開優先提示；通知已開但未開精準鬧鐘時提示「鬧鐘與提醒」（FR-RMD-02）
                val ctx = requireContext()
                val banner = when {
                    !NotificationPermission.isEnabled(ctx) -> R.string.permission_banner
                    !ReminderScheduler.canExact(ctx) -> R.string.exact_alarm_banner
                    else -> null
                }
                b.tvPermissionBanner.isVisible = banner != null
                banner?.let { b.tvPermissionBanner.text = bannerText(it) }
                launch {
                    // 停在畫面時，發車時間過了也要變成「已使用」：每 60 秒重繪
                    while (true) {
                        kotlinx.coroutines.delay(REFRESH_MS)
                        adapter.notifyItemRangeChanged(0, adapter.itemCount)
                    }
                }
                launch {
                    vm.reminders.collect { list ->
                        adapter.submitList(list)
                        b.tkRemindersEmpty.isVisible = list.isEmpty()
                    }
                }
                launch {
                    vm.reminderMessages.collect { res ->
                        // 取消失敗時把卡片放回原位
                        adapter.notifyItemRangeChanged(0, adapter.itemCount)
                        val activity = requireActivity() as BaseActivity
                        activity.showSnackbar(res, anchor = activity.findViewById(R.id.bottomNav))
                    }
                }
            }
        }
    }

    /** 「🔕 通知權限未開啟，提醒可能無法送達　前往設定 ›」，後半段藏青粗體 */
    private fun bannerText(message: Int): CharSequence = SpannableStringBuilder(getString(message)).append("\u3000").apply {
        val start = length
        append(getString(R.string.permission_banner_action))
        setSpan(StyleSpan(Typeface.BOLD), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(ForegroundColorSpan(ContextCompat.getColor(requireContext(), R.color.color_primary)), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private companion object {
        const val REFRESH_MS = 60_000L
    }
}
