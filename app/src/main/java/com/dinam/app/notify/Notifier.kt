package com.dinam.app.notify

import androidx.core.graphics.toColorInt
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.dinam.app.*
import com.dinam.app.R
import com.dinam.app.data.*
import com.dinam.app.rules.*

/** Notification channels (RELEASE_1.1.0 §9); people can tune each one in Android settings. */
const val CH_REMINDERS = "reminders"; const val CH_MEDICINE = "medicine"
// the running routine: default importance so Android counts it as a normal notification and shows it on the lock
// screen (low importance is "silent", hidden there by default on Pixel phones); it never makes a sound. A channel's
// importance can't be raised once created, so this replaced the 1.1.0-dev channel "running" (6 Dec 2026)
const val CH_RUNNING = "routine_running"; const val CH_SUMMARIES = "summaries"

/** Button actions; each carries the reminder's key, its date and what it refers to. */
/** Marks a run's notification as swiped away (a row in "notified", pruned after two days like the others). */
fun runDismissedKey(startedAt: Long) = "rundismissed:$startedAt"

object A {
    const val WATER = "df.WATER"; const val HABIT = "df.HABIT"; const val TASK = "df.TASK"; const val TASK_TOMORROW = "df.TASK_TOMORROW"
    const val MED = "df.MED"; const val SNOOZE = "df.SNOOZE"; const val NOT_TODAY = "df.NOT_TODAY"
    const val BED_LATER = "df.BED_LATER"; const val DISMISS = "df.DISMISS"
    const val RUN_DONE = "df.RUN_DONE"; const val RUN_SKIP = "df.RUN_SKIP"; const val RUN_FINISH = "df.RUN_FINISH"
    /** The running routine's notification was swiped away (Android 14+ lets ongoing notifications be dismissed). */
    const val RUN_DISMISSED = "df.RUN_DISMISSED"
}

/** What a tap on a notification opens in the app (MainActivity reads the "open" extra). */
object Open {
    const val TODAY = "today"; const val WRAP = "wrap"; const val RUNNER = "runner"; const val KIND = "kind"
    const val TASK = "task"; const val NEXT = "next"; const val NEW_TASK = "new_task"
}

object Notifier {
    fun nid(key: String) = com.dinam.app.notify.nid(key)

    fun init(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel("review")   // 1.0.x weekly review channel (the review is gone)
        nm.deleteNotificationChannel("running")  // the old low-importance running-routine channel
        listOf(
            NotificationChannel(CH_REMINDERS, ctx.getString(R.string.ch_reminders),
                NotificationManager.IMPORTANCE_DEFAULT).apply { description = ctx.getString(R.string.ch_reminders_desc) },
            NotificationChannel(CH_MEDICINE, ctx.getString(R.string.ch_medicine),
                NotificationManager.IMPORTANCE_HIGH).apply { description = ctx.getString(R.string.ch_medicine_desc) },
            NotificationChannel(CH_RUNNING, ctx.getString(R.string.ch_running),
                NotificationManager.IMPORTANCE_DEFAULT).apply { description = ctx.getString(R.string.ch_running_desc); setShowBadge(false)
                    setSound(null, null); enableVibration(false) },
            NotificationChannel(CH_SUMMARIES, ctx.getString(R.string.ch_summaries),
                NotificationManager.IMPORTANCE_DEFAULT).apply { description = ctx.getString(R.string.ch_summaries_desc) },
        ).forEach { nm.createNotificationChannel(it) }
    }

