package com.group11.hometide.ui.profile

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.group11.hometide.HometideApp
import com.group11.hometide.R
import com.group11.hometide.data.local.SettingsStore.ThemeMode
import com.group11.hometide.databinding.FragmentProfileBinding
import com.group11.hometide.ui.auth.LoginActivity
import com.group11.hometide.ui.auth.registerLoginPrompt
import com.group11.hometide.ui.base.asButtonForAccessibility
import com.group11.hometide.ui.base.fontScale
import com.group11.hometide.ui.search.PassengerSheet
import com.group11.hometide.util.Passengers
import com.group11.hometide.util.nightMode
import com.group11.hometide.util.passengerText
import com.group11.hometide.util.labelRes
import kotlinx.coroutines.launch
import android.content.Intent
import com.group11.hometide.ui.feedback.FeedbackActivity
import android.text.Spannable
import android.text.SpannableString
import android.text.style.RelativeSizeSpan
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.TextView
import com.group11.hometide.data.repository.UsageStats
import com.group11.hometide.databinding.ItemPageBarBinding

/** P6 個人（規格 4.8）：會員證（含預設乘客 FR-SET-02）、我的乘車紀錄（FR-USG-04）、登出 */
class ProfileFragment : Fragment(R.layout.fragment_profile) {

    private val vm: ProfileViewModel by viewModels {
        viewModelFactory {
            initializer {
                val c = (requireActivity().application as HometideApp).container
                ProfileViewModel(c.authRepository, c.usageRepository, c.settingsStore)
            }
        }
    }

    // 登入成功後 profile Flow 會自動更新，這裡不需額外處理
    private val showLoginPrompt = registerLoginPrompt()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentProfileBinding.bind(view)
        binding.btnMemberLogin.setOnClickListener { showLoginPrompt() }
        binding.btnLogout.setOnClickListener { confirmLogout() }
        // FR-FB：訪客也能送出回饋（7.4，實作者確認）
        binding.btnFeedback.setOnClickListener { startActivity(Intent(requireContext(), FeedbackActivity::class.java)) }
        bindStats(binding)
        bindTheme(binding)
        // 字體大於 1.3 倍時並排放不下，改上下排（TC-27）
        if (resources.fontScale > SIDE_BY_SIDE_MAX_SCALE) {
            binding.layoutMemberDefaults.orientation = LinearLayout.VERTICAL
            binding.layoutMemberDefaults.gravity = Gravity.START
            binding.tvDefaultOperator.updateLayoutParams<LinearLayout.LayoutParams> {
                width = ViewGroup.LayoutParams.WRAP_CONTENT
                weight = 0f
            }
        }
        // FR-SET-02：會員在會員證上、訪客在登入按鈕下方；開啟同一個選擇乘客面板（設為預設）
        listOf(binding.tvDefaultPassengers, binding.tvGuestPassengers).forEach { tv ->
            tv.asButtonForAccessibility()
            tv.setOnClickListener { PassengerSheet.show(this, REQUEST_PASSENGERS, vm.defaultPassengers.value, forDefault = true) }
        }
        childFragmentManager.setFragmentResultListener(REQUEST_PASSENGERS, viewLifecycleOwner) { _, r ->
            vm.setDefaultPassengers(Passengers.fromJson(r.getString(PassengerSheet.KEY_PASSENGERS)))
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.defaultPassengers.collect { p ->
                        val text = getString(R.string.member_default_passengers, requireContext().passengerText(p))
                        binding.tvDefaultPassengers.text = text
                        binding.tvGuestPassengers.text = text
                    }
                }
                vm.state.collect { state ->
                    val member = (state as? ProfileViewModel.UiState.Member)?.profile
                    binding.layoutMember.isVisible = member != null
                    binding.btnLogout.isVisible = member != null
                    binding.btnMemberLogin.isVisible = state == ProfileViewModel.UiState.Guest
                    binding.tvGuestPassengers.isVisible = state == ProfileViewModel.UiState.Guest
                    if (member != null) {
                        binding.tvNickname.text = member.nickname
                        binding.tvEmail.text = member.email
                        binding.tvDefaultOperator.text =
                            getString(R.string.member_default_operator, getString(member.defaultOperator.labelRes))
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshStats()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) vm.refreshStats() // 分頁以 show／hide 切換
    }

