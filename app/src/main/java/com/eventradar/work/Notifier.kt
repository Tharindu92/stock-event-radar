package com.eventradar.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.eventradar.data.RadarItem
import com.eventradar.data.Store
import com.eventradar.ui.MainActivity
import com.eventradar.ui.whenText

object Notifier {
    const val CHANNEL_ID = "earnings_alerts"
    const val UPDATES_CHANNEL_ID = "market_updates"
    private const val NOTIFICATION_ID = 1

    fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID, "Earnings alerts", NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = "Stocks reporting earnings in the next 2 days" }
        val updates = NotificationChannel(
            UPDATES_CHANNEL_ID, "AI guesses, after-hours moves and results", NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = "New AI guess, first move after the report, and whether the guess was right" }
        context.getSystemService(NotificationManager::class.java).apply {
            createNotificationChannel(channel)
            createNotificationChannel(updates)
        }
    }

    /** No pings at night (phone time); due alerts are sent at the next check after 07:00. */
    fun isQuietHours(now: java.time.LocalTime = java.time.LocalTime.now()) =
        now.hour >= 23 || now.hour < 7

    /**
     * Sends AI-guess / after-hours / result notifications that have not been sent yet.
     * With [post] = false (you are looking at the app) they are only marked as seen.
     */
    fun notifyEvents(context: Context, store: Store, items: List<RadarItem>, post: Boolean) {
        val nowNy = java.time.ZonedDateTime.now(java.time.ZoneId.of("America/New_York")).toLocalDateTime()
        val already = store.alertKeys
        val due = EventAlerts.due(items, store.predictions, already, nowNy, bigMoves = store.bigMoves, themes = store.moveThemes)
        if (due.isEmpty()) return
        if (post) {
            if (isQuietHours() || !canNotify(context)) return
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            due.forEach { a ->
                val n = NotificationCompat.Builder(context, UPDATES_CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_menu_compass)
                    .setContentTitle(a.title)
                    .setContentText(a.text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(a.text))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build()
                @Suppress("MissingPermission") // checked in canNotify()
                NotificationManagerCompat.from(context).notify(a.key.hashCode(), n)
            }
        }
        val now = System.currentTimeMillis()
        store.addToInbox(due.map { com.eventradar.data.InboxEntry(it.key, it.title, it.text, now) })
        store.alertKeys = EventAlerts.prune(already + due.map { it.key }, nowNy.toLocalDate())
    }

    /**
     * Notifies about events 0–2 days away. Each (symbol, date, daysUntil) is announced once,
     * so you get one heads-up 2 days before and another 1 day before.
     */
    fun notifyUpcoming(context: Context, store: Store, items: List<RadarItem>, force: Boolean = false) {
        val already = store.notifiedKeys
        val due = items.filter { it.daysUntil in 0..2 }
        val fresh = if (force) due else due.filter { key(it) !in already }
        if (fresh.isEmpty()) return
        // The inbox gets the heads-up even when Android notifications are off.
        store.addToInbox(
            fresh.map { item ->
                com.eventradar.data.InboxEntry(
                    key = "upcoming|" + key(item),
                    title = "Earnings coming: ${item.event.symbol}",
                    text = "${item.event.symbol} ${whenText(item)}" +
                        (item.stats?.let { " · typical move ±%.1f%%".format(it.avgMovePct) } ?: ""),
                    timeMillis = System.currentTimeMillis(),
                )
            }
        )
        if (!canNotify(context)) {
            store.notifiedKeys = already + fresh.map(::key)
            return
        }

        val lines = fresh.map { item ->
            val move = item.stats?.let { " · typical ±%.1f%%".format(it.avgMovePct) } ?: ""
            "${item.event.symbol} ${whenText(item)}$move"
        }
        val title = if (fresh.size == 1) "Earnings coming: ${fresh[0].event.symbol}"
        else "${fresh.size} earnings events coming up"

        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val style = NotificationCompat.InboxStyle().also { s -> lines.forEach { s.addLine(it) } }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle(title)
            .setContentText(lines.first())
            .setStyle(style)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()

        @Suppress("MissingPermission") // checked in canNotify()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)

        // Keep the de-dup set small: only keys for events still upcoming.
        val live = items.map(::key).toSet()
        store.notifiedKeys = (already + fresh.map(::key)).filter { it in live }.toSet()
    }

    private fun key(item: RadarItem) = "${item.event.symbol}|${item.event.date}|${item.daysUntil}"

    private fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
}
