package com.unite.sdk.view

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.*
import com.unite.sdk.R
import com.unite.sdk.game.GameLauncher
import com.unite.sdk.history.*
import com.unite.sdk.network.ComponentApi
import com.unite.sdk.slot.*
import com.unite.sdk.tracking.TrackingReporter
import com.unite.sdk.utils.ClickGuard
import com.unite.sdk.utils.ImageLoader
import com.unite.sdk.utils.ImpressionTracker
import com.unite.sdk.view.components.ComponentStrings

/** Recent games from the configured history provider (verified WebView storage by default). */
class HistoryGamesView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0) :
    LinearLayout(context, attrs, defStyleAttr) {
    enum class HistoryState { LOADING, CONTENT, EMPTY, FAILED }

    private var stateListener: ((HistoryState) -> Unit)? = null
    private var historyUrl: String? = null
    private val scroll = HorizontalScrollView(context)
    private val entry = FrameLayout(context)
    private val stripLayers = FrameLayout(context)
    private var strip = LinearLayout(context)
    private var pendingStrip: LinearLayout? = null
    private var presentedGeneration = 0
    private var slotId: String? = null
    private var listener: SlotListener? = null
    private var generation = 0
    private var renderGeneration = 0
    private var inFlight = false
    private var reloadOnAttach = false
    // Only a confirmed empty snapshot selects the hall for the built-in entry.
    private var hallEntryUrl: String? = null
    private var boundScope: GameHistoryScope? = null
    private var scopeUrl: String? = null
    private var displayedGames: Map<String, GameSlot> = emptyMap()
    private var imageProvider: (GameSlot) -> String = { it.icon }
    private val tracker = ImpressionTracker(this) { ids ->
        val slot = slotId ?: return@ImpressionTracker
        if (!scopeIsCurrent()) return@ImpressionTracker
        TrackingReporter.reportImpression(ids, slotIds = ids.associateWith { slot })
        val shown = ids.mapNotNull { displayedGames[it] }
        shown.forEach { game -> runCatching { listener?.onSlotShow(game,slot) } }
    }

    init {
        orientation = HORIZONTAL
        setPadding(dp(8),dp(8),dp(8),dp(8))
        background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius=dp(16).toFloat() }
        // Mobile proportions from minigame.com: 5.39rem x 3.56rem, mascot at top right.
        entry.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xffffb382.toInt(),0xffff6400.toInt())).apply { cornerRadius=dp(12).toFloat() }
        entry.contentDescription=ComponentStrings.text(context,R.string.unite_my_games)
        entry.isFocusable=true
        entry.addView(ImageView(context).apply {
            setImageResource(R.drawable.unite_my_games_mascot)
            scaleType=ImageView.ScaleType.FIT_CENTER
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },FrameLayout.LayoutParams(dp(30),dp(30),android.view.Gravity.TOP or android.view.Gravity.RIGHT).apply {
            topMargin=dp(10); rightMargin=dp(10)
        })
        val caption=LinearLayout(context).apply {
            orientation=HORIZONTAL; gravity=android.view.Gravity.CENTER_VERTICAL
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        caption.addView(TextView(context).apply {
            text=ComponentStrings.text(context,R.string.unite_my_games)
            setTextColor(Color.WHITE); textSize=15f
            typeface=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL)
            includeFontPadding=false; maxLines=1; ellipsize=android.text.TextUtils.TruncateAt.END
        },LayoutParams(0,LayoutParams.WRAP_CONTENT,1f))
        caption.addView(ImageView(context).apply { setImageResource(R.drawable.unite_my_games_chevron) },
            LayoutParams(dp(12),dp(12)).apply { marginStart=dp(5) })
        entry.addView(caption,FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.WRAP_CONTENT,android.view.Gravity.BOTTOM).apply {
            leftMargin=dp(10); rightMargin=dp(10); bottomMargin=dp(13)
        })
        addView(entry, LayoutParams(dp(121),dp(80)))
        scroll.apply { isHorizontalScrollBarEnabled=false; stripLayers.addView(strip); addView(stripLayers) }
        addView(scroll,LayoutParams(0,dp(80),1f).apply { marginStart=dp(8) })
        entry.setOnClickListener {
            val url = hallEntryUrl ?: currentHistoryTarget()
            if (url != null && boundScope == GameLauncher.historyDataScope(context,url)) {
                if (ClickGuard.canClick("history-entry:${slotId.orEmpty()}")) GameLauncher.openUrl(context,url)
            } else Toast.makeText(context,ComponentStrings.text(context,R.string.unite_history_unavailable),Toast.LENGTH_SHORT).show()
        }
        context.obtainStyledAttributes(attrs,intArrayOf(R.attr.slotId)).let { typed ->
            slotId=typed.getString(0); typed.recycle()
        }
    }

    /** Hide only the built-in entry; other hosts keep the original My Games presentation. */
    fun setMyGamesEntryVisible(visible: Boolean) {
        entry.visibility = if (visible) View.VISIBLE else View.GONE
        val params = scroll.layoutParams as LayoutParams
        params.marginStart = if (visible) dp(8) else 0
        scroll.layoutParams = params
    }

    fun setHistoryStateListener(listener: ((HistoryState) -> Unit)?) { stateListener = listener }

    private fun currentHistoryTarget(): String? = historyUrl?.let(::historyPageTarget)

    /** Open the current merchant's history page, after verifying its scope again. */
    fun openHistoryPage(): Boolean {
        val url = currentHistoryTarget() ?: return false
        if (!scopeIsCurrent() || boundScope != GameLauncher.historyDataScope(context, url)) return false
        if (!ClickGuard.canClick("history-entry:${slotId.orEmpty()}")) return false
        GameLauncher.openUrl(context, url)
        return true
    }

    fun setSlotListener(value: SlotListener?) { listener=value }
    /** Configure only the field agreed with the published API; no orientation-based field guessing. */
    fun setImageUrlProvider(value: (GameSlot)->String) { imageProvider=value }
    fun loadSlot(value: String) {
        if (value != slotId) { renderGeneration++; strip.removeAllViews(); tracker.reset(); historyUrl=null; hallEntryUrl=null; boundScope=null }
        slotId=value
        load(false)
    }
    /** Explicit user/host refresh; only this path is allowed to remove unavailable records. */
    fun refresh() { load(true) }

    private fun load(prune: Boolean) {
        val slot=slotId ?: return
        if (!isAttachedToWindow) { reloadOnAttach=true; return }
        val token=++generation
        inFlight=true
        stateListener?.invoke(HistoryState.LOADING)
        ComponentApi.load(slot,ComponentType.HISTORY_GAMES) { result ->
            if (token != generation) return@load
            result.onFailure { fail(token,it.message.orEmpty()) }.onSuccess { initial ->
                val scope=GameLauncher.historyDataScope(context,initial.hallUrl)
                if (scope == null) { fail(token,"History container unavailable"); return@onSuccess }
                if (boundScope != null && boundScope != scope) { renderGeneration++; strip.removeAllViews(); tracker.reset() }
                boundScope=scope
                scopeUrl=initial.hallUrl
                historyUrl=initial.historyUrl
                hallEntryUrl=null
                GameHistory.read(scope) { history ->
                    if (token != generation || scope != GameLauncher.historyDataScope(context,initial.hallUrl)) return@read
                    when(history) {
                        is GameHistoryResult.Data -> {
                            hallEntryUrl=initial.hallUrl.takeIf { history.gameIds.isEmpty() && !history.fromCache }
                            val planned=runCatching { HistoryRefreshPlan.batches(history.gameIds.take(20)) }
                            planned.onFailure { fail(token,it.message.orEmpty()) }.onSuccess { batches ->
                                if (batches.isEmpty()) {
                                    // A cached empty snapshot cannot invalidate a previously ready strip.
                                    if (!history.fromCache || stateListener == null) render(emptyList(),token)
                                    if (token==generation) {
                                        inFlight=false
                                        stateListener?.invoke(if (history.fromCache) HistoryState.FAILED else HistoryState.EMPTY)
                                    }
                                }
                                else queryBatches(slot,scope,initial,batches,0,mutableListOf(),token,prune,history.snapshotToken)
                            }
                        }
                        is GameHistoryResult.Unavailable -> fail(token,history.reason)
                        is GameHistoryResult.Failure -> fail(token,history.reason)
                    }
                }
            }
        }
    }

    private fun queryBatches(slot: String, scope: GameHistoryScope, initial: ComponentPage, batches: List<List<String>>,
                             index: Int, found: MutableList<ComponentGame>, token: Int, prune: Boolean, snapshotToken: String?) {
        ComponentApi.load(slot,ComponentType.HISTORY_GAMES,batches[index].joinToString(",")) { result ->
            if (token != generation || scope != GameLauncher.historyDataScope(context,initial.hallUrl)) return@load
            result.onFailure { fail(token,it.message.orEmpty()) }.onSuccess { page ->
                val checked=runCatching {
                    require(GameLauncher.historyDataScope(context,page.hallUrl)==scope) { "History origin changed" }
                    HistoryRefreshPlan.missing(batches[index],page.items.map { it.game.id },true)
                }
                if (checked.isFailure) { fail(token,checked.exceptionOrNull()?.message.orEmpty()); return@onSuccess }
                found += page.items
                if (index+1 < batches.size) queryBatches(slot,scope,initial,batches,index+1,found,token,prune,snapshotToken)
                else {
                    // Keep local history's order even when its contents span multiple API batches.
                    val byId=found.associateBy { it.game.id }
                    val ordered=batches.flatten().mapNotNull { byId[it] }
                    historyUrl=page.historyUrl
                    hallEntryUrl=null // records exist even when some details are unavailable
                    if (ordered.isEmpty() && stateListener != null) {
                        // Records exist, but none of their current details could be displayed.
                        stateListener?.invoke(HistoryState.FAILED)
                    } else render(ordered.take(20),token)
                    if(token != generation || !scopeIsCurrent()) return@onSuccess
                    inFlight=false
                    if (prune && GameHistory.provider is LocalGameHistoryProvider) GameHistory.removeUnavailable(scope,batches.flatten(),ordered.map { it.game.id },snapshotToken=snapshotToken) { written ->
                        if (token != generation || !scopeIsCurrent()) return@removeUnavailable
                        when(written) {
                            GameHistoryWriteResult.Success -> {
                                // Re-read to respect concurrently added records instead of assuming an empty store.
                                GameHistory.read(scope) { now ->
                                    if(token==generation && scopeIsCurrent() && now is GameHistoryResult.Data)
                                        hallEntryUrl=page.hallUrl.takeIf { now.gameIds.isEmpty() }
                                }
                            }
                            is GameHistoryWriteResult.Failure -> listener?.onSlotFailed(written.reason,slot)
                            is GameHistoryWriteResult.Unavailable -> listener?.onSlotFailed(written.reason,slot)
                        }
                    }
                }
            }
        }
    }

    private fun render(items: List<ComponentGame>,token: Int) {
        if (token != generation) return
        val renderToken = ++renderGeneration
        pendingStrip?.let { stripLayers.removeView(it) }
        pendingStrip = null
        val buffered = stateListener != null && items.isNotEmpty()
        val target = if (buffered) LinearLayout(context).also {
            it.visibility = View.INVISIBLE
            stripLayers.addView(it)
            pendingStrip = it
        } else strip
        fun present() {
            if (presentedGeneration == renderToken) return
            if (buffered) {
                stripLayers.removeView(strip)
                strip = target
                strip.visibility = View.VISIBLE
                pendingStrip = null
            } else strip.removeAllViews()
            presentedGeneration = renderToken
            tracker.reset()
            displayedGames = items.associate { it.game.id to it.game }
        }
        if (!buffered) present()
        val slot=slotId ?: return
        var imageFailures = 0
        var contentReported = false
        fun imageFailed() {
            if (renderToken != renderGeneration || token != generation) return
            if (++imageFailures == items.size) {
                if (pendingStrip === target) { stripLayers.removeView(target); pendingStrip = null }
                stateListener?.invoke(HistoryState.FAILED)
            }
            runCatching { listener?.onSlotFailed("History image unavailable",slot) }
        }
        for (item in items) {
            val gs=item.game
            val frame=FrameLayout(context)
            val image=ImageView(context).apply {
                scaleType=ImageView.ScaleType.CENTER_CROP; contentDescription=gs.title.ifBlank { gs.id }
                background=GradientDrawable().apply { setColor(0xffeeeeee.toInt()); cornerRadius=dp(12).toFloat() }
                clipToOutline=true
                outlineProvider=object: ViewOutlineProvider() { override fun getOutline(v: View,o: Outline) { o.setRoundRect(0,0,v.width,v.height,dp(12).toFloat()) } }
            }
            frame.addView(image,FrameLayout.LayoutParams(-1,-1))
            target.addView(frame,LayoutParams(dp(80),dp(80)).apply { marginEnd=dp(8) })
            var imageReady=false
            val asset=runCatching { imageProvider(gs) }.getOrDefault("")
            if(asset.isNotBlank()) ImageLoader.loadWithFallback(listOf(asset),image,{
                if(renderToken==renderGeneration && token == generation && scopeIsCurrent()) {
                    present()
                    imageReady=true; frame.isClickable=true; tracker.track(gs.id,frame); tracker.schedule()
                    if (!contentReported && token == generation) {
                        contentReported = true
                        stateListener?.invoke(HistoryState.CONTENT)
                    }
                }
            }, ::imageFailed) else imageFailed()
            if(gs.overlayBadgeOn(asset)) {
                val badge=ImageView(context)
                frame.addView(badge,FrameLayout.LayoutParams(dp(16),dp(16),android.view.Gravity.BOTTOM or android.view.Gravity.END))
                ImageLoader.loadBadge(gs.mIcon,badge,R.drawable.ic_badge_m)
            }
            frame.setOnClickListener {
                if (!imageReady || !isAttachedToWindow || renderToken != presentedGeneration || boundScope != GameLauncher.historyDataScope(context,gs.clickUrl)) return@setOnClickListener
                if(ClickGuard.canClick(gs.id)) {
                    runCatching { TrackingReporter.reportClick(gs,slotId=slot) }
                    runCatching { listener?.onSlotClick(gs,slot) }
                    if (renderToken != presentedGeneration || !isAttachedToWindow || !scopeIsCurrent()) return@setOnClickListener
                    GameLauncher.openGame(context,gs,listener)
                }
            }
            frame.isClickable=imageReady
        }
        items.firstOrNull()?.let { runCatching { listener?.onSlotLoaded(it.game,slot) } }
        tracker.schedule()
    }

    private fun fail(token: Int,message: String) { if(token==generation) { inFlight=false; stateListener?.invoke(HistoryState.FAILED); runCatching { listener?.onSlotFailed(message,slotId.orEmpty()) } } }
    private fun scopeIsCurrent(): Boolean = scopeUrl?.let { boundScope != null && boundScope == GameLauncher.historyDataScope(context,it) } == true
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        tracker.stop()
        if (visibility != View.VISIBLE) {
            // A response captured before visiting the hall must not win the return-to-app refresh.
            generation++
            inFlight=false
        }
        if (visibility == View.VISIBLE && isAttachedToWindow) {
            tracker.start()
            if (slotId != null && generation > 0 && !inFlight) load(false)
        }
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); tracker.stop(); tracker.start(); if(slotId!=null && (generation==0 || reloadOnAttach)) { reloadOnAttach=false; load(false) } }
    override fun onDetachedFromWindow() { reloadOnAttach=slotId!=null; generation++; inFlight=false; tracker.stop(); super.onDetachedFromWindow() }
    private fun dp(value: Int)=(value*resources.displayMetrics.density).toInt()
}
