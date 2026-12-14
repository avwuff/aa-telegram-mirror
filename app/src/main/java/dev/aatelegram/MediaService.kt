// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aatelegram

import android.os.Bundle
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import androidx.media.MediaBrowserServiceCompat

/**
 * The media app Android Auto connects to. Playback stays in Telegram: this service only hands
 * Android Auto our mirrored session from [MediaBridge], plus a one-item list with the current track.
 */
class MediaService : MediaBrowserServiceCompat() {

    override fun onCreate() {
        super.onCreate()
        sessionToken = MediaBridge.session(this).sessionToken
        MediaBridge.onTrackChanged = { notifyChildrenChanged(ROOT) }
    }

    override fun onDestroy() {
        MediaBridge.onTrackChanged = null
        super.onDestroy()
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot? {
        // Don't offer playback resumption: the phone would show a "resume" card for us next to Telegram's.
        if (rootHints?.getBoolean(BrowserRoot.EXTRA_RECENT) == true) return null
        return BrowserRoot(ROOT, null)
    }

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowserCompat.MediaItem>>) {
        val items = mutableListOf<MediaBrowserCompat.MediaItem>()
        val d = MediaBridge.metadata?.description
        if (parentId == ROOT && MediaBridge.isAttached && d?.title != null) {
            val desc = MediaDescriptionCompat.Builder()
                .setMediaId(NOW_PLAYING)
                .setTitle(d.title)
                .setSubtitle(d.subtitle)
                .setIconBitmap(d.iconBitmap)
                .build()
            items.add(MediaBrowserCompat.MediaItem(desc, MediaBrowserCompat.MediaItem.FLAG_PLAYABLE))
        }
        result.sendResult(items)
    }

    companion object {
        const val ROOT = "root"
        const val NOW_PLAYING = "now_playing"
    }
}
