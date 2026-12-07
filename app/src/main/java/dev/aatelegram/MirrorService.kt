// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aatelegram

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.car.app.connection.CarConnection
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Observer

/**
 * Reads Telegram's (and Nekogram's) notifications and, while Android Auto is connected, reposts each conversation
 * as a notification of our own. Our app declares Android Auto notification support, so the car
 * shows these copies; replies and mark-as-read go back through Telegram's own PendingIntents.
 */
class MirrorService : NotificationListenerService() {

    private var carConnection: CarConnection? = null
    private val carObserver = Observer<Int> { type ->
        val connected = type == CarConnection.CONNECTION_TYPE_PROJECTION ||
            type == CarConnection.CONNECTION_TYPE_NATIVE
        val was = Mirror.carConnected
        Mirror.carConnected = connected
        if (connected != was) {
            Mirror.log(if (connected) "Android Auto connected" else "Android Auto disconnected")
            refresh()
        }
    }

    private val nm by lazy { getSystemService(NotificationManager::class.java) }

    override fun onListenerConnected() {
        Mirror.service = this
        Mirror.ensureChannel(this)
        Mirror.log("Notification listener connected")
        carConnection = CarConnection(this).also { it.type.observeForever(carObserver) }
        refresh()
    }

    override fun onListenerDisconnected() {
        carConnection?.type?.removeObserver(carObserver)
        carConnection = null
        if (Mirror.service === this) Mirror.service = null
        Mirror.log("Notification listener disconnected")
    }

    private fun active(): Boolean = Mirror.carConnected || Mirror.alwaysMirror(this)

    /** Mirror everything Telegram is showing now, or remove all copies when we should be idle. */
    fun refresh() {
        if (active()) {
            val current = try { activeNotifications } catch (e: Exception) { null } ?: return
            val telegram = current.filter { Mirror.isSource(it.packageName) }
            telegram.forEach { mirror(it) }
            // Drop copies whose Telegram original went away while we weren't watching.
            val live = telegram.map { it.key }.toSet()
            cancelOurCopies { it !in live && it != Mirror.TEST_KEY }
        } else {
            cancelOurCopies { it != Mirror.TEST_KEY }
        }
    }

