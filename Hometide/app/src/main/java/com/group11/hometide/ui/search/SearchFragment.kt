package com.group11.hometide.ui.search

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.graphics.drawable.ColorDrawable
import androidx.core.animation.doOnEnd
import androidx.core.content.ContextCompat
import com.group11.hometide.data.repository.TripDraft
import android.app.DatePickerDialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.LinearLayout
import android.widget.SimpleCursorAdapter
import android.widget.TextView
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.group11.hometide.HometideApp
import com.group11.hometide.R
import com.group11.hometide.data.local.entity.Operator
import com.group11.hometide.databinding.FragmentSearchBinding
import com.group11.hometide.provider.StationProvider
import com.group11.hometide.ui.auth.registerLoginPrompt
import com.group11.hometide.ui.base.BaseActivity
import com.group11.hometide.ui.base.asButtonForAccessibility
import com.group11.hometide.ui.result.ResultActivity
import com.group11.hometide.ui.routes.FavoriteCard
import com.group11.hometide.ui.routes.FavoriteTicketAdapter
import com.group11.hometide.ui.base.ExpandTransition
import com.group11.hometide.ui.widget.TearAnimator
import androidx.core.view.isInvisible
import com.group11.hometide.util.DateUtils
import com.group11.hometide.util.Passengers
import com.group11.hometide.util.labelRes
import com.group11.hometide.util.passengerText
import com.group11.hometide.util.monthDayWeekday
import kotlinx.coroutines.launch
import kotlin.math.floor
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** P3 查詢（規格 4.4、home.png、home_passenger.png、ai_confirm.png） */
class SearchFragment : Fragment(R.layout.fragment_search) {

    private val vm: SearchViewModel by viewModels {
        viewModelFactory {
            initializer {
                val c = (requireActivity().application as HometideApp).container
                SearchViewModel(c.transitRepository, c.authRepository, c.favoriteCards)
            }
        }
    }

    private val aiVm: AiQueryViewModel by viewModels {
        viewModelFactory {
            initializer {
                val c = (requireActivity().application as HometideApp).container
                AiQueryViewModel(c.aiRepository, c.authRepository, c.transitRepository)
            }
        }
    }

    private val showLoginPrompt = registerLoginPrompt()
    private var binding: FragmentSearchBinding? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = FragmentSearchBinding.bind(view).also { binding = it }
        bindAiCard(b)
        // FR-SRCH-04：訪客顯示登入提示；會員說明如何收藏
        b.tkFavEmpty.setOnClickListener { if (vm.state.value.isGuest) showLoginPrompt() else snackbar(getString(R.string.fav_member_hint)) }
        val favAdapter = FavoriteTicketAdapter(horizontal = true, onQuery = ::tearAndSearch)
        b.rvFavorites.adapter = favAdapter
        bindManualTicket(b)