    /** FR-SET-01：選擇後儲存並立即套用（畫面會重建，停在本頁） */
    private fun bindTheme(binding: FragmentProfileBinding) {
        val modes = ThemeMode.entries
        binding.spTheme.adapter = ArrayAdapter(requireContext(), R.layout.item_feedback_category, modes.map { getString(it.label) })
            .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        // 目前值以已套用的為準，建立畫面時的自動選取不會重複套用
        val current = AppCompatDelegate.getDefaultNightMode()
        binding.spTheme.setSelection(modes.indexOfFirst { it.nightMode == current }.coerceAtLeast(0), false)
        binding.spTheme.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val mode = modes[position]
                if (mode.nightMode == AppCompatDelegate.getDefaultNightMode()) return
                vm.setThemeMode(mode)
                AppCompatDelegate.setDefaultNightMode(mode.nightMode)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private val ThemeMode.label: Int
        get() = when (this) {
            ThemeMode.SYSTEM -> R.string.theme_system
            ThemeMode.LIGHT -> R.string.theme_light
            ThemeMode.DARK -> R.string.theme_dark
        }

    /** FR-USG-04 */
    private fun bindStats(binding: FragmentProfileBinding) {
        binding.spRange.adapter = ArrayAdapter(requireContext(), R.layout.item_operator_spinner, StatRange.entries.map { getString(it.label) })
            .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        binding.spRange.setSelection(vm.stats.value.range.ordinal, false)
        binding.spRange.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = vm.setRange(StatRange.entries[position])
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.stats.collect { renderStats(binding, it.stats) }
            }
        }
    }

    private fun renderStats(binding: FragmentProfileBinding, stats: UsageStats?) {
        binding.tvOpenCount.text = (stats?.openCount ?: 0).toString()
        // 「46分」：單位字縮小（profile.png）
        val minutes = UsageRules.minutes(stats?.totalMs ?: 0).toString()
        binding.tvTotalTime.text = SpannableString(minutes + getString(R.string.stat_minutes_unit)).apply {
            setSpan(RelativeSizeSpan(UNIT_SCALE), minutes.length, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val box = binding.layoutPageBars
        box.removeAllViews()
        val pages = stats?.pages.orEmpty()
        if (pages.isEmpty()) {
            // 實作者確認：沒有紀錄時的提示
            TextView(requireContext()).apply {
                setText(R.string.stat_empty)
                setTextAppearance(R.style.TextAppearance_Hometide_Body)
                setTextColor(requireContext().getColor(R.color.color_on_surface_muted))
                resources.getDimensionPixelSize(R.dimen.stat_empty_padding).let { setPadding(0, it, 0, it) }
                box.addView(this)
            }
            return
        }
        val max = pages.first().durationMs
        pages.forEach { p ->
            val row = ItemPageBarBinding.inflate(layoutInflater, box, true)
            val name = UsageRules.pageLabel(p.pageName)?.let(::getString) ?: p.pageName
            // 未滿 60 秒顯示「不到 1 分」，其餘四捨五入
            val time = if (p.durationMs < MS_PER_MIN) getString(R.string.stat_page_under_minute)
            else getString(R.string.stat_page_minutes, UsageRules.minutes(p.durationMs).toInt())
            row.tvPageName.text = name
            row.tvPageTime.text = time
            row.pbPage.progress = UsageRules.barPercent(p.durationMs, max)
            row.root.contentDescription = getString(R.string.stat_page_desc, name, time)
        }
    }

    private companion object {
        const val REQUEST_PASSENGERS = "profile_passengers"
        const val UNIT_SCALE = 0.55f
        const val SIDE_BY_SIDE_MAX_SCALE = 1.3f
        const val MS_PER_MIN = 60_000L
    }

    /** FR-AUTH-05：確認後登出並清除堆疊回 P1 */
    private fun confirmLogout() {
        MaterialAlertDialogBuilder(requireContext())
            .setMessage(R.string.logout_confirm)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_confirm) { _, _ ->
                // 登出期間 Fragment 可能已分離，先取 applicationContext（Intent 已含 NEW_TASK）
                val app = requireContext().applicationContext
                vm.logout { app.startActivity(LoginActivity.intentAfterLogout(app)) }
            }
            .show()
    }
}
