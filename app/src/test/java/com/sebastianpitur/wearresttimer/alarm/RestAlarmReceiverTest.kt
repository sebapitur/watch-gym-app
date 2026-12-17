package com.sebastianpitur.wearresttimer.alarm

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import android.os.VibratorManager
import androidx.test.core.app.ApplicationProvider
import com.sebastianpitur.wearresttimer.data.TimerStore
import com.sebastianpitur.wearresttimer.data.resetForTest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowMediaPlayer

/** What a finished rest sounds and feels like, on the phone and on the watch. */
@RunWith(RobolectricTestRunner::class)
class RestAlarmReceiverTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val store = TimerStore(app)
    private val bells = mutableListOf<ShadowMediaPlayer>()

    @Before
    fun setUp() = runBlocking {
        store.resetForTest()
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(BELL_MS, 0) }
        ShadowMediaPlayer.setCreateListener { _, shadow -> bells += shadow }
    }

    @After
    fun tearDown() = ShadowMediaPlayer.resetStaticState()

    @Test
    fun phone_ringsAtTheDefaultVolume() {
        finishARest(isWatch = false)
        assertTrue(vibrated())
        assertEquals(0.4f, bells.single().leftVolume, 0.001f)
    }

    @Test
    fun phone_ringsAtThePickedVolume() {
        runBlocking { store.setBellVolume(80) }
        finishARest(isWatch = false)
        assertTrue(vibrated())
        assertEquals(0.8f, bells.single().leftVolume, 0.001f)
        assertEquals(0.8f, bells.single().rightVolume, 0.001f)
    }

    @Test
    fun phone_vibrateOnly_vibratesWithoutTheBell() {
        runBlocking { store.setVibrateOnly(true) }
        finishARest(isWatch = false)
        assertTrue(vibrated())
        assertEquals(0, bells.size)
    }

    @Test
    fun watch_neverRings() {
        finishARest(isWatch = true)
        assertTrue(vibrated())
        assertEquals(0, bells.size)
    }

    /** Fires the finish alarm and waits until the set is counted, which comes after the bell starts. */
    private fun finishARest(isWatch: Boolean) {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_WATCH, isWatch)
        val end = System.currentTimeMillis()
        runBlocking { store.start(end) }
        app.sendBroadcast(
            Intent(app, RestAlarmReceiver::class.java)
                .setAction(RestAlarmReceiver.ACTION_FINISH)
                .putExtra(RestAlarmReceiver.EXTRA_END_TIME_MILLIS, end),
        )
        val deadline = System.currentTimeMillis() + 5_000
        while (runBlocking { store.current() }.counter != 1) {
            assertTrue("The set was not counted", System.currentTimeMillis() < deadline)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    private fun vibrated(): Boolean {
        val manager = app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
        return shadowOf(manager.defaultVibrator).isVibrating
    }

    private companion object {
        const val BELL_MS = 2_000
    }
}
