package com.unite.sdk.demo

import android.app.Dialog
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.unite.sdk.WebActivity
import com.unite.sdk.slot.GameSlot
import com.unite.sdk.slot.SlotListener
import com.unite.sdk.view.ThreeCardsView
import com.unite.sdk.view.LongBannerView

/** Standard SDK navigation and WebView storage, with the customer's native controls. */
class CustomerGameActivity : WebActivity() {
    private var exitDialog: Dialog? = null
    private lateinit var shortcuts: ShortcutFlow
    private lateinit var capsule: FloatingGameTools

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isFinishing) return
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { this@CustomerGameActivity.onBackPressed() }
        })
        findViewById<View>(com.unite.sdk.R.id.web_top_bar).visibility = View.GONE
        val page = webView.parent as FrameLayout
        capsule = FloatingGameTools(this).apply {
            gravity = Gravity.CENTER
            background = rounded(0xc9172f53.toInt(), 28, 0x30ffffff)
            elevation = dp(3).toFloat()
            setPadding(dp(3), 0, dp(3), 0)
        }
        // This SDK page already fits the system bars and display cutout. The controls overlay
        // only the page and intercept input within their capsule, leaving its full height usable.
        page.addView(capsule, FrameLayout.LayoutParams(-2, dp(48), Gravity.TOP or Gravity.RIGHT).apply {
            topMargin = dp(12)
            rightMargin = dp(36)
        })
        capsule.addView(tool("Share game", R.drawable.game_share) { game ->
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, game.title)
                .putExtra(Intent.EXTRA_TEXT, "${game.title}\n${game.publicUrl}")
            startActivity(Intent.createChooser(send, "Share game"))
        })
        capsule.addView(View(this).apply { setBackgroundColor(0x44ffffff) }, dp(1), dp(23))
        shortcuts = ShortcutFlow(this, ::game)
        shortcuts.prefetch(gameIcon)
        shortcuts.restore(savedInstanceState)
        capsule.addView(tool(getString(R.string.shortcut_add), R.drawable.game_pin, shortcuts::start))
    }

    private fun game() = PlayableGame.current(launchUrl, webView.url ?: launchUrl, gameId, gameTitle, gameIcon)

    private fun tool(label: String, icon: Int, action: (PlayableGame) -> Unit) = ImageButton(this).apply {
        contentDescription = label
        setImageResource(icon)
        background = rounded(Color.TRANSPARENT, 24)
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        setOnClickListener {
            val current = game()
            if (current == null) Toast.makeText(context, "Open a game first.", Toast.LENGTH_SHORT).show()
            else action(current)
        }
    }

    override fun onExitRequested() {
        val current = game()
        // Opening the hall or My Games alone is a browsing action, with no game to retain.
        if (current == null && gameId.isBlank()) { finish(); return }
        if (exitDialog?.isShowing == true || isFinishing) return
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val compactQuestion = landscape && resources.configuration.fontScale <= 1.15f &&
            resources.configuration.screenWidthDp >= 560
        val dialog = if (landscape) Dialog(this) else BottomSheetDialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(18))
            background = rounded(Color.WHITE, 22)
        }
        if (!landscape) panel.addView(View(this).apply { background = rounded(0xffdde1e4.toInt(), 3) },
            LinearLayout.LayoutParams(dp(32), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(14) })
        val question = label("Leave this game?", if (landscape) 14 else 19, true)
        if (!compactQuestion) panel.addView(question)
        val actions = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(5), dp(5), dp(5), dp(5))
            background = rounded(0xfff3f8fa.toInt(), 24)
        }
        if (compactQuestion) actions.addView(question, LinearLayout.LayoutParams(0, -2, 0.85f).apply {
            marginStart = dp(5)
            marginEnd = dp(5)
        })
        panel.addView(actions, LinearLayout.LayoutParams(-1, -2).apply {
            if (!compactQuestion) topMargin = dp(10)
        })
        fun action(text: String, primary: Boolean, run: () -> Unit) {
            val blue = 0xff147fca.toInt()
            val button = label(text, if (landscape) 13 else 14, true).apply {
                gravity = Gravity.CENTER
                setTextColor(if (primary) Color.WHITE else blue)
                background = rounded(if (primary) blue else Color.WHITE, 22, blue)
                setOnClickListener { run() }
                isFocusable = true
            }
            button.minHeight = dp(46)
            actions.addView(button, LinearLayout.LayoutParams(0, -2, 1f).apply {
                if (!primary) marginStart = dp(6)
            })
        }
        action("Keep playing", true) { dialog.dismiss() }
        action("Back to home", false) { dialog.dismiss(); finish() }

        val sections = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = object : ScrollView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val available = this@CustomerGameActivity.findViewById<View>(android.R.id.content).height
                val max = if (landscape) landscapeContentHeight(available)
                    else (available * 0.47f).toInt()
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST))
            }
        }
        scroll.addView(sections)
        panel.addView(scroll, -1, -2)
        dialog.setContentView(panel)
        exitDialog = dialog
        dialog.setOnDismissListener { if (exitDialog === dialog) exitDialog = null }
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.55f)
            if (landscape) {
                val width = this@CustomerGameActivity.findViewById<View>(android.R.id.content).width
                val card = (width * 0.36f).toInt().coerceIn(dp(300), dp(380))
                setGravity(Gravity.CENTER)
                setLayout(minOf(card, width - dp(16)), ViewGroup.LayoutParams.WRAP_CONTENT)
            }
        }
        if (dialog is BottomSheetDialog) {
            dialog.behavior.skipCollapsed = true
            dialog.behavior.isDraggable = true
            dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        }
        fun section(title: String, view: View): LinearLayout {
            val group = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                visibility = if (view is LongBannerView) View.GONE else View.INVISIBLE
            }
            group.addView(label(title, 14, true), LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(12); bottomMargin = dp(6)
            })
            group.addView(view, -1, -2)
            sections.addView(group)
            return group
        }
        fun listener(group: View) = object : SlotListener {
            override fun onSlotFailed(message: String, slotId: String) { group.visibility = View.GONE }
            override fun onSlotLoaded(gs: GameSlot, slotId: String) { group.visibility = View.VISIBLE }
            override fun onSlotClick(gs: GameSlot, slotId: String) {
                // The component opens the next WebView. Remove this one so Back to home stays one hop.
                dialog.dismiss()
                finish()
            }
        }
        BuildConfig.UNITE_EXIT_RECOMMENDATION_SLOT_ID.trim().takeIf { it.isNotEmpty() }?.let { slot ->
            val card = ThreeCardsView(this).apply {
                setPlayButtonVisible(false)
                setGameFilter { game ->
                    val target = PlayableGame.current(game.clickUrl, game.clickUrl, game.id, game.title, game.icon)
                    target != null && (current == null || (target.id != current.id && target.publicUrl != current.publicUrl))
                }
            }
            card.setSlotListener(listener(section("Recommended games", card)))
            card.loadSlot(slot)
        }
        BuildConfig.UNITE_EXIT_AD_SLOT_ID.trim().takeIf { it.isNotEmpty() }?.let { slot ->
            val ad = LongBannerView(this)
            ad.setSlotListener(listener(section("Advertisement", ad)))
            ad.loadSlot(slot)
        }
    }

    private fun label(value: String, size: Int, bold: Boolean) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(0xff192b3e.toInt())
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun landscapeContentHeight(available: Int): Int =
        minOf((available * 0.78f).toInt(),
            (available - dp(if (resources.configuration.fontScale > 1.15f) 158 else 96)).coerceAtLeast(0))

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun rounded(color: Int, radius: Int, border: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (border != null) setStroke(dp(1), border)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::capsule.isInitialized) capsule.resetAnchor()
        if (exitDialog?.isShowing == true) {
            exitDialog?.dismiss()
            webView.post { if (!isFinishing && !isDestroyed) onExitRequested() }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::shortcuts.isInitialized) shortcuts.resume()
    }

    override fun onPause() {
        if (::shortcuts.isInitialized) shortcuts.pause()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::shortcuts.isInitialized) shortcuts.focusReturned()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::shortcuts.isInitialized) shortcuts.save(outState)
    }

    override fun onDestroy() {
        if (::shortcuts.isInitialized) shortcuts.destroy()
        exitDialog?.dismiss()
        super.onDestroy()
    }
}
