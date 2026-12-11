package com.unite.sdk.demo

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.*
import com.unite.sdk.GameSlotSdk
import com.unite.sdk.game.GameOpenMode
import com.unite.sdk.history.*
import com.unite.sdk.slot.GameSlot
import com.unite.sdk.slot.SlotListener
import com.unite.sdk.slot.LongBannerSize
import com.unite.sdk.view.LongBannerView
import com.unite.sdk.view.BigCardView
import com.unite.sdk.view.HistoryGamesView
import com.unite.sdk.view.GameFlowView
import com.unite.sdk.view.NewGamesView
import com.unite.sdk.view.RandomGamesView
import com.unite.sdk.view.components.BaseComponentView

/** Debug-only local fixture harness. It does not demonstrate or implement real H5 storage. */
class ComponentsDemoActivity : Activity() {
    private lateinit var holder: FrameLayout
    private lateinit var status: TextView
    private var current: View? = null
    private var selected = 0
    private var generation = 0
    private val labels = arrayOf("New", "Random", "History", "Old BigCard", "Long Banner", "Game Flow")
    private val sizes = arrayOf(LongBannerSize.BANNER_720_90, LongBannerSize.BANNER_746_90, LongBannerSize.BANNER_750_200)
    private var bannerSize = LongBannerSize.BANNER_746_90
    private val faults = arrayOf("none", "missing", "emptyURL", "primaryfail", "bothfail", "swap", "networkfail", "badgeMissing", "badgeFail", "unknownMode", "eventfail")
    private var bannerFault = "none"
    private val scenarioHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bannerSize = when (intent.extras?.get("size")?.toString()) {
            "720" -> sizes[0]
            "750" -> sizes[2]
            else -> sizes[1]
        }
        // Set both endpoints before init: even resumed event uploads use only the fixture server.
        GameSlotSdk.setServerBaseUrl(LOCAL)
        GameSlotSdk.setEventUrl(LOCAL)
        GameSlotSdk.setLanguage("en")
        GameSlotSdk.setCountry("US")
        // This legacy local fixture deliberately opts into APP-only history; production default reads WebView storage.
        GameSlotSdk.setGameHistoryProvider(com.unite.sdk.history.LocalGameHistoryProvider(this))
        val config = GameSlotSdk.GameSlotConfig(
            clientId = "local-fixture-client", secretKey = "local-fixture-secret", uid = "local-fixture-user",
            appId = "local-fixture-app", appVersion = "debug"
        )
        if (intent.getStringExtra("mode") == "cct") GameSlotSdk.initForNewIntegration(this, config)
        else {
            GameSlotSdk.setGameOpenMode(GameOpenMode.WEB_VIEW)
            GameSlotSdk.init(this, config)
        }
        val memoryHistory = intent.getBooleanExtra("historyfixture", false)
        if (memoryHistory) {
            GameSlotSdk.setGameHistoryProvider(FixtureHistoryProvider(intent.getBooleanExtra("historyempty", false)))
        }
        // Shorten batching only in this local fixture so assertions can observe local event traffic.
        GameSlotSdk.setImpressionTtlMillis(1000)
        if (intent.getBooleanExtra("dualFlow", false)) {
            showPairedFlowFixture()
            return
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(28), dp(12), dp(12))
            setBackgroundColor(Color.rgb(244, 246, 249))
        }
        root.addView(TextView(this).apply {
            text = "LOCAL MOCK API — no H5 history synchronization"
            textSize = 16f
            setTextColor(Color.rgb(145, 42, 20))
        })
        root.addView(TextView(this).apply {
            text = "Fixture: $LOCAL\n" + if (memoryHistory) {
                "History: MEMORY FIXTURE (test override; not persisted)."
            } else {
                "History: SDK persistent APP cache. Open a game to record it."
            }
            textSize = 12f
        })
        val selector = Spinner(this).apply {
            adapter = ArrayAdapter(this@ComponentsDemoActivity, android.R.layout.simple_spinner_dropdown_item, labels)
        }
        root.addView(selector)
        root.addView(TextView(this).apply { text = "Long Banner controls (size changes reuse the response)"; textSize = 12f })
        root.addView(Spinner(this).apply {
            adapter = ArrayAdapter(this@ComponentsDemoActivity, android.R.layout.simple_spinner_dropdown_item, arrayOf("720x90", "746x90", "750x200"))
            setSelection(sizes.indexOf(bannerSize))
            var initialSelection = true
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    bannerSize = sizes[position]
                    if (!initialSelection || !intent.getBooleanExtra("xml", false)) {
                        (current as? LongBannerView)?.setBannerSize(bannerSize)
                    }
                    initialSelection = false
                    step("size selector ${bannerSize.width}x${bannerSize.height}")
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        })
        bannerFault = intent.getStringExtra("fault")?.takeIf { it in faults }
            ?: if (intent.getStringExtra("scenario") == "swap") "swap" else "none"
        root.addView(Spinner(this).apply {
            adapter = ArrayAdapter(this@ComponentsDemoActivity, android.R.layout.simple_spinner_dropdown_item, faults)
            setSelection(faults.indexOf(bannerFault))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) { bannerFault = faults[position] }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        })
        val buttons = LinearLayout(this)
        buttons.addView(Button(this).apply { text = "Load"; setOnClickListener { loadCurrent(false) } }, LinearLayout.LayoutParams(0, -2, 1f))
        buttons.addView(Button(this).apply { text = "Refresh"; setOnClickListener { loadCurrent(true) } }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(buttons)
        status = TextView(this).apply { text = "Choose a component, then Load."; textSize = 12f }
        root.addView(status)
        holder = FrameLayout(this).apply { setPadding(0, dp(16), 0, dp(16)) }
        val scroll = ScrollView(this).apply { addView(holder) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        selector.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                selected = position
                createCurrent()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        val chosen = when (intent.getStringExtra("component")?.lowercase()) {
            "random" -> 1
            "history" -> 2
            "old" -> 3
            "long", "longbanner" -> 4
            "flow", "gameflow" -> 5
            else -> 0
        }
        selector.setSelection(chosen)
        step("local fixture initialized mode=${intent.getStringExtra("mode") ?: "webview"}")
        if (intent.getBooleanExtra("autoload", false)) scenarioHandler.postDelayed({
            if (!isDestroyed && !isFinishing) {
                step("autoload")
                if (selected == 4 && intent.getBooleanExtra("xml", false)) step("XML slotId owns automatic load")
                else loadCurrent(false)
                runScenario()
            }
        }, 500L)
    }

    /** Device regression harness for the two independently placed public SDK views. */
    private fun showPairedFlowFixture() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(18), 0, 0)
        }
        val first = GameFlowView(this)
        val second = GameFlowView(this)
        val buttons = LinearLayout(this)
        root.addView(buttons)
        buttons.addView(Button(this).apply { text = "Refresh"; setOnClickListener { first.refresh() } })
        buttons.addView(Button(this).apply {
            text = "Reattach"
            setOnClickListener {
                val index = root.indexOfChild(second)
                val params = second.layoutParams
                root.removeView(second)
                root.addView(second, index, params)
            }
        })
        for ((index, view) in listOf(first, second).withIndex()) {
            val label = TextView(this)
            root.addView(label)
            root.addView(view, LinearLayout.LayoutParams((resources.displayMetrics.widthPixels * .78f).toInt(), -2))
            view.setContentStateListener { state ->
                label.text = "Grid ${index + 1}: $state (${view.childCount})"
                step(label.text.toString())
            }
        }
        setContentView(ScrollView(this).apply { addView(root) })
        val case = intent.getStringExtra("flowCase") ?: "doublefull"
        first.loadSlot("local-flow-$case", second)
    }

    private fun createCurrent() {
        val token = ++generation
        holder.removeAllViews()
        val listener = object : SlotListener {
            private fun update(message: String) {
                step(message)
                if (!isDestroyed && !isFinishing && token == generation) status.text = message
            }
            override fun onSlotLoaded(gs: GameSlot, slotId: String) = update("loaded $slotId ${gs.id}")
            override fun onSlotFailed(message: String, slotId: String) = update("failed $slotId: $message")
            override fun onSlotShow(gs: GameSlot, slotId: String) = update("shown $slotId ${gs.id}")
            override fun onSlotClick(gs: GameSlot, slotId: String) = update("clicked $slotId ${gs.id}")
            override fun onGameStart(gs: GameSlot) = update("game start ${gs.id}")
            override fun onGameClose(gs: GameSlot) = update("game close ${gs.id}")
        }
        // Exercise the SDK defaults: new games use detail.banner; random/history use detail.icon.
        current = when (selected) {
            0 -> NewGamesView(this).apply { setSlotListener(listener) }
            1 -> RandomGamesView(this).apply { setSlotListener(listener) }
            2 -> HistoryGamesView(this).apply { setSlotListener(listener) }
            5 -> GameFlowView(this).apply {
                setSlotListener(listener)
                setContentStateListener { result -> step("flow state=$result count=$childCount") }
            }
            4 -> if (intent.getBooleanExtra("xml", false)) {
                val layoutName = if (intent.getBooleanExtra("xmlDefault", false)) "fixture_long_banner_default" else "fixture_long_banner"
                val layoutId = resources.getIdentifier(layoutName, "layout", packageName)
                require(layoutId != 0) { "Missing debug fixture layout $layoutName" }
                (layoutInflater.inflate(layoutId, holder, false) as LongBannerView).apply { setSlotListener(listener) }
            } else LongBannerView(this).apply { setSlotListener(listener); setBannerSize(bannerSize) }
            else -> BigCardView(this).apply { setSlotListener(listener) }
        }
        val narrow = selected == 4 && intent.getBooleanExtra("narrow", false)
        if (narrow) current?.setPadding(dp(12), dp(12), dp(12), dp(12))
        if (selected == 4) when (intent.getStringExtra("scenario")) {
            "alpha" -> { current?.alpha = 0f; step("alpha=0 before load") }
            "offscreen" -> { current?.translationY = 2000f; step("translationY=2000 before load") }
        }
        if (selected == 4 && intent.getBooleanExtra("xml", false) && !narrow) holder.addView(current)
        else holder.addView(current, FrameLayout.LayoutParams(if (narrow) dp(180) else -1, -2))
        status.text = "${labels[selected]} ready — local fixture only"
    }

    private fun loadCurrent(refresh: Boolean) {
        val slot = when (selected) {
            0 -> when {
                intent.getBooleanExtra("fail", false) -> "local-new-fail"
                intent.hasExtra("count") -> "local-new-${intent.getIntExtra("count", 4).coerceAtLeast(0)}"
                else -> "local-new"
            }
            5 -> "local-flow-" + (intent.getStringExtra("flowCase") ?: "full")
            1 -> "local-random"
            2 -> "local-history"
            4 -> if (bannerFault == "networkfail") "local-long-networkfail" else {
                val count = intent.getIntExtra("count", 2).coerceAtLeast(0)
                val badgeMode = if (intent.getStringExtra("badgeMode") == "composited") "composited" else "overlay"
                "local-long-slot-$count-$badgeMode-$bannerFault"
            }
            else -> "local-old"
        }
        status.text = "${if (refresh) "Refresh" else "Load"}: $slot" + if (selected == 4) " (empty result hides banner without game callback)" else ""
        step(status.text.toString())
        when (val view = current) {
            is GameFlowView -> if (refresh && view.tag == slot) view.refresh() else view.loadSlot(slot)
            is BaseComponentView -> if (refresh && view.tag == slot) view.refresh() else view.loadSlot(slot)
            is HistoryGamesView -> if (refresh && view.tag == slot) view.refresh() else view.loadSlot(slot)
            is LongBannerView -> if (refresh && view.tag == slot) view.refresh() else view.loadSlot(slot)
            is BigCardView -> view.loadSlot(slot)
        }
        current?.tag = slot
    }

    private fun runScenario() {
        val view = current as? LongBannerView ?: return
        val token = generation
        fun after(delay: Long, label: String, action: () -> Unit) {
            scenarioHandler.postDelayed({
                if (!isDestroyed && !isFinishing && token == generation && current === view) {
                    step(label)
                    action()
                }
            }, delay)
        }
        when (intent.getStringExtra("scenario")) {
            "resize" -> {
                after(2000, "resize 720") { view.setBannerSize(sizes[0]) }
                after(4000, "resize 750") { view.setBannerSize(sizes[2]) }
                after(6000, "resize 746") { view.setBannerSize(sizes[1]) }
            }
            "swap" -> {
                after(2000, "swap size 750") { view.setBannerSize(sizes[2]) }
                after(4000, "double click actual image") {
                    val image = (0 until view.childCount).map { view.getChildAt(it) }
                        .filterIsInstance<ImageView>().firstOrNull { it.isClickable }
                    step("image clickable=${image != null}")
                    image?.performClick()
                    image?.performClick()
                }
            }
            "alpha" -> after(3000, "alpha=1") { view.alpha = 1f }
            "offscreen" -> after(3000, "translationY=0") { view.translationY = 0f }
            "detach" -> {
                after(2000, "detach") { holder.removeView(view) }
                after(4000, "attach") { holder.addView(view) }
            }
            "refresh" -> after(3000, "refresh") { loadCurrent(true) }
        }
    }

    private fun step(message: String) { Log.i(TAG, "time=${System.currentTimeMillis()} $message") }

    override fun onDestroy() {
        generation++
        scenarioHandler.removeCallbacksAndMessages(null)
        if (::holder.isInitialized) holder.removeAllViews()
        current = null
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val TAG = "COMPONENT_DEMO"
        private const val LOCAL = "http://127.0.0.1:8766"
    }
}

