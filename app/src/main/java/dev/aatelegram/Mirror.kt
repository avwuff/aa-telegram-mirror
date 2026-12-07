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

    val TELEGRAM_PACKAGES = setOf(
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.telegram.messenger.beta",
    )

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

    fun alwaysMirror(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PREF_ALWAYS, false)

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Telegram messages (Android Auto)", NotificationManager.IMPORTANCE_HIGH)
                .apply { description = "Copies of Telegram messages, posted while Android Auto is connected" }
        )
    }
}
