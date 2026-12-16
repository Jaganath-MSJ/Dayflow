package com.dinam.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.dinam.app.data.*
import com.dinam.app.notify.runReminders
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import com.dinam.app.notify.schedule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Reminder re-timing (#6), weekday tasks (#9), task completion history (#10), midnight roll-over job (#7). */
@RunWith(AndroidJUnit4::class)
class Batch2Test {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dao get() = Repo.dao
    private fun task(id: String, time: String? = null, date: String? = null, repeat: Repeat = Repeat.None, done: Boolean = false) =
        Task(id, "Task $id", TaskKind.Note, date, time, null, repeat, true, done, null, nowMs(), 0)

    @Before fun reset() = runBlocking { Repo.init(ctx); Repo.resetAll(); dao.wipeNotified() }

    // ---- #6 ----
    @Test fun movingTaskTimeAfterItsReminderRemindsAgain() = runBlocking {
        dao.putTask(task("t1", time = "11:00"))   // a time before 4 am is tonight's (TC-REM-044)
        runReminders(ctx, LocalDateTime.of(appToday(), LocalTime.NOON))
        assertTrue(dao.notified().any { it.key == "t:t1:${today()}:11:00" })
        dao.putTask(dao.task("t1")!!.copy(time = "11:01"))   // user edits the time
        runReminders(ctx, LocalDateTime.of(appToday(), LocalTime.NOON))
        assertTrue("fires again for the new time", dao.notified().any { it.key == "t:t1:${today()}:11:01" })
    }

    @Test fun movingHabitTimeAfterItsReminderRemindsAgain() = runBlocking {
        dao.putHabit(Habit("h1", "Stretch", "✨", "#FFB347", HabitType.Tick, 1, "", "0|1|2|3|4|5|6", "11:00", true, 1))
        runReminders(ctx, LocalDateTime.of(appToday(), LocalTime.NOON))
        assertTrue(dao.notified().any { it.key == "h:h1:${today()}:11:00" })
        dao.putHabit(dao.habit("h1")!!.copy(time = "11:02"))
        runReminders(ctx, LocalDateTime.of(appToday(), LocalTime.NOON))
        assertTrue(dao.notified().any { it.key == "h:h1:${today()}:11:02" })
    }

    // ---- #9 ----
    @Test fun weekdaysTaskWithoutDateIsNotDueOnWeekends() {
        val x = task("w", repeat = Repeat.Weekdays)
        assertFalse("Saturday", TaskRepo.dueOn(x, "2026-11-21", 6)); assertFalse("Sunday", TaskRepo.dueOn(x, "2026-11-22", 0))
        assertTrue("Wednesday", TaskRepo.dueOn(x, "2026-11-18", 3))
        assertTrue("daily task is due on Saturday", TaskRepo.dueOn(task("d", repeat = Repeat.Daily), "2026-11-21", 6))
        assertTrue("one-off undated task: any day", TaskRepo.dueOn(task("n"), "2026-11-22", 0))
        assertTrue(TaskRepo.dueOn(task("dt", date = "2026-11-21"), "2026-11-21", 6))
        assertFalse("dated task only on its date", TaskRepo.dueOn(task("dt", date = "2026-11-21"), "2026-11-22", 0))
    }

    // ---- #10 ----
    @Test fun repeatingTaskKeepsEveryDayInHistory() = runBlocking {
        val yest = msFromNow(-1)
        dao.putTask(task("c", repeat = Repeat.Daily))
        TaskRepo.markDone(dao.task("c")!!, now = yest)        // completed yesterday
        DayRepo.rollDay()                                     // today: re-opened, history kept
        assertFalse(dao.task("c")!!.done)
        TaskRepo.toggleTask("c")                               // completed again today
        val days = dao.taskDoneOnce().filter { it.taskId == "c" }.map { it.date }.toSet()
        assertEquals(setOf(dayFromToday(-1), today()), days)
    }

    @Test fun undoRemovesOnlyThatDay() = runBlocking {
        dao.putTask(task("c", repeat = Repeat.Daily))
        TaskRepo.markDone(dao.task("c")!!, now = msFromNow(-1)); DayRepo.rollDay()
        TaskRepo.toggleTask("c"); TaskRepo.toggleTask("c")         // done today, then undone
        assertEquals(listOf(dayFromToday(-1)), dao.taskDoneOnce().map { it.date })
    }

    @Test fun deletedTaskStillCountsInStats() = runBlocking {
        dao.putTask(task("x")); TaskRepo.completeTask("x")
        dao.delTask("x"); dao.delItemsOf("x")
        assertEquals(1, dao.taskDoneOnce().size)
        assertEquals("found by day too (DB v8 index)", listOf("x"), dao.taskDoneOn(today()).map { it.taskId })
    }

    // ---- #7 ----
    @Test fun midnightRefreshIsQueued() = runBlocking {
        schedule(ctx)
        val infos = WorkManager.getInstance(ctx).getWorkInfosForUniqueWork("dinam-midnight").get()
        assertTrue(infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING })
    }
}
