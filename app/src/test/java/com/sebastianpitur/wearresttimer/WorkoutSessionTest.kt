package com.sebastianpitur.wearresttimer

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.service.notification.StatusBarNotification
import androidx.test.core.app.ApplicationProvider
import androidx.wear.ongoing.OngoingActivity
import com.sebastianpitur.wearresttimer.data.TimerState
import com.sebastianpitur.wearresttimer.data.TimerStore
import com.sebastianpitur.wearresttimer.data.resetForTest
import com.sebastianpitur.wearresttimer.notification.TimerNotification
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The workout session, and the Ongoing Activity that keeps the watch app open during it. */
@RunWith(RobolectricTestRunner::class)
class WorkoutSessionTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val store = TimerStore(app)

    @Before
    fun setUp() = runBlocking { store.resetForTest() }

    @Test
    fun session_startsWithTheFirstRest() = runBlocking {
        assertNull(store.current().sessionEndMillis())

        store.start(now() + 60_000)
        assertTrue(store.current().isSessionActive(now()))
    }

    @Test
    fun session_continuesAfterFinish_datedAtTheDeadline() = runBlocking {
        val deadline = now() - 5_000
        store.start(deadline)
        assertTrue(store.finishIfActive(deadline))

        val state = store.current()
        assertEquals(deadline, state.lastActivityMillis)
        assertTrue(state.isSessionActive(now()))
    }

    @Test
    fun session_isOver_whenALongPastFinishIsHandledLate() = runBlocking {
        val yesterday = now() - 24 * 3_600_000L
        store.start(yesterday)
        store.finishIfActive(yesterday)
        assertFalse(store.current().isSessionActive(now()))
    }

    @Test
    fun counterReset_endsTheSession_onlyWhenIdle() = runBlocking {
        store.start(now() + 60_000)
        store.resetCounter()
        assertTrue("running", store.current().isSessionActive(now()))

        store.pause(30)
        store.resetCounter()
        assertTrue("paused", store.current().isSessionActive(now()))

        store.selectDuration(60)
        assertTrue("idle, before the reset", store.current().isSessionActive(now()))
        store.resetCounter()
        assertNull("idle, after the reset", store.current().sessionEndMillis())
    }

    @Test
    fun reset_endsTheSession_whateverTheTimerIsDoing() = runBlocking {
        store.start(now() + 60_000)
        store.reset()
        assertNull("running", store.current().sessionEndMillis())

        store.pause(30)
        store.reset()
        assertNull("paused", store.current().sessionEndMillis())

        val finished = now() - 1_000
        store.start(finished)
        store.finishIfActive(finished)
        store.reset()
        assertNull("between rests", store.current().sessionEndMillis())
    }

    @Test
    fun session_expires15MinutesAfterTheLastActivity() {
        val idle = TimerState(lastActivityMillis = T)
        assertTrue(idle.isSessionActive(T + TimerStore.SESSION_IDLE_MS - 1))
        assertFalse(idle.isSessionActive(T + TimerStore.SESSION_IDLE_MS))

        // While resting the limit counts from the end of the rest, however long it is.
        val running = TimerState(endTimeMillis = T + 3_600_000, lastActivityMillis = T)
        assertTrue(running.isSessionActive(T + 3_600_000))
    }

    @Test
    fun watch_hasAnOngoingActivity_untilTheSessionEnds() {
        setUpDevice(isWatch = true)
        val states = mapOf(
            "resting" to TimerState(endTimeMillis = now() + 60_000, lastActivityMillis = now()),
            "paused" to TimerState(remainingSecAtPause = 30, lastActivityMillis = now()),
            "between rests" to TimerState(counter = 2, lastActivityMillis = now()),
        )
        states.forEach { (name, state) ->
            TimerNotification.update(app, state)
            assertEquals(name, 1, posted().size)
            assertNotNull(name, OngoingActivity.recoverOngoingActivity(app))
            // Removed by the system if the workout is forgotten.
            val timeout = posted().single().notification.timeoutAfter
            assertTrue("$name: timeout $timeout", timeout in 1..TimerStore.SESSION_IDLE_MS + 60_000)

            val expired = TimerState(counter = 2, lastActivityMillis = now() - TimerStore.SESSION_IDLE_MS)
            TimerNotification.update(app, expired)
            assertEquals("$name, expired", 0, posted().size)
        }
    }

    @Test
    fun phone_hasNoNotificationBetweenRests() {
        setUpDevice(isWatch = false)
        TimerNotification.update(app, TimerState(remainingSecAtPause = 30, lastActivityMillis = now()))
        assertEquals("paused", 1, posted().size)
        assertNull("no Ongoing Activity on phones", OngoingActivity.recoverOngoingActivity(app))
        assertEquals("stays until Reset, however long", 0, posted().single().notification.timeoutAfter)

        TimerNotification.update(app, TimerState(counter = 2, lastActivityMillis = now()))
        assertEquals("between rests", 0, posted().size)
    }

    private fun setUpDevice(isWatch: Boolean) {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_WATCH, isWatch)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun now() = System.currentTimeMillis()

    private fun posted(): List<StatusBarNotification> =
        app.getSystemService(NotificationManager::class.java).activeNotifications.toList()

    private companion object {
        const val T = 1_700_000_000_000L
    }
}
