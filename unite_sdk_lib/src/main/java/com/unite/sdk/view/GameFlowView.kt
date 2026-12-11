package com.unite.sdk.view

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.unite.sdk.GameSlotSdk
import com.unite.sdk.R
import com.unite.sdk.game.GameLauncher
import com.unite.sdk.network.Api
import com.unite.sdk.network.ComponentApi
import com.unite.sdk.network.HttpUtil
import com.unite.sdk.slot.GameFlowSequence
import com.unite.sdk.slot.SlotListener
import com.unite.sdk.tracking.TrackingReporter
import com.unite.sdk.utils.ClickGuard
import com.unite.sdk.utils.Device
import com.unite.sdk.utils.ImageLoader
import com.unite.sdk.utils.ImpressionTracker
import com.unite.sdk.utils.PublicIp
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/** Up to nine distinct, image-ready games in source order, three square icons per row. */
class GameFlowView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : ViewGroup(context, attrs, defStyleAttr), HomeContentSource {
    private data class Tile(val entry: GameFlowSequence.Entry, val image: Drawable)
    private var slot = ""
    private var placement: Placement? = null
    private var listener: SlotListener? = null
    private var stateListener: ((ComponentContentState) -> Unit)? = null
    private var displayed = emptyMap<String, Tile>()
    private var identity: List<String>? = null
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private var metrics = GameFlowGridMetrics(context, titlesEnabled = false)
    private val tracker = ImpressionTracker(this) { ids ->
        if (identity != ComponentApi.identity()) return@ImpressionTracker
        for (id in ids) {
            val e = displayed[id]?.entry ?: continue
            TrackingReporter.reportGameFlowEvent("show", e.game, slot, e.position)
            runCatching { listener?.onSlotShow(e.game, slot) }
        }
    }.apply { eligible = { visibleToUser() } }

    init {
        val values = context.obtainStyledAttributes(attrs, intArrayOf(R.attr.slotId), defStyleAttr, 0)
        slot = values.getString(0).orEmpty().trim()
        values.recycle()
        if (slot.isNotEmpty()) placement = Placement(slot, listOf(this), null)
    }

    /** Show the game name below each icon. Off by default; changing it does not reload the slot. */
    fun setGameTitlesEnabled(enabled: Boolean) {
        if (enabled == metrics.titlesEnabled) return
        updateGeometry(enabled)
    }

    private fun updateGeometry(titlesEnabled: Boolean) {
        metrics = GameFlowGridMetrics(context, titlesEnabled)
        for (i in 0 until childCount) updateCaption(getChildAt(i) as LinearLayout)
        requestLayout()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateGeometry(metrics.titlesEnabled)
    }

    private fun updateCaption(cell: LinearLayout) {
        if (cell.childCount > 1) cell.removeViewAt(1)
        if (!metrics.titlesEnabled) return
        val caption = GameFlowGridMetrics.caption(context, cell.contentDescription.toString())
        cell.addView(caption, LinearLayout.LayoutParams(-1, metrics.titleHeight).apply { topMargin = metrics.titleGap })
    }

    fun setSlotListener(value: SlotListener?) { listener = value }
    override fun setContentStateListener(listener: ((ComponentContentState) -> Unit)?) { stateListener = listener }

    fun loadSlot(slotId: String) = bind(slotId, listOf(this), null)

    /** Request 1 to 50 games per API page. The view still displays at most nine. */
    fun loadSlot(slotId: String, pageSize: Int) = bind(slotId, listOf(this), pageSize)

    /** Use the same response ordering and attribution for two independently positioned grids. */
    fun loadSlot(slotId: String, continuationView: GameFlowView) {
        bindPair(slotId, continuationView, null)
    }

    /** Start a new paired session with an explicit API page size. */
    fun loadSlot(slotId: String, continuationView: GameFlowView, pageSize: Int) {
        bindPair(slotId, continuationView, pageSize)
    }

    private fun bindPair(slotId: String, continuationView: GameFlowView, pageSize: Int?) {
        require(continuationView !== this) { "The second grid must be a different view" }
        bind(slotId, listOf(this, continuationView), pageSize)
    }

