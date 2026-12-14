// SPDX-License-Identifier: GPL-3.0-or-later
package dev.aatelegram

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person

/** Setup and status screen. */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var logView: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            update()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        status = TextView(this).apply { textSize = 16f }
        col.addView(status)

        col.addView(button("Allow notification access") {
            startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(
                        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        ComponentName(this, MirrorService::class.java).flattenToString(),
                    )
            )
        })
        col.addView(button("Allow posting notifications") {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        })
        col.addView(switch("Show group chats", Mirror.mirrorGroups(this), pad) { on ->
            Mirror.setPref(this, Mirror.PREF_GROUPS, on)
            Mirror.log(if (on) "Group chats shown" else "Group chats hidden")
        })
        col.addView(switch("Hide pinned-message notices", Mirror.hidePins(this), pad) { on ->
            Mirror.setPref(this, Mirror.PREF_HIDE_PINS, on)
            Mirror.log(if (on) "Pinned-message notices hidden" else "Pinned-message notices shown")
        })
        col.addView(switch("Mirror even without Android Auto (for testing)", Mirror.alwaysMirror(this), pad) { on ->
            Mirror.setPref(this, Mirror.PREF_ALWAYS, on)
            Mirror.log(if (on) "Mirroring always on" else "Mirroring only with Android Auto")
        })
        col.addView(button("Send a test message") { postTest() })

        col.addView(TextView(this).apply {
            text = "Log"
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, pad, 0, pad / 4)
        })
        logView = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setTextIsSelectable(true)
        }
        col.addView(logView)

        val scroll = ScrollView(this).apply { addView(col) }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    private fun switch(label: String, checked: Boolean, pad: Int, onChange: (Boolean) -> Unit) =
        Switch(this).apply {
            text = label
            isChecked = checked
            setPadding(0, pad / 2, 0, pad / 2)
            setOnCheckedChangeListener { _, on ->
                onChange(on)
                Mirror.service?.refresh()
            }
        }

    private fun button(label: String, onClick: (View) -> Unit) =
        Button(this).apply { text = label; setOnClickListener(onClick) }

    private fun update() {
        val access = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        val post = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val apps = Mirror.SOURCE_APPS.keys.filter { isInstalled(it) }
        status.text = buildString {
            appendLine("Notification access: ${if (access) "allowed" else "NOT ALLOWED"}")
            appendLine("Post notifications: ${if (post) "allowed" else "NOT ALLOWED"}")
            appendLine("Listener running: ${if (Mirror.service != null) "yes" else "no"}")
            appendLine("Android Auto: ${if (Mirror.carConnected) "connected" else "not connected"}")
            appendLine("Telegram/Nekogram: ${apps.ifEmpty { listOf("not found") }.joinToString()}")
            appendLine("Chats mirrored now: ${Mirror.mirrored.size}")
            append("Music player: ${MediaBridge.metadata?.description?.title?.let { "\"$it\"" } ?: "none"}")
        }
        logView.text = Mirror.logText()
    }

    private fun isInstalled(pkg: String) = try {
        packageManager.getPackageInfo(pkg, 0); true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    /** Posts a fake conversation through the same notification shape, to check Android Auto shows it. */
    private fun postTest() {
        Mirror.ensureChannel(this)
        val sender = Person.Builder().setName("Test Contact").setKey("test").build()
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName("Me").build())
            .addMessage("This is a test message from AA Telegram Mirror.", System.currentTimeMillis(), sender)
        val chat = "Test Contact"
        val n = NotificationCompat.Builder(this, Mirror.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(
                MirrorService.replyAction(
                    this, MirrorService.actionIntent(this, Mirror.ACTION_REPLY, Mirror.TEST_KEY, chat, null, null),
                )
            )
            .addAction(
                MirrorService.readAction(
                    this, MirrorService.actionIntent(this, Mirror.ACTION_READ, Mirror.TEST_KEY, chat, null, null),
                )
            )
            .build()
        getSystemService(NotificationManager::class.java).notify(MirrorService.copyId(Mirror.TEST_KEY), n)
        Mirror.log("Posted test message")
    }
}
