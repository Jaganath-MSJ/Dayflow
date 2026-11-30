package com.dayflow.app.data

import android.content.Context
import com.dayflow.app.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar

/** Tasks (Plan): completion with history, which day a task is due, checklist items, tomorrow's plan. */
object TaskRepo {
    private val dao get() = Repo.dao

    val tasks get() = dao.tasks()
    val items get() = dao.items()
    val taskDone get() = dao.taskDone()

    suspend fun completeTask(id: String) {
        val t = dao.task(id) ?: return
        if (!t.done) { markDone(t); Repo.touch() }
    }
    suspend fun toggleTask(id: String) {
        val t = dao.task(id) ?: return
        if (t.done) markOpen(t) else markDone(t); Repo.touch()
    }
    /** Every task completion goes through here so the day is also recorded in `task_done` (history for Stats). */
    suspend fun markDone(t: Task, now: Long = nowMs()) {
        dao.putTask(t.copy(done = true, doneAt = now)); dao.putTaskDone(TaskDone(t.id, dstr(calOfMs(now)), now))
        Repo.clearReminders("t:${t.id}:")
    }
    /** Un-completing removes only the completion being undone (its day); earlier days stay in the history. */
    suspend fun markOpen(t: Task) {
        t.doneAt?.let { dao.delTaskDone(t.id, dstr(calOfMs(it))) }
        dao.putTask(t.copy(done = false, doneAt = null))
    }
    /**
     * Is [x] meant for [day] (dow = 0 Sun … 6 Sat)? A dated task belongs to its date. An undated task is "any
     * day" — except a weekdays task, which isn't due on Saturday/Sunday. Shared by reminders, the Today screen,
     * the Today widget and the stats so they all agree.
     */
    fun dueOn(x: Task, day: String, dow: Int): Boolean =
        if (x.date != null) x.date == day else !(x.repeat == Repeat.Weekdays && dow !in 1..5)
    fun dueToday(x: Task) = dueOn(x, today(), dow(Calendar.getInstance()))
    /** Listed on the Today screen / Today widget: open and due today, or overdue (dated before today). */
    fun onToday(x: Task, day: String, dow: Int) = !x.done && (dueOn(x, day, dow) || (x.date != null && x.date < day))
    suspend fun toggleItem(id: String) {
        val i = dao.itemsOnce().find { it.id == id } ?: return
        dao.putItem(i.copy(done = !i.done)); Repo.touch()
    }
    suspend fun saveTomorrowPlan(lines: List<String>) {
        val tm = dstr(addDays(1)); var order = (dao.tasksOnce().maxOfOrNull { it.sortOrder } ?: 0) + 1
        lines.map { it.trim() }.filter { it.isNotEmpty() }.forEach {
            dao.putTask(Task(uid(), it, TaskKind.Note, tm, null, null, Repeat.None, false, false, null, nowMs(), order++))
        }
        Repo.touch()
    }
}
