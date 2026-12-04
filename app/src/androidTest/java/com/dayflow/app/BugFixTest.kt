package com.dayflow.app

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.dayflow.app.data.*
import com.dayflow.app.notify.SUMMARY_NOTIF_ID
import com.dayflow.app.notify.runReminders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** The bugs fixed before release (docs/CODE_REVIEW.md B1–B9). */
@RunWith(AndroidJUnit4::class)
class BugFixTest {
    @get:Rule val perm: TestRule = if (android.os.Build.VERSION.SDK_INT >= 33)
        GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS) else TestRule { base, _ -> base }
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dao get() = Repo.dao
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)

    /** Sets the app clock to [time] on the real calendar's today. */
    private fun at(time: LocalTime) { val ms = LocalDate.now().atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(); AppClock.now = { ms } }

    @Before fun reset() = runBlocking { Repo.init(ctx); Repo.resetAll(); Repo.settle(); dao.wipeNotified(); nm.cancelAll() }
    @After fun realClock() { AppClock.now = { System.currentTimeMillis() } }

    // ── B1: between midnight and 4 am everything is on the app day (the evening before) ──
    @Test fun at1amATickAndWaterCountOnTheDayTodayShows() = runBlocking {
        at(LocalTime.of(1, 0))
        val appDay = routineDay(); assertEquals("1 am is still the evening before", LocalDate.now().minusDays(1).toString(), appDay)
        dao.putHabit(Habit("walk", "Walk", "🚶", "#fff", HabitType.Tick, 1, "", ALL_DAYS, null, false, 1))
        HabitRepo.tickHabit("walk")
        assertEquals(1, HabitRepo.logVal(appDay, "walk")); assertEquals(0, HabitRepo.logVal(today(), "walk"))
        WaterRepo.addMl(250)
        assertEquals(250, WaterRepo.ml(appDay)); assertEquals(250, WaterRepo.ml())
    }

    @Test fun at1amATaskFinishesOnTheAppDayAndTomorrowIsTheNextAppDay() = runBlocking {
        at(LocalTime.of(1, 0)); val appDay = routineDay()
        dao.putTask(Task("t1", "Pay rent", TaskKind.Note, appDay, null, null, Repeat.None, false, false, null, nowMs(), 0))
        TaskRepo.toggleTask("t1")
        assertEquals(listOf(appDay), dao.taskDoneOnce().map { it.date })
        assertTrue(doneBy(dao.task("t1")!!, appDay))
        dao.putTask(Task("t2", "Call", TaskKind.Note, appDay, null, null, Repeat.None, false, false, null, nowMs(), 1))
        TaskRepo.moveToTomorrow("t2")
        assertEquals("tomorrow = today's calendar date at 1 am", LocalDate.parse(appDay).plusDays(1).toString(), dao.task("t2")!!.date)
    }

    @Test fun aDailyTaskReopensWhenTheAppDayEndsNotAtMidnight() = runBlocking {
        at(LocalTime.of(22, 0)); val evening = routineDay()
        dao.putTask(Task("d", "Floss", TaskKind.Note, evening, null, null, Repeat.Daily, false, false, null, nowMs(), 0))
        TaskRepo.toggleTask("d")
        AppClock.now = { LocalDate.parse(evening).plusDays(1).atTime(1, 1).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
        DayRepo.rollDay()
        assertTrue("still done at 1 am: Today still shows that evening", dao.task("d")!!.done)
        AppClock.now = { LocalDate.parse(evening).plusDays(1).atTime(4, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
        DayRepo.rollDay()
        assertFalse("re-opened after 4 am", dao.task("d")!!.done)
    }

    // ── B2: the daily roll doesn't add plan history ──
    @Test fun rollingARepeatingTaskAddsNoPlanHistory() = runBlocking {
        SettingsRepo.store.historyFrom("2000-01-01")
        val y = LocalDate.parse(routineDay()).minusDays(1).toString()
        dao.putTask(Task("d", "Floss", TaskKind.Note, y, null, null, Repeat.Daily, true, true, nowMs() - 86_400_000L, nowMs() - 2 * 86_400_000L, 0))
        DayRepo.rollDay()
        assertEquals(routineDay(), dao.task("d")!!.date)
        assertTrue("no version for a repeating task's date", dao.versionsOnce().none { it.itemId == "d" })
    }

    // ── B3, B4: medicine and settings changes re-plan at once ──
    @Test fun savingAMedicineOrAReminderSettingRefreshes() = runBlocking {
        val before = Repo.refreshCount
        MedicineRepo.save(Medicine("m1", "Vitamin D", "1", 10, false, true, nowMs()), listOf("09:00")); Repo.settle()
        assertTrue("medicine save refreshed", Repo.refreshCount > before)
        val mid = Repo.refreshCount; val changes = Repo.changes.value
        SettingsRepo.store.waterInterval(90)
        kotlinx.coroutines.withTimeout(UI_WAIT_MS) { Repo.changes.first { it > changes } }
        Repo.settle()
        assertTrue("reminder setting refreshed", Repo.refreshCount > mid)
    }

    // ── B5: Check my data keeps a deleted routine's skips ──
    @Test fun checkMyDataKeepsSkipsOfADeletedRoutine() = runBlocking {
        SettingsRepo.store.historyFrom("2000-01-01")
        val y = LocalDate.parse(routineDay()).minusDays(1).toString()
        dao.putSkip(RoutineSkip("m-office", y))
        RoutineRepo.delete("m-office")
        BackupRepo.check()
        assertTrue(dao.skipsOnce().any { it.momentId == "m-office" && it.date == y })
    }

    // ── B6: before bed goes when the last habit planned today is done ──
    @Test fun beforeBedClearsWhenTheLastPlannedHabitIsDone() = runBlocking {
        DayTypesRepo.applyPreset("office"); DayRepo.setKind(LocalDate.now(), 1, "office")
        dao.putHabit(Habit("read", "Read", "📖", "#fff", HabitType.Tick, 1, "", ALL_DAYS, null, false, 1))
        dao.putHabit(Habit("gym", "Gym", "🏋️", "#fff", HabitType.Tick, 1, "", ALL_DAYS, null, false, 2, kinds = "holiday"))   // paused today
        runReminders(ctx, LocalDateTime.of(LocalDate.now(), LocalTime.of(22, 40)))
        assertTrue("before bed posted", eventually { nm.activeNotifications.any { it.id == SUMMARY_NOTIF_ID } })
        HabitRepo.setLog(LocalDate.now().toString(), "read", 1)
        assertTrue("before bed gone: Gym is paused today", eventually { nm.activeNotifications.none { it.id == SUMMARY_NOTIF_ID } })
    }

    // ── B7: quick taps don't lose a glass ──
    @Test fun twentyQuickGlassesAllCount() = runBlocking {
        val before = WaterRepo.ml()
        (1..20).map { async(Dispatchers.Default) { WaterRepo.addMl(100) } }.awaitAll()
        assertEquals(before + 2000, WaterRepo.ml())
    }

    @Test fun finishingARoutineTwiceAtOnceRecordsOneRun() = runBlocking {
        RoutineRepo.startRoutine("m-wake")
        (1..2).map { async(Dispatchers.Default) { RoutineRepo.finishRoutine() } }.awaitAll()
        assertEquals(1, dao.runsOn(routineDay()).count { it.momentId == "m-wake" })
    }
}
