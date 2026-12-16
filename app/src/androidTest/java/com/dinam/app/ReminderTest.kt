package com.dinam.app

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.dinam.app.data.*
import com.dinam.app.notify.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Phase 4: one scheduler with stable keys, buttons on their own day, quiet hours, water from the last glass, summaries. */
@RunWith(AndroidJUnit4::class)
class ReminderTest {
    @get:Rule val perm: TestRule = if (android.os.Build.VERSION.SDK_INT >= 33)
        GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else TestRule { base, _ -> base }
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dao get() = Repo.dao
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)
    private val d = today()
    private fun at(h: Int, m: Int = 0) = LocalDateTime.of(appToday(), LocalTime.of(h, m))
    private fun keys() = runBlocking { dao.notified().map { it.key }.toSet() }

    @Before fun reset() = runBlocking { Repo.init(ctx); Repo.resetAll(); Repo.settle(); dao.wipeNotified(); nm.cancelAll() }

    @Test fun aReminderFiresOnce() = runBlocking {
        dao.putHabit(Habit("h1", "Stretch", "✨", "#fff", HabitType.Tick, 1, "", ALL_DAYS, "10:00", true, 1))
        runReminders(ctx, at(10, 5)); runReminders(ctx, at(10, 20))
        assertEquals(1, dao.notified().count { it.key == "h:h1:$d:10:00" })
    }

    /** A habit reminder whose moment has long passed isn't sent (set up in the evening: no 6:45 am reminders). */
    @Test fun aHabitReminderIsNotSentHoursLate() = runBlocking {
        dao.putHabit(Habit("h1", "Meditate", "🧘", "#fff", HabitType.Tick, 1, "", ALL_DAYS, "06:45", true, 1))
        runReminders(ctx, at(18, 0))
        assertTrue("11 hours late: not sent", keys().none { it.startsWith("h:h1") })
        runReminders(ctx, at(9, 30))   // within HABIT_LATE_BY (3 h) of 6:45
        assertTrue("2¾ hours late: still sent", keys().contains("h:h1:$d:06:45"))
    }

    @Test fun notBeforeItsTime() = runBlocking {
        dao.putHabit(Habit("h1", "Stretch", "✨", "#fff", HabitType.Tick, 1, "", ALL_DAYS, "10:00", true, 1))
        runReminders(ctx, at(9, 59))
        assertTrue(keys().none { it.startsWith("h:h1") })
    }

    /** ISS-39: a glass at 10:50 moves the next reminder to 12:50, not the old 11:00/12:00 timetable. */
    @Test fun waterCountsFromTheLastGlass() = runBlocking {
        SettingsRepo.store.waterInterval(120); SettingsRepo.store.lastGlass(d, 10 * 60 + 50)
        runReminders(ctx, at(12, 40))
        assertTrue("nothing due yet", keys().none { it.startsWith("w:") })
        runReminders(ctx, at(12, 51))
        assertTrue(keys().contains("w:$d:770"))
    }

    /** ISS-40: the text says what has been drunk. */
    @Test fun waterTextShowsAmountDrunk() = runBlocking {
        WaterRepo.addMl(1000); SettingsRepo.store.lastGlass(d, 8 * 60)
        val n = planDay(ctx, at(10, 1)).first { it.kind == Kind.Water }
        assertTrue(n.body, n.body.startsWith("1 L of 2 L so far today"))
    }

    @Test fun noWaterReminderOnceTheGoalIsMet() = runBlocking {
        WaterRepo.addMl(DEFAULT_WATER_GOAL_ML)
        assertTrue(planDay(ctx, at(15)).none { it.kind == Kind.Water })
    }

    /** An old button acts on its own day and never marks today. */
    @Test fun anOldHabitButtonMarksItsOwnDay() = runBlocking {
        dao.putHabit(Habit("h1", "Stretch", "✨", "#fff", HabitType.Tick, 1, "", ALL_DAYS, "10:00", true, 1))
        val yesterday = appToday().minusDays(1).toString()
        handleAction(ctx, A.HABIT, "h:h1:$yesterday:10:00", yesterday, "h1")
        assertEquals(1, HabitRepo.logVal(yesterday, "h1")); assertEquals(0, HabitRepo.logVal(d, "h1"))
    }

    @Test fun anOldWaterButtonDoesNothing() = runBlocking {
        val yesterday = appToday().minusDays(1).toString()
        handleAction(ctx, A.WATER, "w:$yesterday:600", yesterday, WATER_ID)
        assertEquals(0, WaterRepo.ml()); assertEquals(0, HabitRepo.logVal(yesterday, WATER_ID))
    }

    @Test fun quietWhileSleepingExceptMedicineThatRingsThrough() = runBlocking {
        SettingsRepo.store.sleeping(true, nowMs())
        dao.putHabit(Habit("h1", "Stretch", "✨", "#fff", HabitType.Tick, 1, "", ALL_DAYS, "10:00", true, 1))
        MedicineRepo.save(Medicine("m1", "BP", "5 mg", 10, overrideQuiet = true, enabled = true, createdAt = 0), listOf("10:00"))
        MedicineRepo.save(Medicine("m2", "Vit", "", 10, overrideQuiet = false, enabled = true, createdAt = 0), listOf("10:00"))
        runReminders(ctx, at(10, 5))
        val k = keys()
        assertTrue(k.contains(MedicineRepo.medNotifKey("m1", d, "10:00")))
        assertFalse(k.contains(MedicineRepo.medNotifKey("m2", d, "10:00")))
        assertTrue(k.none { it.startsWith("h:") })
    }

    @Test fun profileNightIsQuietWithoutRoutines() = runBlocking {
        dao.putHabit(Habit("h1", "Late", "✨", "#fff", HabitType.Tick, 1, "", ALL_DAYS, "23:30", true, 1))
        runReminders(ctx, at(23, 35))   // Profile sleep time is 23:00
        assertTrue(keys().none { it.startsWith("h:") })
    }

    @Test fun routineReminderAndNotToday() = runBlocking {
        runReminders(ctx, at(9, 5))
        assertTrue(keys().contains("r:m-office:$d:09:00") || appToday().dayOfWeek.value >= 6)
        handleAction(ctx, A.NOT_TODAY, "r:m-office:$d:09:00", d, "m-office")
        assertTrue(dao.skipsOnce().any { it.momentId == "m-office" && it.date == d })
        assertTrue(planDay(ctx, at(9, 6)).none { it.ref == "m-office" })
    }

    @Test fun beforeBedOnlyWithHabitsLeftAndItReplacesTheWrapUp() = runBlocking {
        dao.putHabit(Habit("h1", "Read", "📖", "#fff", HabitType.Tick, 1, "", ALL_DAYS, null, false, 1))
        runReminders(ctx, at(22, 35))   // wrap-up at 22:00, before bed at 22:30 (sleep 23:00)
        val k = keys()
        assertTrue(k.contains("bed:$d"))
        // the wrap-up is recorded as done for the day (so it can't come back, TC-REM-074) but not posted: Before bed wins
        assertTrue("Before bed wins", eventually { nm.activeNotifications.firstOrNull { it.id == SUMMARY_NOTIF_ID }
            ?.notification?.extras?.getString("android.title") == ctx.getString(R.string.n_bed_title) })
        assertTrue("one summary notification", eventually { nm.activeNotifications.count { it.id == SUMMARY_NOTIF_ID } == 1 })
        HabitRepo.tickHabit("h1")
        assertTrue("gone once the last habit is ticked", eventually { nm.activeNotifications.none { it.id == SUMMARY_NOTIF_ID } })
    }

    @Test fun noBeforeBedOnceGoingToSleepStarted() = runBlocking {
        dao.putHabit(Habit("h1", "Read", "📖", "#fff", HabitType.Tick, 1, "", ALL_DAYS, null, false, 1))
        RoutineRepo.startRoutine("m-sleep")
        assertTrue(planDay(ctx, at(22, 35)).none { it.kind == Kind.BeforeBed })
    }

    @Test fun morningBriefingAtWakeTime() = runBlocking {
        runReminders(ctx, at(6, 31))
        assertTrue(keys().contains("brief:$d"))
        runReminders(ctx, at(13, 0))
        assertEquals(1, dao.notified().count { it.key == "brief:$d" })
    }

    @Test fun runningRoutineShowsOngoingAndGoesWhenFinished() = runBlocking {
        RoutineRepo.startRoutine("m-office"); Repo.settle()       // the ongoing notification comes with the background refresh
        assertTrue(eventually { nm.activeNotifications.any { it.id == RUNNING_NOTIF_ID } })
        val a = dao.activeOnce()!!; val first = dao.stepsOnce().filter { it.momentId == "m-office" }.minBy { it.sortOrder }
        handleAction(ctx, A.RUN_DONE, "run:${a.startedAt}", d, first.id)
        assertTrue(first.id in uncsv(dao.activeOnce()!!.checked))
        RoutineRepo.finishRoutine(); Repo.settle()
        assertTrue(eventually { nm.activeNotifications.none { it.id == RUNNING_NOTIF_ID } })
    }

    /** The running routine must show on the lock screen: low importance counts as silent, hidden there on Pixels. */
    @Test fun runningRoutineChannelIsNotSilent() {
        Notifier.init(ctx)
        val ch = nm.getNotificationChannel(CH_RUNNING)!!
        assertTrue("importance ${ch.importance}", ch.importance >= NotificationManager.IMPORTANCE_DEFAULT)
        assertNull("no sound", ch.sound); assertFalse("no vibration", ch.shouldVibrate())
        assertNull("old channel gone", nm.getNotificationChannel("running"))
    }

    @Test fun taskTomorrowMovesAOneOffTask() = runBlocking {
        dao.putTask(Task("t1", "Call bank", TaskKind.Note, d, "10:00", null, Repeat.None, true, false, null, nowMs(), 0))
        handleAction(ctx, A.TASK_TOMORROW, "t:t1:$d:10:00", d, "t1")
        assertEquals(appToday().plusDays(1).toString(), dao.task("t1")!!.date)
    }
}
