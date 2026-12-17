package com.sebastianpitur.wearresttimer.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.sebastianpitur.wearresttimer.MainActivity
import com.sebastianpitur.wearresttimer.R
import com.sebastianpitur.wearresttimer.data.TimerState
import com.sebastianpitur.wearresttimer.data.shownSets
import java.util.Locale

/**
 * A silent, ongoing notification that mirrors the timer. While running, the system
 * counts down to the stored end time, so nothing in the app has to tick to keep it current.
 * - Phone: shown, also on the lock screen, only while the timer is running or paused.
 * - Watch: shown for the whole workout session (see [TimerState.sessionEndMillis]), with an
 *   Ongoing Activity attached. That stops Wear OS from going back to the watch face after
 *   the screen times out, and puts a shortcut to the app on the watch face.
 *
 * It is re-posted on every store change (ViewModel collector) and after a finish
 * in the alarm receiver, so it is right even when the app process is gone.
 */
object TimerNotification {

    // v2: default importance. The first (low) channel was filed as "Silent",
    // which many phones hide from the lock screen.
    private const val CHANNEL_ID = "rest_timer_status_v2"
    private const val OLD_CHANNEL_ID = "rest_timer_status"
    private const val NOTIFICATION_ID = 1

    fun isPhone(context: Context): Boolean =
        !context.packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)

    fun update(context: Context, state: TimerState) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val endTime = state.endTimeMillis
        val now = System.currentTimeMillis()
        val running = endTime != null && endTime > now
        val paused = state.remainingSecAtPause != null
        val isPhone = isPhone(context)
        val show = if (isPhone) running || paused else state.isSessionActive(now)
        if (!show) {
            // Phone: idle (or a finish the receiver is about to handle). Watch: no workout.
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
            return
        }
        ensureChannel(context)

        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setContentText("Sets: ${shownSets(state.counter)}")

        val status = when {
            running -> "Resting"
            paused -> "Paused"
            else -> "Ready"
        }
        val pausedText = formatTime(state.remainingSecAtPause ?: 0)
        // Plain title/text: all the watch shows, and the phone's fallback (e.g.
        // accessibility, bridged devices).
        builder.setContentTitle(if (paused) "$status · $pausedText" else status)
        // The countdowns run on the elapsed-realtime clock: map the wall-clock end.
        val chronoBase = SystemClock.elapsedRealtime() + ((endTime ?: now) - now)
        fun timerViews(layout: Int) = RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.status, status)
            setTextViewText(R.id.sets, "Sets: ${shownSets(state.counter)}")
            if (running) {
                setViewVisibility(R.id.countdown, View.VISIBLE)
                setViewVisibility(R.id.paused_time, View.GONE)
                setChronometer(R.id.countdown, chronoBase, null, true)
                setChronometerCountDown(R.id.countdown, true)
            } else {
                setViewVisibility(R.id.countdown, View.GONE)
                setViewVisibility(R.id.paused_time, View.VISIBLE)
                setTextViewText(R.id.paused_time, pausedText)
            }
        }

        builder.setShowWhen(false)
        if (isPhone) {
            builder
                .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setCustomContentView(timerViews(R.layout.notification_timer))
                .setCustomBigContentView(timerViews(R.layout.notification_timer_big))
        } else {
            // Ends a forgotten session: the system removes the notification, and with it
            // the Ongoing Activity. Every timer activity re-posts it with a new timeout.
            state.sessionEndMillis()?.let { builder.setTimeoutAfter(it - now) }
            val part = when {
                running -> Status.TimerPart(chronoBase)
                paused -> Status.TextPart("$status $pausedText")
                else -> Status.TextPart("Sets: ${shownSets(state.counter)}")
            }
            // Adds its data to the builder, so it has to come before build().
            OngoingActivity.Builder(context, NOTIFICATION_ID, builder)
                .setStaticIcon(R.drawable.ic_stat_timer)
                .setTouchIntent(openApp)
                .setStatus(Status.Builder().addPart("status", part).build())
                .build()
                .apply(context)
        }

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
        } catch (_: SecurityException) {
            // Permission revoked between the check and the post; nothing to show.
        }
    }

    private fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.deleteNotificationChannel(OLD_CHANNEL_ID)
        // Default importance so it is listed with normal notifications and shown on
        // the lock screen, but the channel itself never makes a sound or vibrates
        // (the bell and the buzz come from the alarm receiver).
        val channel = NotificationChannel(CHANNEL_ID, "Rest timer", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Shows the rest timer, also on the lock screen"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    /** MM:SS, the same format the running Chronometer shows. */
    private fun formatTime(totalSeconds: Int): String {
        val clamped = totalSeconds.coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", clamped / 60, clamped % 60)
    }
}
