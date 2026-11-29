package com.group11.hometide.ui.result

import android.animation.Keyframe
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.group11.hometide.R
import com.group11.hometide.data.local.entity.Operator
import com.group11.hometide.data.local.entity.TimetableCache
import com.group11.hometide.databinding.ItemTimelineTrainBinding
import com.group11.hometide.databinding.ItemFareRowBinding
import com.group11.hometide.ui.base.asButtonForAccessibility
import com.group11.hometide.ui.base.capFontScale
import com.group11.hometide.ui.base.fontScale
import com.group11.hometide.util.FareLine
import com.group11.hometide.util.FareTotal
import com.group11.hometide.util.labelRes
import com.group11.hometide.util.priceText

/** P4 時間軸（規格 4.6；FR-RES-01～03、07、FR-BUS-02～04）。 */
class TimelineAdapter(
    private val onRemind: (ResultViewModel.Item) -> Unit,
    private val onToggleDetail: (trainNo: String) -> Unit,
) : ListAdapter<ResultViewModel.Item, TimelineAdapter.Holder>(Diff) {

    class Holder(val binding: ItemTimelineTrainBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val b = ItemTimelineTrainBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        capFontScale(b.tvHour, b.tvTime, b.tvFare, b.tvFareMix, b.btnRemind, b.chipStatus)
        // 字體放大時時刻會伸到章的位置：章移到下方（NFR-07）
        if (parent.resources.fontScale > STAMP_CENTER_MAX_SCALE) {
            b.vDepartedStamp.updateLayoutParams<FrameLayout.LayoutParams> { gravity = Gravity.BOTTOM or Gravity.END }
        }
        return Holder(b)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = getItem(position)
        val (train, status) = item
        val b = holder.binding
        val ctx = b.root.context
        val departed = status == TrainStatus.Departed

        b.tvHour.text = train.departTime
        b.tvTrainMeta.text = metaText(ctx, train)
        b.tvTime.text = ctx.getString(R.string.train_time, train.departTime, train.arriveTime)
        bindFare(b, item)

        val color = status.colorRes
        b.vNode.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, color))
        b.chipStatus.isVisible = status.labelRes != null
        status.labelRes?.let { res ->
            b.chipStatus.text = status.minutes?.let { ctx.getString(res, it) } ?: ctx.getString(res)
            tint(b.chipStatus, color)
        }

        b.chipFacilities.removeAllViews()
        facilityTags(train).forEach { (text, tagColor) ->
            val tag = LayoutInflater.from(ctx).inflate(R.layout.item_tag, b.chipFacilities, false) as TextView
            tag.setText(text)
            capFontScale(tag)
            tint(tag, tagColor)
            b.chipFacilities.addView(tag)
        }

        // 重用的列可能還在播 AN-14：先停下並還原
        listOf(b.tkTrain, b.vNode, b.tvHour).forEach { it.animate().cancel() }
        b.vDepartedStamp.resetStamp()
        // 換成另一班車才收起「已預約」章（同一班更新內容時，章可能正在播）
        val key = train.trainNo to train.departTime
        if (b.root.getTag(R.id.vReservedStamp) != key) {
            b.root.setTag(R.id.vReservedStamp, key)
            cancelReserved(b)
            b.vReservedStamp.resetStamp()
            b.vReservedStamp.isVisible = false
            b.btnRemind.rotation = 0f
        }

        // FR-RES-03：已開出 → 車票與節點透明度 45%、隱藏提醒、蓋「已開出」章
        val alpha = if (departed) DEPARTED_ALPHA else 1f
        b.tkTrain.alpha = alpha
        b.vNode.alpha = alpha
        b.tvHour.alpha = alpha
        b.btnRemind.isVisible = !departed
        b.vDepartedStamp.isVisible = departed
        b.btnRemind.setOnClickListener { onRemind(item) }
        // 已設定提醒：「🔔 前 15 分」（實作者確認）
        b.btnRemind.text = item.reminder?.let { ctx.getString(R.string.btn_remind_set, it.remindBeforeMin) } ?: ctx.getString(R.string.btn_remind)
        // FR-RES-07：點車票本體展開／收合（「提醒」有自己的點擊，不會觸發）
        b.tkTrain.setOnClickListener { onToggleDetail(train.trainNo) }
        b.tkTrain.asButtonForAccessibility()
        ViewCompat.setStateDescription(b.tkTrain, ctx.getString(if (item.expanded) R.string.fare_detail_expanded else R.string.fare_detail_collapsed))
    }

    /** AN-07：設定提醒成功。鈴鐺搖晃 400 ms，存根蓋「已預約」章，停 0.8 秒後淡出（實作者確認） */
    fun playReserved(rv: RecyclerView, trainNo: String) {
        val pos = currentList.indexOfFirst { it.train.trainNo == trainNo }
        val b = (rv.findViewHolderForAdapterPosition(pos) as? Holder)?.binding ?: return
        if (!ValueAnimator.areAnimatorsEnabled()) return
        val angles = listOf(0f to 0f, .15f to 14f, .3f to -12f, .5f to 9f, .7f to -6f, .85f to 3f, 1f to 0f)
        cancelReserved(b)
        b.btnRemind.pivotX = b.btnRemind.width / 2f
        b.btnRemind.pivotY = 0f
        ObjectAnimator.ofPropertyValuesHolder(
            b.btnRemind,
            PropertyValuesHolder.ofKeyframe(View.ROTATION, *angles.map { (t, v) -> Keyframe.ofFloat(t, v) }.toTypedArray()),
        ).setDuration(RING_MS).also { b.btnRemind.setTag(R.id.btnRemind, it) }.start()
        val stamp = b.vReservedStamp
        stamp.alpha = 0f
        stamp.isVisible = true
        stamp.playStampAnimation(RING_MS)
        // 章會疊在票種文字上：蓋下時文字變淡，章收起時恢復（實作者確認）
        b.tvFareMix.animate().alpha(RESERVED_TEXT_ALPHA).setStartDelay(RING_MS).setDuration(RESERVED_FADE_MS).start()
        val fade = Runnable {
            b.tvFareMix.animate().alpha(1f).setStartDelay(0).setDuration(RESERVED_FADE_MS).start()
            stamp.animate().alpha(0f).setStartDelay(0).setDuration(RESERVED_FADE_MS).setInterpolator(null)
                .withEndAction { stamp.isVisible = false }.start()
        }
        stamp.setTag(R.id.vReservedStamp, fade)
        stamp.postDelayed(fade, RING_MS + STAMP_TOTAL_MS + RESERVED_HOLD_MS)
    }

    /** 這一列換成別班車，或重新設定提醒：停掉上一次的鈴鐺與淡出計時 */
    private fun cancelReserved(b: ItemTimelineTrainBinding) {
        (b.btnRemind.getTag(R.id.btnRemind) as? ObjectAnimator)?.cancel()
        b.btnRemind.rotation = 0f
        b.tvFareMix.animate().cancel()
        b.tvFareMix.alpha = 1f
        (b.vReservedStamp.getTag(R.id.vReservedStamp) as? Runnable)?.let(b.vReservedStamp::removeCallbacks)
    }

    private var animateDeparture = false

    /** submitList 前呼叫：剛好只有一班開出才播 AN-14（同一畫面同時只播一個強調動畫），一次越過多班時直接切換 */
    fun prepareDeparture(items: List<ResultViewModel.Item>) {
        val before = currentList.filter { it.status != TrainStatus.Departed }.map { it.train.trainNo to it.train.departTime }.toSet()
        val count = items.count { it.status == TrainStatus.Departed && (it.train.trainNo to it.train.departTime) in before }
        if (count > 0) animateDeparture = count == 1
    }

    /** AN-14：被「現在」線越過的那一刻，先維持原樣再變淡（300 ms），接著蓋「已開出」章 */
    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        onBindViewHolder(holder, position)
        if (DEPARTED !in payloads || !animateDeparture || !ValueAnimator.areAnimatorsEnabled()) return
        val b = holder.binding
        listOf(b.tkTrain, b.vNode, b.tvHour).forEach {
            it.alpha = 1f
            it.animate().alpha(DEPARTED_ALPHA).setStartDelay(FADE_DELAY_MS).setDuration(FADE_MS).start()
        }
        b.vDepartedStamp.playStampAnimation(FADE_DELAY_MS + STAMP_DELAY_MS)
    }

    /**
     * FR-RES-02 存根：一種票種一人顯示單價＋票種名稱，否則總價＋組合（「全票2・孩童1」）；
     * 任一票種查無時總價「—」並加一行「<票種>查無」；任一單價為約略值時加「約」。
     */
    private fun bindFare(b: ItemTimelineTrainBinding, item: ResultViewModel.Item) {
        val ctx = b.root.context
        val fare = item.fare
        val mix = fare.lines.singleOrNull()?.takeIf { it.count == 1 }?.let { ctx.getString(it.fareClass.labelRes) }
            ?: fare.lines.joinToString(ctx.getString(R.string.pax_separator)) { ctx.getString(R.string.pax_mix_item, ctx.getString(it.fareClass.labelRes), it.count) }
        val missing = if (item.faresLoaded) missingText(ctx, fare) else null
        b.tvFare.text = ctx.priceText(if (item.faresLoaded) fare.total else null, fare.approx)
        b.tvFareMix.text = listOfNotNull(mix, missing?.let { ctx.getString(R.string.fare_missing, it) }).joinToString(LINE_BREAK)

        // FR-RES-07 明細：查無的票種單價「查無」、小計「—」；合計「—」並說明
        b.layoutFareDetail.isVisible = item.expanded
        if (!item.expanded) return
        (b.rvFareRows.adapter as? FareRowAdapter ?: FareRowAdapter().also { b.rvFareRows.adapter = it }).submit(fare.lines, item.faresLoaded)
        b.tvDetailTotal.text = ctx.priceText(if (item.faresLoaded) fare.total else null, fare.approx)
        b.tvDetailNote.isVisible = missing != null
        missing?.let { b.tvDetailNote.text = ctx.getString(R.string.fare_detail_note, typeName(item.train), it) }
    }

    /** 查無的票種，以「、」連接；沒有查無時為 null */
    private fun missingText(ctx: Context, fare: FareTotal): String? =
        fare.missing.takeIf { it.isNotEmpty() }?.joinToString(ctx.getString(R.string.fare_class_joiner)) { ctx.getString(it.labelRes) }

    /** 明細說明的「車種」：鐵路為車種名稱，國道客運為路線號 */
    private fun typeName(t: TimetableCache): String =
        if (t.operator == Operator.BUS) t.trainTypeCode ?: t.trainNo else t.trainTypeName ?: t.trainTypeCode.orEmpty()

    private fun metaText(ctx: Context, t: TimetableCache): String {
        val h = t.durationMin / 60
        val m = t.durationMin % 60
        return if (t.operator == Operator.BUS) {
            // FR-BUS-04：「業者 路線號」＋「約 H:mm」
            ctx.getString(
                R.string.meta_with_extra,
                ctx.getString(R.string.bus_meta, t.trainTypeName.orEmpty(), t.trainTypeCode ?: t.trainNo),
                ctx.getString(R.string.duration_about, h, m),
            )
        } else {
            val head = ctx.getString(R.string.train_meta, t.trainTypeName.orEmpty(), t.trainNo)
            val line = when (t.tripLine) {
                1 -> ctx.getString(R.string.line_mountain)
                2 -> ctx.getString(R.string.line_sea)
                else -> null
            }
            val tail = listOfNotNull(line, ctx.getString(R.string.duration, h, m)).joinToString("・")
            ctx.getString(R.string.meta_with_extra, head, tail)
        }
    }

    private fun facilityTags(t: TimetableCache): List<Pair<Int, Int>> = buildList {
        if (t.operator == Operator.BUS) {
            if (t.arriveEstimated) add(R.string.tag_arrive_estimated to R.color.color_facility)
        } else {
            add((if (t.reservedSeat) R.string.tag_reserved else R.string.tag_unreserved) to R.color.color_facility)
            if (t.bikeAllowed) add(R.string.tag_bike to R.color.color_facility)
        }
    }

    /** 標籤：外框與字同色、底透明（backgroundTint 會連內部一起填滿，所以直接改框線色） */
    private fun tint(view: TextView, @ColorRes color: Int) {
        val c = ContextCompat.getColor(view.context, color)
        view.setTextColor(c)
        (view.background.mutate() as GradientDrawable).setStroke(view.resources.getDimensionPixelSize(R.dimen.tag_stroke), c)
    }

    private object Diff : DiffUtil.ItemCallback<ResultViewModel.Item>() {
        override fun areItemsTheSame(a: ResultViewModel.Item, b: ResultViewModel.Item) =
            a.train.trainNo == b.train.trainNo && a.train.departTime == b.train.departTime
        override fun areContentsTheSame(a: ResultViewModel.Item, b: ResultViewModel.Item) = a == b
        override fun getChangePayload(a: ResultViewModel.Item, b: ResultViewModel.Item): Any? =
            when {
                a.status != TrainStatus.Departed && b.status == TrainStatus.Departed -> DEPARTED
                a.reminder != b.reminder -> REMINDER // 有 payload 才會沿用同一列，AN-07 不被換列打斷
                else -> null
            }
    }

    private companion object {
        const val DEPARTED_ALPHA = 0.45f
        const val DEPARTED = "departed"
        const val REMINDER = "reminder"
        const val RING_MS = 400L
        const val STAMP_CENTER_MAX_SCALE = 1.15f
        const val RESERVED_HOLD_MS = 800L
        const val RESERVED_FADE_MS = 200L
        const val RESERVED_TEXT_ALPHA = 0.15f
        const val FADE_DELAY_MS = 450L // 等「現在」線移過去
        const val FADE_MS = 300L
        const val STAMP_DELAY_MS = 150L
        const val STAMP_TOTAL_MS = 220L
        const val LINE_BREAK = "\n"
    }
}

/** 票價明細各列（FR-RES-07，item_fare_row）。資料少（最多 5 列），直接整份重繪 */
private class FareRowAdapter : RecyclerView.Adapter<FareRowAdapter.Holder>() {

    class Holder(val binding: ItemFareRowBinding) : RecyclerView.ViewHolder(binding.root)

    private var lines: List<FareLine> = emptyList()
    private var loaded = true

    @SuppressLint("NotifyDataSetChanged")
    fun submit(lines: List<FareLine>, loaded: Boolean) {
        this.lines = lines
        this.loaded = loaded
        notifyDataSetChanged()
    }

    override fun getItemCount() = lines.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemFareRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val line = lines[position]
        val b = holder.binding
        val ctx = b.root.context
        b.tvClass.text = ctx.getString(R.string.fare_row_class, ctx.getString(line.fareClass.labelRes), line.count)
        b.tvUnit.text = when {
            !loaded -> ctx.getString(R.string.fare_unknown)
            line.unit == null -> ctx.getString(R.string.fare_unit_missing)
            else -> ctx.priceText(line.unit, line.approx)
        }
        b.tvSubtotal.text = ctx.priceText(line.subtotal, line.approx)
    }
}
