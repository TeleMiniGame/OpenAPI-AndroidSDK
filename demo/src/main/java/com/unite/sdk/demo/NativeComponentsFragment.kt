package com.unite.sdk.demo

import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.core.view.ViewCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.unite.sdk.slot.LongBannerSize
import com.unite.sdk.view.GameFlowView
import com.unite.sdk.view.BigCardView
import com.unite.sdk.view.BigVideoView
import com.unite.sdk.view.HistoryGamesView
import com.unite.sdk.view.LongBannerView
import com.unite.sdk.view.NewGamesView
import com.unite.sdk.view.RandomGamesView
import com.unite.sdk.view.ThreeCardsView

class NativeComponentsFragment : Fragment() {
    private lateinit var feed: LinearLayout
    private lateinit var swipe: SwipeRefreshLayout
    private val sections = mutableListOf<HomeSection>()
    private var history: HistoryGamesView? = null
    private var historyDone: (() -> Unit)? = null
    private var refreshGeneration = 0

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val scroll = ScrollView(requireContext()).apply {
            id = R.id.home_scroll
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(requireContext().getColor(R.color.home_background))
        }
        swipe = object : SwipeRefreshLayout(requireContext()) {
            private var downX = 0f
            private var downY = 0f
            private var horizontal = false
            private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
            override fun onInterceptTouchEvent(event: android.view.MotionEvent): Boolean {
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        downX = event.x; downY = event.y; horizontal = false
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        val dx = kotlin.math.abs(event.x - downX)
                        if (dx > slop && dx > kotlin.math.abs(event.y - downY)) horizontal = true
                    }
                }
                return !horizontal && super.onInterceptTouchEvent(event)
            }
        }
        com.unite.sdk.tracking.ImpressionPage.forOwner(this).bindTo(swipe)
        swipe.setColorSchemeColors(requireContext().getColor(R.color.home_text))
        swipe.setOnChildScrollUpCallback { _, _ -> scroll.canScrollVertically(-1) }
        swipe.addView(scroll)
        feed = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(28))
        }
        scroll.addView(feed)
        feed.addView(heading(R.string.games_title, 32))
        if (BuildConfig.UNITE_CLIENT_ID.isBlank() || BuildConfig.UNITE_SECRET_KEY.isBlank()) {
            swipe.isEnabled = false
            feed.addView(TextView(requireContext()).apply { setText(R.string.configuration_needed) })
            return swipe
        }
        addComponents()
        return swipe
    }

    private fun addComponents() {
        addHistory()
        section(R.string.game_spotlight, HomeSkeleton.Kind.VIDEO, BuildConfig.UNITE_BIG_VIDEO_SLOT_ID,
            { BigVideoView(requireContext()) }, BigVideoView::loadSlot)
        section(R.string.recommended, HomeSkeleton.Kind.THREE, BuildConfig.UNITE_THREE_CARDS_SLOT_ID,
            { ThreeCardsView(requireContext()).apply { setPlayButtonVisible(false) } }, ThreeCardsView::loadSlot)

        // HomeSection attaches each new candidate before invoking its loader. Start the one
        // paginated request when both grids are attached and have registered their listeners.
        var firstGrid: GameFlowView? = null
        val flowSlot = BuildConfig.UNITE_GAME_FLOW_SLOT_ID
        val createGrid = { GameFlowView(requireContext()).apply { setGameTitlesEnabled(true) } }
        section(R.string.explore, HomeSkeleton.Kind.FLOW, flowSlot, createGrid) { grid, _ ->
            firstGrid = grid
        }
        section(null, HomeSkeleton.Kind.BANNER, BuildConfig.UNITE_LONG_BANNER_SLOT_ID,
            { LongBannerView(requireContext()).apply { setBannerSize(LongBannerSize.BANNER_750_200) } }, LongBannerView::loadSlot)
        section(R.string.just_added, HomeSkeleton.Kind.NEW, BuildConfig.UNITE_NEW_GAMES_SLOT_ID,
            { NewGamesView(requireContext()) }, NewGamesView::loadSlot)
        section(R.string.games_to_try, HomeSkeleton.Kind.BIG, BuildConfig.UNITE_BIG_CARD_SLOT_ID,
            { BigCardView(requireContext()) }, BigCardView::loadSlot)
        section(null, HomeSkeleton.Kind.FLOW, flowSlot, createGrid) { continuation, slot ->
            checkNotNull(firstGrid).loadSlot(slot, continuation)
            firstGrid = null
        }
        section(R.string.for_you, HomeSkeleton.Kind.RANDOM, BuildConfig.UNITE_RANDOM_GAMES_SLOT_ID,
            { RandomGamesView(requireContext()).apply { setTitleVisible(false) } }, RandomGamesView::loadSlot)
        swipe.setOnRefreshListener { loadSections(true) }
        // Queue requests after the initial placeholder layout has attached and measured.
        feed.post { if (view != null) loadSections(false) }
    }

    private fun addHistory() {
        if (BuildConfig.UNITE_HISTORY_GAMES_SLOT_ID.isBlank()) return
        val games = HistoryGamesView(requireContext())
        history = games
        val block = object : LinearLayout(requireContext()) {
            var collapsed = true
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, if (collapsed) MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED) else heightMeasureSpec)
                if (collapsed) setMeasuredDimension(measuredWidth, 0)
            }
        }.apply { orientation = LinearLayout.VERTICAL; setPadding(0,dp(20),0,0); visibility = View.INVISIBLE }
        val title = FrameLayout(requireContext()).apply {
            contentDescription = getString(R.string.open_recent_games)
            setPadding(0,0,0,dp(10))
            addView(heading(R.string.recent_games,22).apply {
                compoundDrawablePadding = dp(6)
                setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.ic_open_center,0)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, FrameLayout.LayoutParams(-2,-2))
            ViewCompat.setAccessibilityHeading(this,true)
            isFocusable = true
            setOnClickListener { games.openHistoryPage() }
        }
        block.addView(title)
        games.setMyGamesEntryVisible(false)
        block.addView(games, LinearLayout.LayoutParams(-1,-2))
        feed.addView(block)
        games.setHistoryStateListener { state ->
            if (state != HistoryGamesView.HistoryState.LOADING && view != null) {
                if (state == HistoryGamesView.HistoryState.EMPTY || state == HistoryGamesView.HistoryState.CONTENT) {
                    block.collapsed = state == HistoryGamesView.HistoryState.EMPTY
                    block.visibility = if (block.collapsed) View.INVISIBLE else View.VISIBLE
                    block.requestLayout()
                }
                historyDone?.invoke()
                historyDone = null
            }
        }
    }

    private fun loadSections(refresh: Boolean) {
        val generation = ++refreshGeneration
        var pending = sections.size + if (history == null) 0 else 1
        fun settled() {
            if (generation == refreshGeneration && --pending <= 0) swipe.isRefreshing = false
        }
        history?.let {
            historyDone = ::settled
            if (refresh) it.refresh() else it.loadSlot(BuildConfig.UNITE_HISTORY_GAMES_SLOT_ID)
        }
        sections.forEach { it.start(::settled) }
        if (pending == 0) swipe.isRefreshing = false
        if (refresh) swipe.postDelayed({
            if (generation == refreshGeneration && view != null) swipe.isRefreshing = false
        }, 31000)
    }

    private fun <T : View> section(title: Int?, kind: HomeSkeleton.Kind, slot: String, create: () -> T, load: (T, String) -> Unit) {
        if (slot.isBlank()) return
        val label = title?.let { heading(it,22).apply { setPadding(0,0,0,dp(10)) } }
        val row = HomeSection(requireContext(),label,kind,create) { view ->
            @Suppress("UNCHECKED_CAST")
            load(view as T,slot)
        }
        sections += row
        feed.addView(row)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && view != null && BuildConfig.UNITE_HISTORY_GAMES_SLOT_ID.isNotBlank()) {
            history?.loadSlot(BuildConfig.UNITE_HISTORY_GAMES_SLOT_ID)
        }
    }

    override fun onDestroyView() {
        refreshGeneration++
        historyDone = null
        history?.setHistoryStateListener(null)
        sections.forEach { it.dispose() }
        sections.clear()
        history = null
        super.onDestroyView()
    }

    private fun heading(label: Int, size: Int) = TextView(requireContext()).apply {
        setText(label)
        setTextColor(requireContext().getColor(R.color.home_text))
        textSize = size.toFloat()
        typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
        includeFontPadding = false
        ViewCompat.setAccessibilityHeading(this, true)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}
