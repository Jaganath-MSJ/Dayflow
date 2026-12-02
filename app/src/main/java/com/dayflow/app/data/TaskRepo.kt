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

    suspend fun completeTask(id: String) = Repo.tx {
        val t = dao.task(id) ?: return@tx
        if (!t.done) { markDone(t); Repo.touch() }
    }
    suspend fun toggleTask(id: String) = Repo.tx {
        val t = dao.task(id) ?: return@tx
        if (t.done) markOpen(t) else markDone(t); Repo.touch()
    }
    /** Every task completion goes through here so the day is also recorded in `task_done` (history for Stats). */
    suspend fun markDone(t: Task, now: Long = nowMs()) {
        // dated with the app day, like everything on Today (B1)
        dao.putTask(t.copy(done = true, doneAt = now)); dao.putTaskDone(TaskDone(t.id, routineDay(now), now))
        Repo.clearReminders("t:${t.id}:")
    }
    /** Un-completing removes only the completion being undone (its day); earlier days stay in the history. */
    suspend fun markOpen(t: Task) {
        t.doneAt?.let { dao.delTaskDone(t.id, routineDay(it)) }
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
    /**
     * Ticks or unticks a checklist item. A checklist is done automatically when every item is ticked, and
     * unticking an item reopens it (RELEASE_1.1.0 §6). Returns true when this tick finished the checklist.
     */
    suspend fun toggleItem(id: String): Boolean = Repo.tx {
        val i = dao.item(id) ?: return@tx false
        dao.putItem(i.copy(done = !i.done))
        val t = dao.task(i.taskId); var finished = false
        if (t != null && t.kind == TaskKind.Checklist) {
            val all = dao.itemsOf(t.id)
            if (all.isNotEmpty() && all.all { it.done } && !t.done) { markDone(t); finished = true }
            else if (all.any { !it.done } && t.done) markOpen(t)
        }
        Repo.touch(); finished
    }
    /** Saves a task and its checklist items ([items] in order). */
    suspend fun save(t: Task, items: List<TaskItem>) = Repo.tx {
        dao.putTask(t)
        val keep = items.map { it.id }.toSet()
        dao.itemsOf(t.id).filter { it.id !in keep }.forEach { dao.delItem(it.id) }
        items.forEachIndexed { i, it -> dao.putItem(it.copy(taskId = t.id, sortOrder = i)) }
        Repo.touch()
    }
    /** Deletes tasks and their items; returns what Undo needs. Completion history stays. */
    suspend fun delete(ids: Collection<String>): suspend () -> Unit {
        val ts = ids.mapNotNull { dao.task(it) }; val its = dao.itemsOf(ids.toList())
        Repo.tx { ts.forEach { dao.delTask(it.id); dao.delItemsOf(it.id) } }; Repo.touch()
        return { Repo.tx { ts.forEach { dao.putTask(it) }; its.forEach { dao.putItem(it) } }; Repo.touch() }
    }
    /** Marks tasks done (bulk); returns what Undo needs. */
    suspend fun complete(ids: Collection<String>): suspend () -> Unit {
        val open = ids.mapNotNull { dao.task(it) }.filter { !it.done }
        Repo.tx { open.forEach { markDone(it) } }; Repo.touch()
        return { Repo.tx { open.forEach { o -> dao.task(o.id)?.let { markOpen(it) } } }; Repo.touch() }
    }
    /** Moves a one-off task to tomorrow (wrap-up); returns what Undo needs. */
    suspend fun moveToTomorrow(id: String): (suspend () -> Unit)? {
        val t = dao.task(id) ?: return null
        dao.putTask(t.copy(date = routineTomorrow())); Repo.touch()
        return { dao.putTask(t); Repo.touch() }
    }
    suspend fun saveTomorrowPlan(lines: List<String>) {
        val tm = routineTomorrow(); var order = (dao.maxTaskOrder() ?: 0) + 1
        lines.map { it.trim() }.filter { it.isNotEmpty() }.forEach {
            dao.putTask(Task(uid(), it, TaskKind.Note, tm, null, null, Repeat.None, false, false, null, nowMs(), order++))
        }
        Repo.touch()
    }
}