    /** Cancels our own posted copies (found by asking the system, not from memory) whose source key matches. */
    private fun cancelOurCopies(which: (String) -> Boolean) {
        for (n in nm.activeNotifications) {
            val source = n.notification.extras.getString(Mirror.EXTRA_SOURCE_KEY) ?: continue
            if (which(source)) {
                nm.cancel(n.id)
                Mirror.mirrored.remove(source)
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!Mirror.isSource(sbn.packageName)) return
        if (!active()) return
        try {
            mirror(sbn)
        } catch (e: Exception) {
            Mirror.log("Failed to mirror ${shortKey(sbn.key)}: $e")
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) {
        if (!Mirror.isSource(sbn.packageName)) return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        // Always cancel, even if we have no record of it: the copy may still be showing.
        Mirror.mirrored.remove(sbn.key)
        nm.cancel(copyId(sbn.key))
        Mirror.log("${Mirror.appForKey(sbn.key)} removed ${shortKey(sbn.key)} (reason $reason); removed our copy")
    }

    private fun mirror(sbn: StatusBarNotification) {
        val n = sbn.notification
        // Telegram posts one notification per chat plus a group summary; the summary has no actions.
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)
        val src = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)

        val me = src?.user?.let(::cleanPerson) ?: Person.Builder().setName("Me").build()
        val style = NotificationCompat.MessagingStyle(me)
        if (src != null && src.messages.isNotEmpty()) {
            style.conversationTitle = src.conversationTitle
            style.isGroupConversation = src.isGroupConversation
            for (m in src.messages) {
                style.addMessage(
                    NotificationCompat.MessagingStyle.Message(m.text ?: "", m.timestamp, m.person?.let(::cleanPerson))
                )
            }
        } else {
            if (text.isNullOrBlank()) return
            style.addMessage(text, sbn.postTime, Person.Builder().setName(title ?: Mirror.appForKey(sbn.key)).build())
        }

        val last = style.messages.last()
        val chat = (style.conversationTitle ?: last.person?.name ?: title ?: "?").toString()
        val signature = "${style.messages.size}|${last.timestamp}|${last.text}"
        if (Mirror.mirrored[sbn.key] == signature) return // Telegram re-posted with nothing new

        // Find Telegram's reply and mark-as-read actions (regular, invisible and Wear actions).
        val actions = buildList {
            for (i in 0 until NotificationCompat.getActionCount(n)) NotificationCompat.getAction(n, i)?.let(::add)
            addAll(NotificationCompat.getInvisibleActions(n))
            addAll(NotificationCompat.WearableExtender(n).actions)
        }
        val reply = actions.firstOrNull { a ->
            a.actionIntent != null && a.remoteInputs?.any { it.allowFreeFormInput } == true &&
                (a.semanticAction == NotificationCompat.Action.SEMANTIC_ACTION_REPLY ||
                    a.semanticAction == NotificationCompat.Action.SEMANTIC_ACTION_NONE)
        }
        val replyInput = reply?.remoteInputs?.firstOrNull { it.allowFreeFormInput }
        val read = actions.firstOrNull { it.semanticAction == NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ }
            ?: actions.firstOrNull { it.remoteInputs.isNullOrEmpty() && it.title?.contains("read", ignoreCase = true) == true }

        val isNew = !Mirror.mirrored.containsKey(sbn.key)
        Mirror.mirrored[sbn.key] = signature

        val b = NotificationCompat.Builder(this, Mirror.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(last.timestamp)
            .setShowWhen(true)
            .setContentIntent(n.contentIntent)
            .setAutoCancel(true)
            // A group of its own, so Android doesn't wrap our copies in an automatic summary.
            .setGroup("chat:${copyId(sbn.key)}")
            .addExtras(Bundle().apply { putString(Mirror.EXTRA_SOURCE_KEY, sbn.key) })
            .addAction(
                replyAction(
                    this,
                    actionIntent(this, Mirror.ACTION_REPLY, sbn.key, chat, reply?.actionIntent, replyInput?.resultKey),
                )
            )
            .addAction(
                readAction(this, actionIntent(this, Mirror.ACTION_READ, sbn.key, chat, read?.actionIntent, null))
            )
        n.getLargeIcon()?.let { toBitmapIcon(it) }?.let { b.setLargeIcon(it.toIcon(this)) }

        nm.notify(copyId(sbn.key), b.build())
        Mirror.log(
            (if (isNew) "Mirrored " else "Updated ") + "\"$chat\" ${shortKey(sbn.key)}" +
                " (reply: ${if (reply != null) "yes" else "NOT FOUND"}, read: ${if (read != null) "yes" else "NOT FOUND"})"
        )
    }

    /** Person icons from Telegram may be URIs or resources of Telegram's package; turn them into bitmaps. */
    private fun cleanPerson(p: Person): Person {
        val icon = p.icon ?: return p
        return p.toBuilder().setIcon(toBitmapIcon(icon.toIcon(this))).build()
    }

    private fun toBitmapIcon(icon: Icon): IconCompat? {
        if (icon.type == Icon.TYPE_BITMAP || icon.type == Icon.TYPE_ADAPTIVE_BITMAP) {
            return IconCompat.createFromIcon(this, icon)
        }
        return try {
            icon.loadDrawable(this)?.toBitmap(192, 192)?.let { IconCompat.createWithBitmap(it) }
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        /**
         * Our notification id for a Telegram chat. One plain id per chat and no tag, like a normal
         * messaging app: Android Auto didn't remove copies that shared one id and differed by tag.
         */
        fun copyId(sourceKey: String): Int = sourceKey.hashCode()

        /** Telegram's key looks like "0|org.telegram.messenger|<id>|null|<uid>"; the id is enough for logs. */
        fun shortKey(key: String): String = key.split('|').getOrNull(2)?.let { "#$it" } ?: key

        /**
         * Our action's PendingIntent. It carries Telegram's own PendingIntent, so a reply still
         * works if this process restarted or no longer tracks the chat.
         */
        fun actionIntent(
            ctx: Context,
            action: String,
            key: String,
            chat: String,
            target: PendingIntent?,
            resultKey: String?,
        ): PendingIntent {
            val intent = Intent(ctx, ActionReceiver::class.java)
                .setAction(action)
                // Unique data per chat and action, so each PendingIntent is distinct.
                .setData(Uri.parse("aatg://$action/${Uri.encode(key)}"))
                .putExtra(Mirror.EXTRA_SOURCE_KEY, key)
                .putExtra(Mirror.EXTRA_CHAT, chat)
            if (target != null) intent.putExtra(Mirror.EXTRA_TARGET, target)
            if (resultKey != null) intent.putExtra(Mirror.EXTRA_RESULT_KEY, resultKey)
            return PendingIntent.getBroadcast(
                ctx, 0, intent,
                // Mutable: the system has to add the RemoteInput reply text.
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
        }

        fun replyAction(ctx: Context, pi: PendingIntent): NotificationCompat.Action =
            NotificationCompat.Action.Builder(IconCompat.createWithResource(ctx, R.drawable.ic_notification), "Reply", pi)
                .addRemoteInput(RemoteInput.Builder(Mirror.KEY_REPLY_TEXT).setLabel("Reply").build())
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .setShowsUserInterface(false)
                .build()

        fun readAction(ctx: Context, pi: PendingIntent): NotificationCompat.Action =
            NotificationCompat.Action.Builder(IconCompat.createWithResource(ctx, R.drawable.ic_notification), "Mark as read", pi)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .setShowsUserInterface(false)
                .build()
    }
}
