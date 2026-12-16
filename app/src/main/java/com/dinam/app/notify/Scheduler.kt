package com.dinam.app.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.*
import com.dinam.app.data.Repo
import com.dinam.app.data.SettingsRepo
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/*
 * When reminder passes run (RELEASE_1.1.0 §9, phase 4.3):
 *  - a WorkManager pass every 15 minutes as a safety net, and one just after midnight;
 *  - a one-off pass at the next planned reminder, re-planned after every change in the app (Repo.touch);
 *  - for medicine, an exact AlarmManager alarm, only when the person allowed "Alarms and reminders"
 *    (off by default on Android 14) and turned on exact medicine alarms.
 */

class ReminderWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val slot = inputData.getString(SLOT)
        runningNext = slot
        try {
            Repo.init(applicationContext); Notifier.init(applicationContext)
            runReminders(applicationContext); Repo.settle(); return Result.success()
        } finally { if (runningNext == slot) runningNext = null }
    }
}

/*
 * The pass at the next reminder runs under one of two unique names. A pass that plans the following one uses the
 * other name, so REPLACE never cancels the pass that is still running (B9).
 */
private const val NEXT_A = "dinam-next"; private const val NEXT_B = "dinam-next-b"; private const val SLOT = "slot"
@Volatile private var runningNext: String? = null

/** The periodic safety net and the after-midnight pass. Cheap; called on every start and change. */
fun schedule(ctx: Context) {
    val wm = WorkManager.getInstance(ctx)
    wm.enqueueUniquePeriodicWork("dinam-reminders", ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<ReminderWorker>(15, TimeUnit.MINUTES).build())
    // A pass just after midnight rolls the day over instead of waiting for the next periodic run. KEEP leaves an
    // already-queued one alone; once it has run, the next schedule() call queues the following night.
    wm.enqueueUniqueWork("dinam-midnight", ExistingWorkPolicy.KEEP,
        OneTimeWorkRequestBuilder<ReminderWorker>().setInitialDelay(msUntilAfterMidnight(), TimeUnit.MILLISECONDS).build())
}

/** Milliseconds from now until 00:01 tomorrow (local time). */
fun msUntilAfterMidnight(now: LocalDateTime = com.dinam.app.nowLocal()): Long {
    val zone = ZoneId.systemDefault()
    return java.time.Duration.between(now.atZone(zone), now.toLocalDate().plusDays(1).atTime(0, 1).atZone(zone)).toMillis()
}

/** A reminder pass after a snooze (a snooze is shorter than the 15-minute safety net). */
fun runAfter(ctx: Context, key: String, minutes: Int) {
    WorkManager.getInstance(ctx).enqueueUniqueWork("dinam-snooze-$key", ExistingWorkPolicy.REPLACE,
        OneTimeWorkRequestBuilder<ReminderWorker>().setInitialDelay(minutes.toLong(), TimeUnit.MINUTES).build())
}

fun runNow(ctx: Context) {
    WorkManager.getInstance(ctx).enqueueUniqueWork("dinam-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<ReminderWorker>().build())
}

/**
 * After any change: re-plans the next reminder pass and the next exact medicine alarm, and refreshes the running
 * routine on the lock screen. Called from Repo.touch().
 */
suspend fun refresh(ctx: Context) {
    schedule(ctx)
    if (!SettingsRepo.current().notifications) {
        // reminders off: no pass at the next reminder and no exact alarm; the 15-minute pass still rolls the day
        val wm = WorkManager.getInstance(ctx); val running = runningNext
        listOf(NEXT_A, NEXT_B).filter { it != running }.forEach { wm.cancelUniqueWork(it) }
        scheduleExactMedicine(ctx, null); Notifier.updateRunning(ctx); return
    }
    val now = com.dinam.app.nowLocal()
    val minute = now.hour * 60 + now.minute
    val shown = Repo.dao.notified().map { it.key }.toSet()
    val plan = planDay(ctx, now)
    val upcoming = plan.filter { it.at > minute && it.key !in shown }
    // something already due (held by quiet hours until "I woke up" was just finished, say): a pass right away
    val dueAlready = dueNow(ctx, SettingsRepo.current(), now, plan).first.isNotEmpty()
    (if (dueAlready) minute else upcoming.minOfOrNull { it.at })?.let { at ->
        val delay = if (dueAlready) 0L
            else java.time.Duration.between(now, now.toLocalDate().atStartOfDay().plusMinutes(at.toLong())).toMillis().coerceAtLeast(0)
        val wm = WorkManager.getInstance(ctx)
        val running = runningNext
        val slot = if (running == NEXT_A) NEXT_B else NEXT_A
        wm.enqueueUniqueWork(slot, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS).setInputData(workDataOf(SLOT to slot)).build())
        val other = if (slot == NEXT_A) NEXT_B else NEXT_A
        if (other != running) wm.cancelUniqueWork(other)   // a stale plan under the other name, not the running pass
    }
    scheduleExactMedicine(ctx, upcoming.filter { it.kind == Kind.Med }.minOfOrNull { it.at }?.let { now.toLocalDate().atStartOfDay().plusMinutes(it.toLong()) })
    Notifier.updateRunning(ctx)
}

/** The request code of the one exact medicine alarm (so a new one replaces it). */
private const val EXACT_MED_ALARM_REQUEST = 77

/** Sets (or clears) the one exact alarm for the next medicine dose. */
private suspend fun scheduleExactMedicine(ctx: Context, at: LocalDateTime?) {
    val am = ctx.getSystemService(AlarmManager::class.java) ?: return
    val pi = PendingIntent.getBroadcast(ctx, EXACT_MED_ALARM_REQUEST, Intent(ctx, AlarmReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    val allowed = SettingsRepo.current().exactMedAlarms && am.canScheduleExactAlarms()
    if (at == null || !allowed) { am.cancel(pi); return }
    try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pi) }
    catch (_: SecurityException) { am.cancel(pi) }
}
