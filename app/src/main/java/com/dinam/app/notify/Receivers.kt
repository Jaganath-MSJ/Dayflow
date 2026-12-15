package com.dinam.app.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dinam.app.*
import com.dinam.app.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Notification buttons. Each acts on the reminder's own date (from its key), so an old button never marks today
 * (RELEASE_1.1.0 §9). Buttons set state rather than toggle it, because a notification can be stale.
 */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val key = intent.getStringExtra("key") ?: return
        val date = intent.getStringExtra("date") ?: today()
        val ref = intent.getStringExtra("ref") ?: ""
        val minutes = intent.getIntExtra("minutes", 0)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Repo.init(ctx)
                handleAction(ctx, intent.action, key, date, ref, minutes)
                Repo.settle()
            } catch (e: Exception) {
                // the data can't be opened: the app shows the problem screen when it's opened, not a crash now (TC-SYS-005)
                com.dinam.app.logError("notification action", e)
            } finally { pending.finish() }
        }
    }
}

/** What a notification button does (public for tests). [date] is the reminder's own day. */
suspend fun handleAction(ctx: Context, action: String?, key: String, date: String, ref: String, minutes: Int = 0) {
    val dao = Repo.dao; val isToday = date == today()
    when (action) {
        A.WATER -> if (isToday) WaterRepo.addGlasses(1)
        A.HABIT -> dao.habit(ref)?.let { h ->
            val goal = if (h.type == HabitType.Count) h.goal else 1
            if (HabitRepo.logVal(date, h.id) < goal) HabitRepo.setLog(date, h.id, goal)
        }
        A.TASK -> dao.task(ref)?.let { t ->
            // a repeating task's button from an earlier day is for an occurrence that has passed
            if (t.repeat == Repeat.None || isToday) TaskRepo.completeTask(t.id)
        }
        A.TASK_TOMORROW -> dao.task(ref)?.let { t ->
            if (t.repeat == Repeat.None && !t.done) { dao.putTask(t.copy(date = LocalDate.parse(date).plusDays(1).toString())); Repo.touch() }
        }
        A.MED -> { dao.putMedLog(MedLog(date, ref, nowMs(), null)); dao.delSnooze(key); Repo.touch() }
        A.SNOOZE -> MedicineRepo.snooze(key, minutes.coerceAtLeast(1))
        A.NOT_TODAY -> RoutineRepo.notToday(ref, true, date)
        A.BED_LATER -> {
            // "In 15 min" brings it back once
            val once = "bedlater:$date"
            if (dao.notified().none { it.key == once }) { dao.putNotified(Notified(once, nowMs())); MedicineRepo.snooze(key, minutes) }
        }
        A.DISMISS -> {}
        A.RUN_DISMISSED -> {   // swiped away: don't post it again for this run (until the routine is opened)
            key.removePrefix("run:").toLongOrNull()?.let { dao.putNotified(Notified(runDismissedKey(it), nowMs())) }
            return
        }
        A.RUN_DONE, A.RUN_SKIP, A.RUN_FINISH -> {
            val a = dao.activeOnce()
            if (a != null && key == "run:${a.startedAt}") when (action) {
                A.RUN_DONE -> if (ref !in uncsv(a.checked)) RoutineRepo.toggleStep(ref)
                A.RUN_SKIP -> if (ref !in uncsv(a.skipped)) RoutineRepo.skipStep(ref)
                else -> RoutineRepo.finishRoutine()
            }
            return   // the running notification updates itself (Repo.touch)
        }
    }
    Notifier.cancel(ctx, key)
}

/** Re-plans after a restart, an app update, a clock or time-zone change, or a change to the exact-alarm permission. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED, android.app.AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                schedule(ctx); runNow(ctx)
            }
        }
    }
}

/** An exact medicine alarm went off (only when the person allowed "Alarms and reminders"): run a reminder pass now. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { Repo.init(ctx); Notifier.init(ctx); runReminders(ctx); Repo.settle() }
            catch (e: Exception) { com.dinam.app.logError("alarm pass", e) }   // as above (TC-SYS-005)
            finally { pending.finish() }
        }
    }
}
