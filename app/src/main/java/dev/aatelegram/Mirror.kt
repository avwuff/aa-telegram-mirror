// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aatelegram

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** State shared by the listener service, the action receiver and the settings screen (one process). */
object Mirror {
    const val TAG = "AATgMirror"
    const val CHANNEL_ID = "telegram_car"
    const val KEY_REPLY_TEXT = "aa_reply_text"
    const val EXTRA_SOURCE_KEY = "source_key"
    const val ACTION_REPLY = "dev.aatelegram.REPLY"
    const val ACTION_READ = "dev.aatelegram.READ"
    const val TEST_KEY = "test"

    const val PREFS = "settings"
    const val PREF_ALWAYS = "mirror_without_car"
    const val PREF_GROUPS = "mirror_groups"
    const val PREF_HIDE_PINS = "hide_pins"

    /** Apps we mirror: package -> name for the log. Nekogram is a Telegram fork with the same notifications. */
    val SOURCE_APPS = mapOf(
        "org.telegram.messenger" to "Telegram",
        "org.telegram.messenger.web" to "Telegram",
        "org.telegram.messenger.beta" to "Telegram",
        "tw.nekomimi.nekogram" to "Nekogram",
        "tw.nekomimi.nekogram.beta" to "Nekogram",
    )

    fun isSource(pkg: String) = pkg in SOURCE_APPS

    /** App name for a notification key such as "0|org.telegram.messenger|<id>|null|<uid>". */
    fun appForKey(key: String): String = SOURCE_APPS[key.split('|').getOrNull(1)] ?: "Telegram"

    /** Telegram's own action, carried inside our action's intent. */
    const val EXTRA_TARGET = "telegram_action"
    /** RemoteInput result key that Telegram's reply receiver reads. */
    const val EXTRA_RESULT_KEY = "telegram_result_key"
    /** Chat name, for the log. */
    const val EXTRA_CHAT = "chat_name"

    /**
     * Mirrored chats: Telegram's notification key -> a signature of its last message, so a
     * repost with nothing new is skipped. Only used for de-duplication; actions don't depend on it.
     */
    val mirrored = ConcurrentHashMap<String, String>()

    /** Notifications we chose not to mirror: key -> reason, so each is logged once. */
    val skipped = ConcurrentHashMap<String, String>()

    @Volatile var carConnected = false
    @Volatile var service: MirrorService? = null

    private val log = ArrayDeque<String>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun log(msg: String) {
        Log.i(TAG, msg)
        synchronized(log) {
            log.addFirst("${timeFmt.format(Date())}  $msg")
            while (log.size > 60) log.removeLast()
        }
    }

    fun logText(): String = synchronized(log) { log.joinToString("\n") }

    private fun pref(ctx: Context, key: String, default: Boolean) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(key, default)

    fun alwaysMirror(ctx: Context) = pref(ctx, PREF_ALWAYS, false)
    fun mirrorGroups(ctx: Context) = pref(ctx, PREF_GROUPS, true)
    fun hidePins(ctx: Context) = pref(ctx, PREF_HIDE_PINS, true)

    fun setPref(ctx: Context, key: String, on: Boolean) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(key, on).apply()

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Telegram messages (Android Auto)", NotificationManager.IMPORTANCE_HIGH)
                .apply { description = "Copies of Telegram messages, posted while Android Auto is connected" }
        )
    }
}