    private fun bind(slotId: String, views: List<GameFlowView>, pageSize: Int?) {
        require(pageSize == null || pageSize in 1..50) { "pageSize must be between 1 and 50" }
        val next = slotId.trim()
        val group = Placement(next, views, pageSize)
        for (view in views) {
            view.placement?.cancel()
            if (view.slot != next || view.identity != ComponentApi.identity()) view.clearTiles()
            view.slot = next
            view.placement = group
        }
        if (next.isEmpty()) views.forEach { it.finish(ComponentContentState.EMPTY) }
        else group.startWhenAttached()
    }

    /** In paired mode refreshing either grid refreshes the sequence for both. */
    fun refresh() { placement?.refresh() }

    private fun clearTiles() {
        tracker.reset()
        removeAllViews()
        displayed = emptyMap()
        identity = null
    }

    /** Only an explicit load owns both views. An unattached peer never starts its own page 1. */
    private class Placement(val slot: String, views: List<GameFlowView>, val pageSize: Int?) {
        private val members = views.map { WeakReference(it) }
        private var pending = true
        private var loading = false
        var generation = 0L
            private set

        fun cancel() {
            generation++
            loading = false
            pending = false
        }

        fun detached() {
            if (loading) {
                cancel()
                pending = true
            }
        }

        fun refresh() {
            cancel()
            pending = true
            startWhenAttached()
        }

        fun startWhenAttached() {
            if (!pending || slot.isEmpty()) return
            val views = members.map { it.get() ?: return }
            if (!views.all { it.isAttachedToWindow && it.placement === this }) return
            pending = false
            loading = true
            val scope = ComponentApi.identity()
            for (view in views) if (view.identity != scope) view.clearTiles()
            val url = Api.slotListUrl(GameSlotSdk.baseUrl)
            if (!GameSlotSdk.isInitialized() || url == null) {
                settled()
                views.forEach { it.finish(ComponentContentState.FAILED) }
                return
            }
            Request(this, ++generation, views, scope, url, Device.buildSlotParams(slot)).nextPage()
        }

        fun settled() { loading = false }
    }

    /** Stage a complete sequence, then install all tiles before delivering any host callbacks. */
    private class Request(val placement: Placement, val token: Long, val views: List<GameFlowView>,
                          val scope: List<String>, val url: String, val params: Map<String, String>) {
        val sequence = GameFlowSequence(placement.pageSize)
        val ready = mutableListOf<Tile>()
        private val limit = 9 * views.size
        val headers = PublicIp.current().takeIf { it.isNotEmpty() }?.let { mapOf("x-user-ip" to it) }
        private fun current() = token == placement.generation && scope == ComponentApi.identity() &&
            views.all { it.isAttachedToWindow && it.placement === placement }

        fun nextPage() {
            val args = params + sequence.signedPageParams()
            HttpUtil.getComponent(url, args, headers, sequence.requestId.ifEmpty { null }) { result ->
                if (!current()) return@getComponent
                result.mapCatching(sequence::accept).onSuccess { page ->
                    if (page.isEmpty() && sequence.hasMore) nextPage() else loadBatch(page)
                }.onFailure { error ->
                    val body = result.getOrNull() ?: (error as? HttpUtil.HttpException)?.responseBody
                    if (body != null && sequence.restartAfterRejection(body)) {
                        ready.clear()
                        nextPage()
                    } else failed()
                }
            }
        }

        private fun loadBatch(entries: List<GameFlowSequence.Entry>) {
            if (!current()) return
            if (entries.isEmpty()) {
                if (sequence.hasMore) nextPage() else publish()
                return
            }
            val batch = entries.take(limit - ready.size)
            val tiles = arrayOfNulls<Tile>(batch.size)
            var remaining = batch.size
            fun complete() {
                if (!current() || --remaining != 0) return
                ready.addAll(tiles.filterNotNull())
                when {
                    ready.size == limit -> publish()
                    entries.size > batch.size -> loadBatch(entries.drop(batch.size))
                    sequence.hasMore -> nextPage()
                    else -> publish()
                }
            }
            batch.forEachIndexed { index, e ->
                ImageLoader.loadOriginal(views.first().context, e.game.icon, onSuccess = { image ->
                    tiles[index] = Tile(e, image)
                    complete()
                }, onError = { complete() })
            }
        }

        private fun failed() {
            // A failed continuation is not evidence of empty stock. Keep both previous grids.
            if (views.size == 1 && views.first().displayed.isEmpty() && ready.isNotEmpty()) publish()
            else {
                placement.settled()
                for (view in views) {
                    if (view.placement === placement && token == placement.generation)
                        view.finish(ComponentContentState.FAILED)
                }
            }
        }

        private fun publish() {
            if (ready.isEmpty() && sequence.hadInventory) {
                failed()
                return
            }
            placement.settled()
            views.forEachIndexed { index, view ->
                view.clearTiles()
                view.identity = scope
                val tiles = ready.drop(index * 9).take(9)
                view.displayed = tiles.associateBy { it.entry.game.id }
                tiles.forEach { view.addTile(it) }
                view.tracker.schedule()
            }
            for (view in views) {
                if (view.placement !== placement || token != placement.generation) continue
                val first = view.displayed.values.firstOrNull()
                view.finish(if (first == null) ComponentContentState.EMPTY else ComponentContentState.READY)
                if (first != null && view.placement === placement && token == placement.generation) {
                    runCatching { view.listener?.onSlotLoaded(first.entry.game, view.slot) }
                }
            }
        }
    }

