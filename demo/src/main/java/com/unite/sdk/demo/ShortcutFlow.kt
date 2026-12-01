package com.unite.sdk.demo

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.unite.sdk.utils.ImageLoader

/** Holds a tap's game identity until its image is ready and the system can take over. */
internal class ShortcutFlow(
    private val activity: Activity,
    private val current: () -> PlayableGame?,
) : SharedPreferences.OnSharedPreferenceChangeListener {
    companion object {
        // Shared serial worker bounds the memory used to encode 96px thumbnails.
        internal val iconEncoder = Executors.newSingleThreadExecutor()
    }

    private class Artwork(val bitmap: Bitmap, val fromGame: Boolean) {
        var encoded: String? = null
        var encoding = false
    }
    private data class Operation(val game: PlayableGame, val art: Artwork)

    private val fallback by lazy {
        Artwork(snapshot(requireNotNull(activity.getDrawable(R.drawable.game_shortcut))), false)
    }
    private var imageUrl: String? = null
    private var icon: Artwork? = null
    private var generation = 0
    private var waiting: Operation? = null
    private var preparing: AlertDialog? = null
    private var success: AlertDialog? = null
    private var foreground = false
    private var launched = false

    fun prefetch(url: String) {
        if (url == imageUrl) return
        imageUrl = url
        icon = null
        val request = ++generation
        if (url.isBlank()) {
            prepare(fallback)
            return
        }
        ImageLoader.loadThumbnail(activity, url, 96) { drawable ->
            if (request == generation && !activity.isDestroyed) {
                val art = drawable?.let { Artwork(snapshot(it), true) } ?: fallback
                icon = art
                prepare(art)
            }
        }
    }

    fun start(game: PlayableGame) {
        if (waiting != null || launched || success?.isShowing == true) return
        prefetch(game.icon)
        // Pick exactly once. A late thumbnail can warm the next tap, never change this one.
        val art = icon ?: fallback
        waiting = Operation(game, art)
        prepare(art)
        advance()
    }

    private fun prepare(art: Artwork) {
        if (art.encoded != null || art.encoding) return
        art.encoding = true
        iconEncoder.execute {
            val bytes = ByteArrayOutputStream().use {
                art.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                it.toByteArray()
            }
            val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
            activity.runOnUiThread {
                art.encoded = encoded
                art.encoding = false
                if (waiting?.art === art) advance()
            }
        }
    }

    private fun advance() {
        val (game, art) = waiting ?: return
        if (!foreground || activity.isFinishing) return
        val encoded = art.encoded
        if (encoded == null) {
            if (preparing == null) preparing = AlertDialog.Builder(activity)
                .setTitle(R.string.shortcut_preparing)
                .setView(row(game.title, art.bitmap, progress = true))
                .setOnCancelListener { waiting = null; preparing = null }
                .show()
            return
        }
        waiting = null
        preparing?.dismiss()
        preparing = null
        launched = true
        val result = GameShortcuts.request(activity, game, art.bitmap, encoded, art.fromGame)
        if (result == GameShortcuts.Result.REQUESTED) return
        launched = false
        val message = when (result) {
            GameShortcuts.Result.ALREADY_ADDED -> R.string.shortcut_duplicate
            GameShortcuts.Result.UNSUPPORTED -> R.string.shortcut_unsupported
            else -> R.string.shortcut_failed
        }
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }

    fun resume() {
        launched = false
        foreground = true
        GameShortcuts.prefs(activity).registerOnSharedPreferenceChangeListener(this)
        advance()
        showConfirmation()
    }

    fun pause() {
        foreground = false
        GameShortcuts.prefs(activity).unregisterOnSharedPreferenceChangeListener(this)
    }

    fun focusReturned() {
        launched = false
        showConfirmation()
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) {
        if (key?.startsWith("confirmed_") == true) showConfirmation()
    }

    private fun showConfirmation() {
        if (!foreground || activity.isFinishing || success != null) return
        val key = current()?.let(GameShortcuts::key) ?: return
        val confirmation = GameShortcuts.confirmation(activity, key) ?: return
        launched = false
        success = AlertDialog.Builder(activity)
            .setTitle(R.string.shortcut_added)
            .setView(row(confirmation.title, confirmation.icon, progress = false))
            .setCancelable(false)
            .setPositiveButton(R.string.shortcut_ok) { _, _ ->
                GameShortcuts.dismiss(activity, key, confirmation.token)
                success = null
            }.show()
    }

    fun save(state: Bundle) {
        waiting?.let { (game, art) ->
            state.putStringArray("preparing_shortcut", arrayOf(game.id, game.title, game.publicUrl, game.icon))
            state.putParcelable("preparing_art", art.bitmap)
            state.putBoolean("preparing_game_icon", art.fromGame)
        }
    }

    fun restore(state: Bundle?) {
        val game = state?.getStringArray("preparing_shortcut") ?: return
        @Suppress("DEPRECATION")
        val bitmap = state.getParcelable<Bitmap>("preparing_art") ?: return
        if (game.size != 4) return
        val art = Artwork(bitmap, state.getBoolean("preparing_game_icon"))
        waiting = Operation(PlayableGame(game[0], game[1], game[2], game[3]), art)
        prepare(art)
    }

    fun destroy() {
        pause()
        waiting = null
        generation++
        preparing?.dismiss()
        success?.dismiss()
    }

    private fun row(title: String, bitmap: Bitmap, progress: Boolean) = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(24), dp(16), dp(24), dp(12))
        addView(ImageView(activity).apply { setImageBitmap(bitmap) }, dp(48), dp(48))
        addView(TextView(activity).apply {
            text = title
            textSize = 16f
            setPadding(dp(12), 0, dp(8), 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (progress) addView(ProgressBar(activity), dp(28), dp(28))
    }

    private fun snapshot(drawable: Drawable): Bitmap {
        val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val bounds = drawable.copyBounds()
        drawable.setBounds(0, 0, 96, 96)
        drawable.draw(Canvas(bitmap))
        drawable.bounds = bounds
        return bitmap
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density + 0.5f).toInt()
}
