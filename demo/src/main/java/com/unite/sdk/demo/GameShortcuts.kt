package com.unite.sdk.demo

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.util.Base64
import com.unite.sdk.game.GameLauncher
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

class ShortcutPinnedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra("game") ?: return
        val token = intent.data?.lastPathSegment ?: return
        GameShortcuts.confirm(context, key, token)
    }
}

internal object GameShortcuts {
    private const val ACTION = "com.unite.sdk.demo.OPEN_PINNED_GAME"
    private const val STORE = "pinned_games"
    enum class Result { REQUESTED, ALREADY_ADDED, UNSUPPORTED, FAILED }
    data class Confirmation(val token: String, val title: String, val icon: Bitmap)

    fun prefs(context: Context) = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)

    fun key(game: PlayableGame): String =
        MessageDigest.getInstance("SHA-256").digest(game.publicUrl.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun request(activity: Activity, game: PlayableGame, bitmap: Bitmap, encodedIcon: String, hasGameIcon: Boolean): Result {
        if (Build.VERSION.SDK_INT < 26) return Result.UNSUPPORTED
        val manager = activity.getSystemService(ShortcutManager::class.java) ?: return Result.UNSUPPORTED
        val key = key(game)
        try {
            if (!manager.isRequestPinShortcutSupported) return Result.UNSUPPORTED
            val entry = Intent(activity, MainActivity::class.java).setAction(ACTION).putExtra("game", key)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            val info = ShortcutInfo.Builder(activity, key).setShortLabel(game.title.take(40))
                .setLongLabel(game.title).setIcon(Icon.createWithBitmap(bitmap)).setIntent(entry).build()
            val data = JSONObject().put("id", game.id).put("title", game.title).put("url", game.publicUrl)
            val prefs = prefs(activity)
            prefs.edit().putString(key, data.toString()).apply()
            if (manager.pinnedShortcuts.any { it.id == key }) {
                // A cold-launched game can lack fresh artwork; keep the existing launcher icon.
                if (hasGameIcon) manager.updateShortcuts(listOf(info))
                return Result.ALREADY_ADDED
            }
            val token = UUID.randomUUID().toString()
            val callback = Intent(activity, ShortcutPinnedReceiver::class.java)
                .setData(Uri.parse("shortcut-confirmation://local/" + token)).putExtra("game", key)
            val ack = PendingIntent.getBroadcast(activity, 0, callback,
                PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE)
            // Keep the exact icon and title across process death. A retry replaces any unconfirmed request.
            prefs.edit().putString("request_" + key, token)
                .putString("label_" + key, game.title)
                .putString("icon_" + key, encodedIcon)
                .remove("confirmed_" + key).apply()
            if (manager.requestPinShortcut(info, ack.intentSender)) return Result.REQUESTED
            ack.cancel()
        } catch (_: RuntimeException) {
            // A policy change or an unavailable launcher can reject the request.
        }
        clear(activity, key)
        return Result.FAILED
    }

    fun confirm(context: Context, key: String, token: String) {
        val prefs = prefs(context)
        if (prefs.getString("request_" + key, null) == token)
            prefs.edit().putString("confirmed_" + key, token).apply()
    }

    fun confirmation(context: Context, key: String): Confirmation? {
        val prefs = prefs(context)
        val token = prefs.getString("confirmed_" + key, null) ?: return null
        val label = prefs.getString("label_" + key, null) ?: return null
        val encoded = prefs.getString("icon_" + key, null) ?: return null
        val bytes = Base64.decode(encoded, Base64.DEFAULT)
        val icon = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        return Confirmation(token, label, icon)
    }

    fun dismiss(context: Context, key: String, token: String) {
        if (prefs(context).getString("confirmed_" + key, null) == token) clear(context, key)
    }

    private fun clear(context: Context, key: String) {
        prefs(context).edit().remove("request_" + key).remove("confirmed_" + key)
            .remove("label_" + key).remove("icon_" + key).apply()
    }

    fun openFrom(activity: Activity, intent: Intent) {
        if (intent.action != ACTION) return
        val key = intent.getStringExtra("game")?.takeIf { it.matches(Regex("[0-9a-f]{64}")) } ?: return
        val stored = activity.getSharedPreferences(STORE, Context.MODE_PRIVATE).getString(key, null) ?: return
        val data = runCatching { JSONObject(stored) }.getOrNull() ?: return
        val url = data.optString("url")
        val game = PlayableGame.current(url, url, data.optString("id"), data.optString("title"), "") ?: return
        GameLauncher.openSavedGame(activity, game.id, game.title, game.publicUrl)
    }
}