    private fun finish(state: ComponentContentState) {
        if (state == ComponentContentState.FAILED) runCatching { listener?.onSlotFailed("GameFlow load failed", slot) }
        stateListener?.invoke(state)
    }

    private fun visibleToUser(): Boolean {
        var v: View? = this
        while (v != null) {
            if (v.alpha <= 0f || v.visibility != VISIBLE) return false
            v = v.parent as? View
        }
        return isAttachedToWindow && windowVisibility == VISIBLE
    }

    private fun addTile(tile: Tile) {
        val entry = tile.entry
        val game = entry.game
        val art = FrameLayout(context).apply {
            background = GradientDrawable().apply { setColor(android.graphics.Color.WHITE); cornerRadius = dp(16).toFloat() }
            clipToOutline = true
            addView(ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageDrawable(tile.image)
            }, FrameLayout.LayoutParams(-1, -1))
            if (game.overlayBadgeOn(game.icon)) {
                val badge = ImageView(context)
                addView(badge, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.BOTTOM or Gravity.END))
                ImageLoader.loadBadge(game.mIcon, badge, R.drawable.ic_badge_m)
            }
        }
        val cell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            contentDescription = game.title
            isFocusable = true
            addView(art, LinearLayout.LayoutParams(-1, 0, 1f))
            updateCaption(this)
            setOnClickListener {
                if (!visibleToUser() || identity != ComponentApi.identity() || displayed[game.id] !== tile ||
                    !ClickGuard.canClick("gameFlow:$slot:${game.id}")) return@setOnClickListener
                val scope = GameLauncher.historyScope(context, game.clickUrl)
                TrackingReporter.reportGameFlowEvent("click", game, slot, entry.position)
                runCatching { listener?.onSlotClick(game, slot) }
                if (visibleToUser() && identity == ComponentApi.identity() && displayed[game.id] === tile &&
                    scope == GameLauncher.historyScope(context, game.clickUrl)) GameLauncher.openGame(context, game, listener)
            }
        }
        addView(cell)
        tracker.track(game.id, art, slot)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val contentWidth = width - paddingLeft - paddingRight
        val cellWidth = MeasureSpec.makeMeasureSpec(metrics.iconSize(contentWidth), MeasureSpec.EXACTLY)
        val cellHeight = MeasureSpec.makeMeasureSpec(metrics.tileHeight(contentWidth), MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(cellWidth, cellHeight)
        val height = paddingTop + paddingBottom + metrics.height(contentWidth, childCount)
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val side = child.measuredWidth
            val x = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - paddingRight - side - (i % 3) * (side + metrics.columnGap)
                else paddingLeft + (i % 3) * (side + metrics.columnGap)
            val y = paddingTop + (i / 3) * metrics.rowStride(width - paddingLeft - paddingRight)
            child.layout(x, y, x + side, y + child.measuredHeight)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        tracker.start()
        val group = placement ?: return
        if (identity != null && identity != ComponentApi.identity()) group.refresh() else group.startWhenAttached()
    }

    override fun onDetachedFromWindow() {
        placement?.detached()
        tracker.stop()
        super.onDetachedFromWindow()
    }
}