    private fun action(ctx: Context, action: String, key: String, date: String, ref: String = "", minutes: Int = 0): PendingIntent {
        val i = Intent(ctx, ActionReceiver::class.java).setAction(action)
            .putExtra("key", key).putExtra("date", date).putExtra("ref", ref).putExtra("minutes", minutes)
        return PendingIntent.getBroadcast(ctx, (action + key + ref).hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Opens the app: [open] is one of [Open]; [routine] starts that routine; [arg] e.g. the date for the kind sheet. */
    fun open(ctx: Context, open: String = Open.TODAY, routine: String = "", arg: String = ""): PendingIntent {
        // through the pass-through activity, which vouches for the intent (TC-SEC-004)
        val i = Intent(ctx, com.dinam.app.widget.OpenShortcutActivity::class.java).putExtra("open", open).putExtra("moment", routine).putExtra("arg", arg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(ctx, (open + routine + arg).hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun builder(ctx: Context, channel: String) = NotificationCompat.Builder(ctx, channel)
        .setSmallIcon(R.drawable.ic_stat_dinam).setColor(0xFF4A8A4A.toInt())   // the logo's tick green

    /** Posts a planned reminder with its buttons (RELEASE_1.1.0 §9). */
    suspend fun post(ctx: Context, n: Notice) {
        val ch = when (n.kind) { Kind.Med -> CH_MEDICINE; Kind.Briefing, Kind.WrapUp, Kind.BeforeBed -> CH_SUMMARIES; else -> CH_REMINDERS }
        val b = builder(ctx, ch).setContentTitle(n.title).setContentText(n.body).setAutoCancel(true)
            .setStyle(NotificationCompat.BigTextStyle().bigText(n.body)).setContentIntent(open(ctx))
        n.color?.let { runCatching { b.setColor(it.toColorInt()); b.setColorized(false) } }
        val snooze = { minutes: Int -> b.addAction(0, ctx.getString(R.string.n_snooze), action(ctx, A.SNOOZE, n.key, n.date, n.ref, minutes)) }
        when (n.kind) {
            Kind.Water -> { b.addAction(0, ctx.getString(R.string.n_add_glass, fmtMl(SettingsRepo.current().glassMl)), action(ctx, A.WATER,
                n.key, n.date)); snooze(30) }
            Kind.Habit -> { b.addAction(0, ctx.getString(R.string.n_done), action(ctx, A.HABIT, n.key, n.date, n.ref)); snooze(15) }
            Kind.Med -> {
                val snoozeMin = Repo.dao.medsOnce().find { n.ref.startsWith(it.id + "@") }?.snoozeMin ?: 10
                b.addAction(0, ctx.getString(R.string.n_taken), action(ctx, A.MED, n.key, n.date, n.ref)); snooze(snoozeMin)
                // no alarm category: Do Not Disturb silences a dose like any reminder (decided 12 Dec 2026, TC-NOT-008)
            }
            Kind.Task -> {
                val t = Repo.dao.task(n.ref)
                val list = t?.kind == TaskKind.Checklist && Repo.dao.itemsOf(t.id).isNotEmpty()
                if (list) b.addAction(0, ctx.getString(R.string.n_open), open(ctx, Open.TASK, arg = n.ref))
                else b.addAction(0, ctx.getString(R.string.n_done), action(ctx, A.TASK, n.key, n.date, n.ref))
                if (t?.repeat == Repeat.None) b.addAction(0, ctx.getString(R.string.n_tomorrow), action(ctx, A.TASK_TOMORROW, n.key, n.date, n.ref))
            }
            Kind.Routine -> {
                b.addAction(0, ctx.getString(R.string.n_start), open(ctx, routine = n.ref)).setContentIntent(open(ctx, routine = n.ref))
                b.addAction(0, ctx.getString(R.string.n_not_today), action(ctx, A.NOT_TODAY, n.key, n.date, n.ref))
            }
            Kind.Late -> b.setContentIntent(open(ctx, Open.RUNNER))
            Kind.Briefing -> {
                b.addAction(0, ctx.getString(R.string.n_see_day), open(ctx))
                if (SettingsRepo.current().dayTypesOn) b.addAction(0, ctx.getString(R.string.n_change_day), open(ctx, Open.KIND, arg = n.date))
            }
            Kind.WrapUp -> {
                b.addAction(0, ctx.getString(R.string.n_wrap_button), open(ctx, Open.WRAP)).setContentIntent(open(ctx, Open.WRAP))
                b.addAction(0, ctx.getString(R.string.n_not_tonight), action(ctx, A.DISMISS, n.key, n.date))
            }
            Kind.BeforeBed -> {
                if (n.single != null) b.addAction(0, ctx.getString(R.string.n_done), action(ctx, A.HABIT, n.key, n.date, n.single))
                else b.addAction(0, ctx.getString(R.string.n_open), open(ctx))
                b.addAction(0, ctx.getString(R.string.n_in_15), action(ctx, A.BED_LATER, n.key, n.date, minutes = 15))
                b.addAction(0, ctx.getString(R.string.n_not_today), action(ctx, A.DISMISS, n.key, n.date))
            }
        }
        notify(ctx, nid(n.key), b.build())
    }

    private fun notify(ctx: Context, id: Int, n: android.app.Notification) {
        try { NotificationManagerCompat.from(ctx).notify(id, n) } catch (_: SecurityException) { }   // permission not given: nothing breaks
    }

    fun cancel(ctx: Context, key: String) = NotificationManagerCompat.from(ctx).cancel(nid(key))

    /**
     * The running routine on the lock screen (RELEASE_1.1.0 §4): name, n of m, the current step with minutes, on time
     * or late, and Done / Skip / Open / Finish. On Android 16 it asks to be a Live Update with a status-bar chip;
     * on Android 12–15 it is a normal ongoing notification. Removed when nothing runs or the setting is off.
     */
    suspend fun updateRunning(ctx: Context) {
        val a = Repo.dao.activeOnce(); val p = SettingsRepo.current()
        val m = a?.let { Repo.dao.routine(it.momentId) }
        if (a == null || m == null || !p.liveLock || !p.notifications) { NotificationManagerCompat.from(ctx).cancel(RUNNING_NOTIF_ID); return }
        // swiped away: it stays away until the routine is opened again; every reminder pass used to post it back,
        // so after Finish later it came back every 10–15 minutes (decided 14 Dec 2026)
        if (Repo.dao.notified().any { it.key == runDismissedKey(a.startedAt) }) { NotificationManagerCompat.from(ctx).cancel(RUNNING_NOTIF_ID); return }
        val ck = uncsv(a.checked).toSet(); val sk = uncsv(a.skipped).toSet()
        val its = Repo.dao.stepsOnce().filter { it.momentId == m.id }.sortedBy { it.sortOrder }
        val steps = its.map { Step(it.id, it.minutes, it.id in ck, it.id in sk) }
        val cur = currentStep(steps); val curItem = its.find { it.id == cur?.id }
        val now = nowMin(); val late = lateBy(steps, now, m.readyBy)
        val color = runCatching { m.color.toColorInt() }.getOrDefault(0xFFE8901A.toInt())
        val lines = listOfNotNull(
            curItem?.let { c -> c.minutes?.let { ctx.getString(R.string.n_run_now_min, c.text, it) } ?: ctx.getString(R.string.n_run_now, c.text) }
                ?: ctx.getString(R.string.n_run_all_ticked),
            when { late == null -> m.readyBy?.let { ctx.getString(R.string.n_run_ready_by, fmtMin(it)) }
                late > 0 -> ctx.getString(R.string.n_run_late, late)
                else -> ctx.getString(R.string.n_run_on_time, fmtMin(eta(steps, now))) })
        val b = builder(ctx, CH_RUNNING).setColor(color).setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setContentTitle("${m.icon} ${m.name} · " + ctx.getString(R.string.n_run_progress, ck.size, its.size))
            .setContentText(lines.joinToString(" · ")).setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setContentIntent(open(ctx, Open.RUNNER)).setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setProgress(maxOf(1, its.size), ck.size, false)
        val key = "run:${a.startedAt}"; val d = today()
        b.setDeleteIntent(action(ctx, A.RUN_DISMISSED, key, d))
        if (curItem != null) {
            b.addAction(0, ctx.getString(R.string.n_done), action(ctx, A.RUN_DONE, key, d, curItem.id))
            b.addAction(0, ctx.getString(R.string.n_skip), action(ctx, A.RUN_SKIP, key, d, curItem.id))
            b.addAction(0, ctx.getString(R.string.n_open), open(ctx, Open.RUNNER))
        } else b.addAction(0, ctx.getString(R.string.n_finish), action(ctx, A.RUN_FINISH, key, d))
        if (Build.VERSION.SDK_INT >= 36) {
            // Android 16 Live Update: a progress notification with one segment per step and a chip "🏢 1/5"
            b.setRequestPromotedOngoing(true).setShortCriticalText("${m.icon} ${ck.size}/${its.size}")
            // styled by progress: ticked steps in the routine's colour, the rest faded. With it off the bar looked the
            // same at 0 of 5 and 3 of 5 (TC-NOT-031)
            val style = NotificationCompat.ProgressStyle().setStyledByProgress(true)
            its.forEach { style.addProgressSegment(NotificationCompat.ProgressStyle.Segment(1).setColor(color)) }
            b.setStyle(style.setProgress(ck.size))
        }
        notify(ctx, RUNNING_NOTIF_ID, b.build())
    }
}
