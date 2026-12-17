package com.sebastianpitur.wearresttimer.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.sebastianpitur.wearresttimer.R
import kotlinx.coroutines.CompletableDeferred

/** The phone's ~2 s finish bell (res/raw/bell.wav). The watch only vibrates. */
object Bell {

    private var previewPlayer: MediaPlayer? = null

    /** Rings for a finished rest; only [RestAlarmReceiver] calls this. Completes when done. */
    fun ring(context: Context, volumePercent: Int): CompletableDeferred<Unit>? {
        val done = CompletableDeferred<Unit>()
        play(context, volumePercent) { done.complete(Unit) } ?: return null
        return done
    }

    /** Lets the user hear a newly picked volume. Cuts off the previous preview. Main thread only. */
    fun preview(context: Context, volumePercent: Int) {
        previewPlayer?.release()
        previewPlayer = play(context, volumePercent) { previewPlayer = null }
    }

    /**
     * Plays on the alarm stream, so it is heard with the ringer on silent, like any alarm
     * clock. [volumePercent] is relative to the phone's own alarm volume.
     */
    private fun play(context: Context, volumePercent: Int, onDone: () -> Unit): MediaPlayer? {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val player = MediaPlayer.create(context, R.raw.bell, attributes, 0) ?: return null
        val volume = volumePercent / 100f
        player.setVolume(volume, volume)
        player.setOnCompletionListener {
            it.release()
            onDone()
        }
        player.setOnErrorListener { mp, _, _ ->
            mp.release()
            onDone()
            true
        }
        player.start()
        return player
    }
}
