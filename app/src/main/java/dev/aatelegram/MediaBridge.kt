// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aatelegram

import android.app.Notification
import android.content.Context
import android.media.session.MediaSession
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat

/**
 * Mirrors Telegram's music player into a media session of our own, which Android Auto shows as a
 * media app (through [MediaService]). Track info and playback state are copied from Telegram's
 * session; play, pause, next, previous and seek are forwarded to it.
 */
object MediaBridge {
    private val main = Handler(Looper.getMainLooper())

    private var session: MediaSessionCompat? = null
    private var controller: MediaControllerCompat? = null
    /** Key of the Telegram notification that carries the player's session token. */
    private var sourceKey: String? = null
    private var lastTitle: String? = null

    /** Called when the browse list should be refreshed (current track changed). */
    @Volatile var onTrackChanged: (() -> Unit)? = null

    /** Our session, created on first use. Owned by the process, shared by the listener and the browser service. */
    fun session(ctx: Context): MediaSessionCompat = session ?: MediaSessionCompat(ctx.applicationContext, "AATelegramMirror").also {
        it.setCallback(callback, main)
        it.setPlaybackState(PlaybackStateCompat.Builder().setState(PlaybackStateCompat.STATE_NONE, 0, 0f).build())
        session = it
    }

    val metadata: MediaMetadataCompat? get() = session?.controller?.metadata
    val isAttached: Boolean get() = controller != null

    /** True if this notification is a media player notification (it carries a media session). */
    fun isMedia(sbn: StatusBarNotification): Boolean =
        sbn.notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)

    /** Follow the player session in this Telegram notification. Does nothing if it's the one we already follow. */
    fun attach(ctx: Context, sbn: StatusBarNotification) {
        val token = sbn.notification.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
            ?: return
        val compatToken = MediaSessionCompat.Token.fromToken(token)
        if (controller?.sessionToken == compatToken) return
        detach(ctx, log = false)
        val c = try {
            MediaControllerCompat(ctx.applicationContext, compatToken)
        } catch (e: Exception) {
            Mirror.log("Can't follow ${Mirror.appForKey(sbn.key)} player: $e")
            return
        }
        controller = c
        sourceKey = sbn.key
        c.registerCallback(controllerCallback, main)
        val s = session(ctx)
        s.isActive = true
        copyMetadata(c.metadata)
        copyState(c.playbackState)
        Mirror.log("Following ${Mirror.appForKey(sbn.key)} music player")
    }

    /** Stop following Telegram's player and hide our session. */
    fun detach(ctx: Context, log: Boolean = true) {
        val c = controller ?: return
        c.unregisterCallback(controllerCallback)
        controller = null
        sourceKey = null
        lastTitle = null
        session(ctx).apply {
            setPlaybackState(PlaybackStateCompat.Builder().setState(PlaybackStateCompat.STATE_NONE, 0, 0f).build())
            setMetadata(null)
            isActive = false
        }
        onTrackChanged?.invoke()
        if (log) Mirror.log("Music player closed")
    }

    fun isSourceKey(key: String) = key == sourceKey

    private val controllerCallback = object : MediaControllerCompat.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadataCompat?) = copyMetadata(metadata)
        override fun onPlaybackStateChanged(state: PlaybackStateCompat?) = copyState(state)
        override fun onSessionDestroyed() {
            session?.let { s ->
                controller?.unregisterCallback(this)
                controller = null
                sourceKey = null
                s.setPlaybackState(PlaybackStateCompat.Builder().setState(PlaybackStateCompat.STATE_NONE, 0, 0f).build())
                s.isActive = false
                Mirror.log("Music player session ended")
            }
        }
    }

    private fun copyMetadata(metadata: MediaMetadataCompat?) {
        val s = session ?: return
        s.setMetadata(metadata)
        val title = metadata?.description?.title?.toString()
        if (title != lastTitle) {
            lastTitle = title
            if (title != null) {
                val artist = metadata.description.subtitle
                Mirror.log("Now playing: $title" + if (artist.isNullOrBlank()) "" else " - $artist")
            }
            onTrackChanged?.invoke()
        }
    }

    private fun copyState(state: PlaybackStateCompat?) {
        val s = session ?: return
        if (state == null) {
            s.setPlaybackState(PlaybackStateCompat.Builder().setState(PlaybackStateCompat.STATE_NONE, 0, 0f).build())
            return
        }
        // A fresh state, not a copy: Telegram's custom actions carry icon ids from Telegram's own
        // resources, which Android Auto can't load for our app and draws as warning triangles.
        val b = PlaybackStateCompat.Builder()
            .setState(state.state, state.position, state.playbackSpeed, state.lastPositionUpdateTime)
            .setBufferedPosition(state.bufferedPosition)
            .setActiveQueueItemId(state.activeQueueItemId)
            .setErrorMessage(state.errorCode, state.errorMessage)
            .setExtras(state.extras)
            // Offer the controls Android Auto shows; Telegram may not list all of them.
            .setActions(state.actions or SUPPORTED)
        val names = mutableListOf<String>()
        for (a in state.customActions) {
            b.addCustomAction(
                PlaybackStateCompat.CustomAction.Builder(a.action, a.name, iconFor(a)).setExtras(a.extras).build()
            )
            names += "${a.name} [${a.action}]"
        }
        val summary = names.joinToString()
        if (summary != lastCustom) {
            lastCustom = summary
            if (names.isNotEmpty()) Mirror.log("Player buttons: $summary")
        }
        s.setPlaybackState(b.build())
    }

    private var lastCustom: String? = null

    /** Our own icon for a Telegram custom action, matched by its id or (English) name. */
    private fun iconFor(a: PlaybackStateCompat.CustomAction): Int {
        val key = "${a.action} ${a.name}".lowercase()
        return when {
            "shuffle" in key -> R.drawable.ic_shuffle
            "repeat" in key && ("one" in key || "track" in key || "song" in key) -> R.drawable.ic_repeat_one
            "repeat" in key || "loop" in key -> R.drawable.ic_repeat
            else -> R.drawable.ic_more
        }
    }

    private const val SUPPORTED = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_STOP or
        PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID

    private fun controls(what: String): MediaControllerCompat.TransportControls? {
        val c = controller
        if (c == null) Mirror.log("$what: no Telegram player to control")
        return c?.transportControls
    }

    /** Commands from Android Auto, forwarded to Telegram's player. */
    private val callback = object : MediaSessionCompat.Callback() {
        override fun onPlay() { controls("Play")?.play() }
        override fun onPause() { controls("Pause")?.pause() }
        override fun onSkipToNext() { controls("Next")?.skipToNext() }
        override fun onSkipToPrevious() { controls("Previous")?.skipToPrevious() }
        override fun onStop() { controls("Stop")?.stop() }
        override fun onSeekTo(pos: Long) { controls("Seek")?.seekTo(pos) }
        override fun onCustomAction(action: String?, extras: android.os.Bundle?) {
            if (action != null) controls("Button $action")?.sendCustomAction(action, extras)
        }
        override fun onPlayFromMediaId(mediaId: String?, extras: android.os.Bundle?) { controls("Play")?.play() }
    }
}