/** NOT FOR PRODUCTION: transient test state for the SPI. Never reads or writes real localStorage. */
private class FixtureHistoryProvider(private val initiallyEmpty: Boolean) : GameHistoryProvider {
    private val main = Handler(Looper.getMainLooper())
    private val byScope = mutableMapOf<GameHistoryScope, MutableList<String>>()
    private fun records(scope: GameHistoryScope) = byScope.getOrPut(scope) {
        if (initiallyEmpty) mutableListOf() else mutableListOf("game-1", "game-2")
    }
    override fun read(scope: GameHistoryScope, callback: (GameHistoryResult) -> Unit) {
        main.post { callback(GameHistoryResult.Data(records(scope).toList())) }
    }
    override fun recordOpen(scope: GameHistoryScope, gameId: String, callback: (GameHistoryWriteResult) -> Unit) {
        main.post {
            val list = records(scope)
            list.removeAll { it == gameId }
            if (gameId.isNotBlank()) list.add(0, gameId)
            Log.i("COMPONENT_DEMO", "fixture recordOpen $gameId scope=${scope.container}")
            callback(GameHistoryWriteResult.Success)
        }
    }
    override fun removeUnavailable(scope: GameHistoryScope, queriedIds: List<String>, returnedIds: List<String>, callback: (GameHistoryWriteResult) -> Unit) {
        val missing = queriedIds.toSet() - returnedIds.toSet()
        main.post {
            records(scope).removeAll { it in missing }
            Log.i("COMPONENT_DEMO", "fixture prune $missing scope=${scope.container}")
            callback(GameHistoryWriteResult.Success)
        }
    }
}