        val recentAdapter = RecentAdapter(onClick = vm::searchRecent, onLongClick = vm::deleteRecent)
        b.rvRecent.adapter = recentAdapter

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.state.collect { s ->
                        if (b.spOperator.selectedItemPosition != s.operator.ordinal) b.spOperator.setSelection(s.operator.ordinal)
                        b.btnDate.text = getString(R.string.travel_date, requireContext().monthDayWeekday(s.travelDate))
                        b.tvPassengers.text = getString(R.string.passengers_label, requireContext().passengerText(s.passengers))
                        recentAdapter.defaultOperator = s.defaultOperator
                        recentAdapter.submitList(s.recent)
                        b.tvRecentTitle.isVisible = s.recent.isNotEmpty()
                    }
                }
                launch { vm.eventFlow.collect { onEvent(b, it) } }
                launch {
                    vm.favorites.collect { f ->
                        favAdapter.submitList(f.cards)
                        b.rvFavorites.isVisible = f.cards.isNotEmpty()
                        b.tkFavEmpty.isVisible = f.cards.isEmpty() && !f.loading
                        b.tvFavMore.isVisible = f.cards.size > 1
                    }
                }
            }
        }
    }

    /** AN-09：按鈕旋轉 180°；站名左右交錯換位，途中起站往上、迄站往下，不會疊在一起（實作者確認） */
    private fun playSwap(b: FragmentSearchBinding) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        listOf(b.actvOrigin, b.actvDest).forEach {
            it.translationX = 0f
            it.translationY = 0f
        }
        // 連點時也停在 180° 的倍數
        b.btnSwap.animate().rotation((floor(b.btnSwap.rotation / SWAP_ROTATION) + 1) * SWAP_ROTATION).setDuration(SWAP_MS).start()
        // 起站靠左、迄站靠右，文字已經互換：以文字實際的位置計算從哪裡滑過來
        fun width(v: TextView) = v.paint.measureText(v.text.toString())
        val left = b.actvOrigin.left + b.actvOrigin.paddingLeft
        val right = b.actvDest.right - b.actvDest.paddingRight
        val lift = resources.getDimension(R.dimen.swap_lift)
        // 文字已經互換：各自從對方的位置滑回來；連點時先停掉上一次
        swapAnimators.forEach { it.cancel() }
        val moves = listOf(
            Triple(b.actvOrigin, right - width(b.actvOrigin) - left, -lift),
            Triple(b.actvDest, left - (right - width(b.actvDest)), lift),
        ).filter { (v, _, _) -> v.text.isNotEmpty() }
        swapAnimators = moves.map { (v, from, up) ->
            ObjectAnimator.ofPropertyValuesHolder(
                v,
                PropertyValuesHolder.ofFloat(View.TRANSLATION_X, from, 0f),
                PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, 0f, up, 0f),
            ).setDuration(SWAP_MS).apply { start() }
        }
    }

    private var swapAnimators: List<ObjectAnimator> = emptyList()

    /** AN-05：撕下存根後才查詢；撕票中再點不反應 */
    private fun tearAndSearch(card: FavoriteCard, ticket: View) {
        if (tearing) return
        val stub = ticket.findViewById<View>(R.id.btnRouteQuery)
        tearing = true
        tornTicket = ticket
        vm.searchFavorite(card) // 與撕票同時查詢，撕完就能開
        TearAnimator.play(ticket, stub.width) {
            tearing = false
            if (!isAdded || binding == null) return@play
            stub.isInvisible = true // 本體留在原處，存根已撕走（回到本頁時恢復）
            pendingOpen?.let { open(it) }
            pendingOpen = null
        }
    }

    private var tearing = false
    private var tornTicket: View? = null
    private var pendingOpen: SearchViewModel.Event.OpenResult? = null

    private fun open(e: SearchViewModel.Event.OpenResult) {
        val intent = ResultActivity.intent(requireContext(), e.operator, e.originId, e.destId, e.date, e.passengers)
        // AN-03：從車票夾撕下的車票展開；其他來源一般開啟
        ExpandTransition.startExpanding(requireActivity(), intent, tornTicket?.takeIf { e.fromFavorite })
    }

    override fun onResume() {
        super.onResume()
        tornTicket?.findViewById<View>(R.id.btnRouteQuery)?.isVisible = true
        tornTicket = null
        binding?.let(::bindHeader) // 時段與日期可能在離開期間改變
        vm.ensureValidDate()
        vm.refreshFavorites()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) vm.refreshFavorites() // 分頁以 show／hide 切換
    }

    /** P5「＋ 新增」：捲到手動查詢並聚焦起站（規格 4.7） */
    fun focusManualSearch() {
        val b = binding ?: return
        b.tkManual.requestRectangleOnScreen(android.graphics.Rect(0, 0, b.tkManual.width, b.tkManual.height))
        b.actvOrigin.requestFocus()
    }

    /** FR-AI-04「修改」：內容填入空白車票並高亮 1 秒（從「下一班」開的確認卡也走這裡，FR-NEXT-05） */
    fun fillFromAi(draft: TripDraft) {
        val b = binding ?: return
        vm.fillFromAi(draft)
        b.actvOrigin.setText(draft.origin?.nameZh ?: draft.originText.orEmpty(), false)
        b.actvDest.setText(draft.dest?.nameZh ?: draft.destText.orEmpty(), false)
        b.tkManual.requestRectangleOnScreen(android.graphics.Rect(0, 0, b.tkManual.width, b.tkManual.height))
        val glow = ColorDrawable(ContextCompat.getColor(requireContext(), R.color.color_accent))
        b.tkManual.foreground = glow
        ObjectAnimator.ofInt(glow, "alpha", HIGHLIGHT_ALPHA, 0).apply {
            duration = HIGHLIGHT_MS
            doOnEnd { b.tkManual.foreground = null }
        }.start()
    }

    override fun onDestroyView() {
        binding = null
        super.onDestroyView()
    }

    /** FR-SRCH-05：問候語、標題、日期章 */
    private fun bindHeader(b: FragmentSearchBinding) {
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        b.tvGreeting.text = getString(R.string.search_greeting, DateUtils.weekdayNarrow(today), getString(SearchRules.periodRes(now.hour)))
        b.tvTitle.setText(SearchRules.titleRes(today))
        b.vDateStamp.setDate(today)
    }

    /** FR-AI-01～05；FR-SRCH-06：點範例句帶入輸入框並立即解析 */
    private fun bindAiCard(b: FragmentSearchBinding) {
        // NFR-07：字體放大時輸入框與按鈕同列會把提示句切掉，改為上下排列（B4）
        if (resources.configuration.fontScale > ONE_ROW_MAX_SCALE) {
            b.layoutAiRow.orientation = LinearLayout.VERTICAL
            b.etAiQuery.updateLayoutParams<LinearLayout.LayoutParams> {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                weight = 0f
            }
            b.btnParse.updateLayoutParams<LinearLayout.LayoutParams> {
                marginStart = 0
                topMargin = 2 * resources.getDimensionPixelSize(R.dimen.space_unit)
                gravity = Gravity.END
            }
        }
        bindAiInput(aiVm, b.etAiQuery, b.btnParse, ::snackbar, ::fillFromAi)
        b.chipGroupExamples.children.forEach { chip ->
            chip.setOnClickListener {
                if (aiVm.parsing.value) return@setOnClickListener // 解析中輸入框不可改（FR-AI-01）
                b.etAiQuery.setText((chip as TextView).text)
                b.etAiQuery.setSelection(b.etAiQuery.length())
                aiVm.parse(b.etAiQuery.text.toString())
            }
        }
    }

    /** FR-SRCH-01、02、03、FR-BUS-01 */
    private fun bindManualTicket(b: FragmentSearchBinding) {
        val labels = Operator.entries.map { getString(it.labelRes) }
        b.spOperator.adapter = ArrayAdapter(requireContext(), R.layout.item_operator_spinner, labels)
            .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        b.spOperator.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) =
                vm.selectOperator(Operator.entries[position], b.actvOrigin.text.toString(), b.actvDest.text.toString())
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        setUpStationInput(b.actvOrigin)
        setUpStationInput(b.actvDest)

        b.btnSwap.setOnClickListener {
            val origin = b.actvOrigin.text.toString()
            b.actvOrigin.setText(b.actvDest.text, false)
            b.actvDest.setText(origin, false)
            playSwap(b)
        }

        // NFR-07：文字樣式的按鈕，讀屏時仍讀成「按鈕」
        listOf(b.btnDate, b.tvPassengers, b.btnSearch).forEach { it.asButtonForAccessibility() }
        b.btnDate.setOnClickListener { pickDate() }
        // FR-SRCH-08：選擇乘客（只影響這次查詢；「設為我的預設」另寫入預設乘客）
        b.tvPassengers.setOnClickListener { PassengerSheet.show(this, REQUEST_PASSENGERS, vm.state.value.passengers) }
        childFragmentManager.setFragmentResultListener(REQUEST_PASSENGERS, viewLifecycleOwner) { _, r ->
            val p = Passengers.fromJson(r.getString(PassengerSheet.KEY_PASSENGERS))
            if (r.getBoolean(PassengerSheet.KEY_SET_DEFAULT)) vm.setDefaultPassengers(p)
            vm.setPassengers(p)
        }
        b.btnSearch.setOnClickListener { vm.submit(b.actvOrigin.text.toString(), b.actvDest.text.toString()) }
    }

    /** FR-SRCH-02：以 StationProvider 取得 Cursor，SimpleCursorAdapter 顯示中文站名 */
    private fun setUpStationInput(input: AutoCompleteTextView) {
        val adapter = SimpleCursorAdapter(
            requireContext(),
            android.R.layout.simple_dropdown_item_1line,
            null,
            arrayOf(COL_NAME),
            intArrayOf(android.R.id.text1),
            0,
        )
        adapter.setCursorToStringConverter { it.getString(it.getColumnIndexOrThrow(COL_NAME)) }
        adapter.setFilterQueryProvider { constraint ->
            val uri = StationProvider.queryUri(vm.state.value.operator, constraint?.toString().orEmpty())
            requireContext().contentResolver.query(uri, null, null, null, null)
        }
        input.setAdapter(adapter)
    }

    /** 4.4：DatePickerDialog，可選今天起 60 天內 */
    private fun pickDate() {
        val selected = vm.state.value.travelDate
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        DatePickerDialog(requireContext(), { _, y, m, d -> vm.setDate(LocalDate.of(y, m + 1, d)) },
            selected.year, selected.monthValue - 1, selected.dayOfMonth).apply {
            datePicker.minDate = today.atStartOfDay(zone).toInstant().toEpochMilli()
            datePicker.maxDate = today.plusDays(SearchRules.MAX_DAYS_AHEAD).atStartOfDay(zone).toInstant().toEpochMilli()
        }.show()
    }

    private fun onEvent(b: FragmentSearchBinding, e: SearchViewModel.Event) {
        when (e) {
            is SearchViewModel.Event.Message -> snackbar(if (e.arg == null) getString(e.res) else getString(e.res, e.arg))
            // 撕票還沒播完就先等（AN-05 → AN-03）
            is SearchViewModel.Event.OpenResult -> if (tearing && e.fromFavorite) pendingOpen = e else open(e)
            is SearchViewModel.Event.ClearStations -> {
                if (e.origin) b.actvOrigin.setText("", false)
                if (e.dest) b.actvDest.setText("", false)
            }
        }
    }

    private fun snackbar(text: String) {
        val activity = requireActivity() as BaseActivity
        activity.showSnackbar(text, anchor = activity.findViewById(R.id.bottomNav))
    }

    private companion object {
        const val COL_NAME = "name_zh"
        const val REQUEST_PASSENGERS = "search_passengers"
        const val SWAP_ROTATION = 180f
        const val SWAP_MS = 300L
        const val HIGHLIGHT_ALPHA = 90 // 芥末黃半透明疊在車票上
        const val HIGHLIGHT_MS = 1_000L
        const val ONE_ROW_MAX_SCALE = 1.15f // 同 ResultActivity
    }
}
