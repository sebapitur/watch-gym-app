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
import com.sebastianpitur.wearresttimer.MainActivity
import com.sebastianpitur.wearresttimer.R
import com.sebastianpitur.wearresttimer.data.TimerState
import com.sebastianpitur.wearresttimer.data.shownSets
import java.util.Locale

/**
 * Phone only: a silent, ongoing notification that mirrors the timer, also on the
 * lock screen. It exists only while the timer is running or paused. While running it uses the system chronometer to count down to the
 * stored end time, so nothing in the app has to tick to keep it current.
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
        if (!isPhone(context)) return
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
        if (!running && !paused) {
            // Idle (or a finish the receiver is about to count): no notification.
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

        val status = if (running) "Resting" else "Paused"
        val pausedText = formatTime(state.remainingSecAtPause ?: 0)
        // The chronometer runs on the elapsed-realtime clock: map the wall-clock end.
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

        builder
            // Plain title/text stay as the fallback (e.g. accessibility, bridged devices).
            .setContentTitle(if (running) status else "$status · $pausedText")
            .setShowWhen(false)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(timerViews(R.layout.notification_timer))
            .setCustomBigContentView(timerViews(R.layout.notification_timer_big))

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
