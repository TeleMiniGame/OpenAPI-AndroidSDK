package com.unite.sdk.view.components

import com.unite.sdk.view.HomeContentSource
import com.unite.sdk.view.ComponentContentState
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import com.unite.sdk.R
import com.unite.sdk.game.GameLauncher
import com.unite.sdk.network.ComponentApi
import com.unite.sdk.slot.ComponentPage
import com.unite.sdk.slot.ComponentType
import com.unite.sdk.slot.GameSlot
import com.unite.sdk.slot.SlotListener
import com.unite.sdk.tracking.TrackingReporter
import com.unite.sdk.utils.ImageLoader
import com.unite.sdk.utils.ClickGuard
import com.unite.sdk.utils.ImpressionTracker
import com.unite.sdk.utils.designPx

/** Shared lifecycle for the explicit-request components. Call view methods on the main thread. */
abstract class BaseComponentView protected constructor(
    context: Context, attrs: AttributeSet?, defStyleAttr: Int,
    private val type: ComponentType
) : FrameLayout(context, attrs, defStyleAttr), HomeContentSource {
    private var contentListener: ((ComponentContentState) -> Unit)? = null

    override fun setContentStateListener(listener: ((ComponentContentState) -> Unit)?) {
        contentListener = listener
    }

    private var requestedSlot = ""
    private var displayedSlot = ""
    private var requestVersion = 0L
    private var renderVersion = 0L
    private var page: ComponentPage? = null
    private var displayedIdentity: List<String>? = null
    private var pendingLoad = false
    private var listener: SlotListener? = null
    private var imageProvider: (GameSlot) -> String = { game ->
        when (type) {
            ComponentType.NEW_GAMES -> game.banner
            ComponentType.RANDOM_GAMES, ComponentType.HISTORY_GAMES -> game.icon
        }
    }
    private val games = linkedMapOf<String, GameSlot>()
    private val positions = linkedMapOf<String, Int>()
    private val tracker = ImpressionTracker(this) { ids ->
        if (displayedIdentity != ComponentApi.identity()) return@ImpressionTracker
        TrackingReporter.reportImpression(ids, positions = positions, slotIds = ids.associateWith { displayedSlot })
        ids.forEach { id -> games[id]?.let { game -> runCatching { listener?.onSlotShow(game, displayedSlot) } } }
    }

    init {
        val values = context.obtainStyledAttributes(attrs, intArrayOf(R.attr.slotId), defStyleAttr, 0)
        requestedSlot = values.getString(0).orEmpty().trim()
        values.recycle()
        pendingLoad = requestedSlot.isNotEmpty()
    }

    fun setSlotListener(value: SlotListener?) { listener = value }

    /** Optional asset override. Defaults are detail.banner for new games and detail.icon for icons. */
    fun setImageUrlProvider(provider: (GameSlot) -> String) {
        imageProvider = provider
        if (isAttachedToWindow) redraw()
    }

    fun loadSlot(slotId: String) {
        val nextSlot = slotId.trim()
        if (nextSlot != requestedSlot) {
            page = null
            displayedSlot = ""
            redraw()
        }
        requestedSlot = nextSlot
        requestVersion++
        pendingLoad = requestedSlot.isNotEmpty()
        if (isAttachedToWindow && pendingLoad) request()
    }

    /** Each explicit refresh makes a fresh request when attached. */
    fun refresh() { loadSlot(requestedSlot) }

    private fun request() {
        pendingLoad = false
        val token = ++requestVersion
        val slot = requestedSlot
        ComponentApi.load(slot, type) { result ->
            if (token != requestVersion || !isAttachedToWindow) return@load
            result.onSuccess { received ->
                page = received
                displayedIdentity = ComponentApi.identity()
                displayedSlot = slot
                redraw()
                if (received.items.isEmpty()) contentListener?.invoke(ComponentContentState.EMPTY)
                received.items.firstOrNull()?.let { runCatching { listener?.onSlotLoaded(it.game, slot) } }
            }.onFailure { error ->
                contentListener?.invoke(ComponentContentState.FAILED)
                runCatching { listener?.onSlotFailed(error.message ?: "Load failed", slot) }
            }
        }
    }

    private fun redraw() {
        renderVersion++
        tracker.reset()
        games.clear()
        positions.clear()
        removeAllViews()
        page?.let { render(it) }
    }

    protected abstract fun render(page: ComponentPage)
    protected fun reportImagesReady() { contentListener?.invoke(ComponentContentState.READY) }

    protected fun reportImagesUnavailable() {
        contentListener?.invoke(ComponentContentState.FAILED)
        runCatching { listener?.onSlotFailed("No component image could be loaded", displayedSlot) }
    }
    protected fun px(value: Int): Int = resources.designPx(value)
    protected fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = px(radius).toFloat()
    }

    /** The target is kept invisible until its real asset has loaded. */
    protected fun loadImage(game: GameSlot, surface: FrameLayout, position: Int, onReady: () -> Unit = {}, onFailed: () -> Unit = {}) {
        val token = renderVersion
        val url = runCatching { imageProvider(game) }.getOrDefault("").trim()
        surface.visibility = View.INVISIBLE
        surface.isClickable = false
        surface.contentDescription = game.title
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        surface.addView(image, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        ImageLoader.loadWithFallback(listOf(url), image, onSuccess = {
            if (token == renderVersion && isAttachedToWindow && displayedIdentity == ComponentApi.identity()) {
                surface.visibility = View.VISIBLE
                if (game.overlayBadgeOn(url)) {
                    val badge = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                    surface.addView(badge, LayoutParams(px(22), px(22), Gravity.BOTTOM or Gravity.END))
                    ImageLoader.loadBadge(game.mIcon, badge, R.drawable.ic_badge_m)
                }
                games[game.id] = game
                positions[game.id] = position
                tracker.track(game.id, surface, displayedSlot)
                tracker.schedule()
                surface.setOnClickListener {
                    if (token != renderVersion || displayedIdentity != ComponentApi.identity()) return@setOnClickListener
                    val openingScope = GameLauncher.historyScope(context, game.clickUrl)
                    if (!ClickGuard.canClick("component:$displayedSlot:${game.id}")) return@setOnClickListener
                    runCatching { TrackingReporter.reportClick(game, position, displayedSlot) }
                    runCatching { listener?.onSlotClick(game, displayedSlot) }
                    if (token != renderVersion || !isAttachedToWindow || displayedIdentity != ComponentApi.identity() ||
                        openingScope != GameLauncher.historyScope(context, game.clickUrl)) return@setOnClickListener
                    GameLauncher.openGame(context, game, listener)
                }
                onReady()
            }
        }, onAllFailed = {
            if (token == renderVersion && isAttachedToWindow && displayedIdentity == ComponentApi.identity()) onFailed()
        })
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        tracker.stop()
        tracker.start()
        redraw()
        if (pendingLoad) request()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        tracker.stop()
        if (visibility == View.VISIBLE && isAttachedToWindow) tracker.start()
    }

    override fun onDetachedFromWindow() {
        requestVersion++
        renderVersion++
        pendingLoad = requestedSlot.isNotEmpty()
        tracker.stop()
        tracker.reset()
        super.onDetachedFromWindow()
    }
}
