// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aatelegram

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.RemoteInput
import androidx.core.content.IntentCompat

/**
 * Handles Reply and Mark as read from our copies by firing Telegram's own actions. Telegram's
 * PendingIntents travel in our intent's extras, so this works without any in-memory state.
 */
class ActionReceiver : BroadcastReceiver() {

    override fun onReceive(ctx: Context, intent: Intent) {
        val key = intent.getStringExtra(Mirror.EXTRA_SOURCE_KEY) ?: return
        val chat = intent.getStringExtra(Mirror.EXTRA_CHAT) ?: MirrorService.shortKey(key)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val app = Mirror.appForKey(key)
        val target = IntentCompat.getParcelableExtra(intent, Mirror.EXTRA_TARGET, PendingIntent::class.java)

        when (intent.action) {
            Mirror.ACTION_REPLY -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Mirror.KEY_REPLY_TEXT)
                val resultKey = intent.getStringExtra(Mirror.EXTRA_RESULT_KEY)
                when {
                    key == Mirror.TEST_KEY -> Mirror.log("Test reply received: \"$text\"")
                    text.isNullOrEmpty() -> Mirror.log("Reply to \"$chat\" arrived without text")
                    target == null || resultKey == null ->
                        // Telegram gives some chats (channels, read-only groups) no inline reply.
                        Mirror.log("Can't reply to \"$chat\": $app offers no reply for this chat")
                    else -> try {
                        val fillIn = Intent()
                        RemoteInput.addResultsToIntent(
                            arrayOf(RemoteInput.Builder(resultKey).build()), fillIn,
                            Bundle().apply { putCharSequence(resultKey, text) },
                        )
                        RemoteInput.setResultsSource(fillIn, RemoteInput.SOURCE_FREE_FORM_INPUT)
                        target.send(ctx, 0, fillIn)
                        Mirror.log("Sent reply to \"$chat\" via $app (${text.length} chars)")
                    } catch (e: Exception) {
                        Mirror.log("Reply to \"$chat\" failed: $e")
                    }
                }
            }
            Mirror.ACTION_READ -> when {
                key == Mirror.TEST_KEY -> Mirror.log("Test message marked as read")
                target == null -> Mirror.log("No mark-as-read action from $app for \"$chat\"; dismissed our copy only")
                else -> try {
                    target.send()
                    Mirror.log("Marked \"$chat\" as read via $app")
                } catch (e: Exception) {
                    Mirror.log("Mark \"$chat\" as read failed: $e")
                }
            }
        }

        // Telegram usually clears or updates its notification after this, and we follow it.
        // Remove our copy now anyway, so Android Auto doesn't keep showing a handled message.
        Mirror.mirrored.remove(key)
        nm.cancel(MirrorService.copyId(key))
    }
}
