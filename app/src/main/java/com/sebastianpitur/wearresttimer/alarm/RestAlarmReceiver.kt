package com.sebastianpitur.wearresttimer.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.sebastianpitur.wearresttimer.R
import com.sebastianpitur.wearresttimer.data.TimerStore
import com.sebastianpitur.wearresttimer.notification.TimerNotification
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class RestAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_FINISH) return

        // DataStore write must not run on the broadcast main thread, otherwise
        // AlarmManager treats the receiver as unresponsive (ANR / process kill).
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val scheduledEnd = intent.getLongExtra(EXTRA_END_TIME_MILLIS, -1L).takeIf { it > 0L }

        // A fired alarm always marks the end of the current run: pause, reset and
        // preset changes cancel it, and a restart re-schedules it with the new end
        // time. So the receiver owns the haptic whether or not it is the path that
        // counts the set (the on-screen ticker usually gets there a few ms first).
        val lateMs = scheduledEnd?.let { System.currentTimeMillis() - it } ?: 0L
        val onTime = lateMs <= MAX_LATE_VIBRATE_MS
        if (onTime) {
            vibrate(appContext)
        }
        // Phones also ring a short bell; the watch keeps vibration only.
        val bell = if (onTime && TimerNotification.isPhone(appContext)) startBell(appContext) else null

        receiverScope.launch {
            try {
                val store = TimerStore(appContext)
                // Counts the set unless the on-screen ticker already did (idempotent).
                store.finishIfActive(scheduledEnd)
                TimerNotification.update(appContext, store.current())
                // Hold the broadcast until the bell is done, so the process isn't
                // frozen or killed mid-sound when the app is in the background.
                bell?.let { withTimeoutOrNull(BELL_MAX_WAIT_MS) { it.await() } }
            } finally {
                // Always release the broadcast even if persistence fails.
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_FINISH = "com.sebastianpitur.wearresttimer.action.FINISH_REST"
        const val EXTRA_END_TIME_MILLIS = "extra_end_time_millis"
        private const val REQUEST_CODE = 1001
        // A finish alarm delivered much later than its deadline (e.g. heavily
        // deferred by the system) still counts the set but does not buzz.
        private const val MAX_LATE_VIBRATE_MS = 60_000L

        private const val BELL_MAX_WAIT_MS = 4_000L
        private const val BELL_VOLUME = 0.6f

        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /**
         * Plays the ~2 s bell (res/raw/bell.wav) on the alarm stream, so it is heard
         * with the ringer on silent, like any alarm clock. Completes when done.
         */
        private fun startBell(context: Context): CompletableDeferred<Unit>? {
            val done = CompletableDeferred<Unit>()
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val player = MediaPlayer.create(context, R.raw.bell, attributes, 0) ?: return null
            player.setVolume(BELL_VOLUME, BELL_VOLUME)
            player.setOnCompletionListener {
                it.release()
                done.complete(Unit)
            }
            player.setOnErrorListener { mp, _, _ ->
                mp.release()
                done.complete(Unit)
                true
            }
            player.start()
            return done
        }

        /** Finish haptic. Only the alarm receiver vibrates; in-app finish paths just count the set. */
        private fun vibrate(context: Context) {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                manager.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }

            // Double pulse (300 on, 200 off, 300 on): stronger than a notification
            // buzz and hard to miss mid-set. -1 = play once, no repeat.
            val effect = VibrationEffect.createWaveform(longArrayOf(0, 300, 200, 300), -1)
            // ALARM usage: Android drops UNKNOWN-usage vibrations from background
            // processes (alarm receiver, screen off), and Wear OEMs may mute them too.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(
                    effect,
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
                )
            }
        }

        fun schedule(context: Context, endTimeMillis: Long) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pendingIntent = pendingIntent(context, endTimeMillis)
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else {
                true
            }

            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endTimeMillis, pendingIntent)
            } else {
                // Fallback when exact alarms are not permitted.
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endTimeMillis, pendingIntent)
            }
        }

        fun cancel(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pendingIntent = pendingIntent(context, 0L)
            alarmManager.cancel(pendingIntent)
        }

        private fun pendingIntent(context: Context, endTimeMillis: Long): PendingIntent {
            val intent = Intent(context, RestAlarmReceiver::class.java).apply {
                action = ACTION_FINISH
                putExtra(EXTRA_END_TIME_MILLIS, endTimeMillis)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
        }
    }
}
