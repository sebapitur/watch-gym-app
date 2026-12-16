package com.sebastianpitur.wearresttimer.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.sebastianpitur.wearresttimer.data.TimerStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class RestAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_FINISH) return

        // DataStore write must not run on the broadcast main thread, otherwise
        // AlarmManager treats the receiver as unresponsive (ANR / process kill).
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val scheduledEnd = intent.getLongExtra(EXTRA_END_TIME_MILLIS, -1L).takeIf { it > 0L }

        receiverScope.launch {
            try {
                val store = TimerStore(appContext)
                val shouldFinish = store.finishIfActive(scheduledEnd)
                if (shouldFinish) {
                    vibrate(appContext)
                }
            } finally {
                // Always release the broadcast even if persistence or vibration fails.
                pendingResult.finish()
            }
        }
    }

    private fun vibrate(context: Context) {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            manager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }

        val effect = VibrationEffect.createOneShot(250, VibrationEffect.DEFAULT_AMPLITUDE)
        vibrator.vibrate(effect)
    }

    companion object {
        const val ACTION_FINISH = "com.sebastianpitur.wearresttimer.action.FINISH_REST"
        const val EXTRA_END_TIME_MILLIS = "extra_end_time_millis"
        private const val REQUEST_CODE = 1001

        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
