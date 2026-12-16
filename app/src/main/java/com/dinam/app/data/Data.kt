package com.dinam.app.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

/**
 * A habit. The built-in water habit has id "water" and counts **ml** (DB v6; glasses before), so its goal is
 * the daily goal in ml. [kinds]: the kinds of day it is on ([DayKind] ids, "|"-joined); null = every kind (DB v6).
 */
@Entity("habits") data class Habit(
    @PrimaryKey val id: String, val name: String, val icon: String, val color: String,
    val type: HabitType, val goal: Int, val unit: String, val days: String,
    val time: String?, val remind: Boolean, val sortOrder: Int,
    val kinds: String? = null)
@Entity("habit_logs", primaryKeys = ["date","habitId"]) data class HabitLog(val date: String, val habitId: String, val value: Int)
@Entity("tasks") data class Task(
    @PrimaryKey val id: String, val title: String, val kind: TaskKind, val date: String?, val time: String?,
    val placeId: String?, val repeat: Repeat, val notify: Boolean, val done: Boolean,
    val doneAt: Long?, val createdAt: Long, val sortOrder: Int)
/**
 * One row per day a task was completed (DB v3). Repeating tasks are re-opened every day, so `Task.doneAt`
 * alone only remembers the latest completion — Stats and the weekly review count these rows instead.
 * Rows are kept when a task is deleted, so past weeks still show what was done.
 */
@Entity("task_done", primaryKeys = ["taskId", "date"], indices = [Index("date")]) data class TaskDone(val taskId: String, val date: String, val ts: Long)
@Entity("task_items") data class TaskItem(@PrimaryKey val id: String, val taskId: String, val text: String, val done: Boolean, val sortOrder: Int)
@Entity("moments") data class Routine(
    @PrimaryKey val id: String, val mkey: String?, val type: RoutineType, val name: String, val icon: String,
    val color: String, val runs: Int, val lastRun: Long?, val sortOrder: Int,
    /**
     * On Today (DB v2). Since 1.1.0 a routine is on Today unless **paused**, so false = paused ("Pause routine":
     * not counted, no reminders, streak kept). Places are always false.
     */
    @ColumnInfo(defaultValue = "1") val showOnHome: Boolean = true,
    /** complete without the "items still unchecked" warning (DB v2) */
    @ColumnInfo(defaultValue = "0") val optionalChecklist: Boolean = false,
    /** weekdays it belongs to, "0|1|…|6" (0 = Sunday) like Habit.days: home chips, widget and progress (DB v5) */
    @ColumnInfo(defaultValue = "'0|1|2|3|4|5|6'") val days: String = ALL_DAYS,
    /** usual time, minutes since midnight; sets its place in the list and on the day arc. null = any time (DB v6) */
    val usualTime: Int? = null,
    /** "Ready by", minutes since midnight, for "x min late" (DB v6) */
    val readyBy: Int? = null,
    /** kinds of day it is on ([DayKind] ids, "|"-joined); null = every kind (DB v6) */
    val kinds: String? = null)
/** A checklist step. [minutes]: how long it usually takes, for "about 11 min" and "x min late" (DB v6). */
@Entity("moment_items") data class RoutineStep(@PrimaryKey val id: String, val momentId: String, val text: String, val sortOrder: Int,
    val minutes: Int? = null)
/** A finished routine. The steps left unticked are rows in [RunMissed] (DB v6; "|"-joined text before). */
/** Indexed by [date] (DB v8): today's runs are looked up by day. */
@Entity("moment_runs", indices = [Index("date")]) data class RoutineRun(
    @PrimaryKey val id: String, val momentId: String, val date: String, val ts: Long,
    val done: Int, val total: Int, val note: String)
/** A step left unticked when a routine was finished; "Did you forget?" counts these (DB v6, ISS-26). */
@Entity("run_missed", primaryKeys = ["runId", "sortOrder"]) data class RunMissed(val runId: String, val sortOrder: Int, val text: String)
@Entity("sleep") data class SleepEntry(@PrimaryKey val id: String, val date: String, val start: Long, val end: Long, val minutes: Int)
/** A medicine. Its dose times are rows in [MedTime] (DB v6; "|"-joined text before, ISS-26). */
@Entity("medicines") data class Medicine(
    @PrimaryKey val id: String, val name: String, val dose: String,
    val snoozeMin: Int, val overrideQuiet: Boolean, val enabled: Boolean, val createdAt: Long)
/** One dose time ("HH:mm") of a medicine (DB v6). */
@Entity("med_times", primaryKeys = ["medId", "time"]) data class MedTime(val medId: String, val time: String)
@Entity("med_logs", primaryKeys = ["date","medId"]) data class MedLog(val date: String, val medId: String, val takenAt: Long?, val snoozedUntil: Long?)
/** The routine running now. [checked] and [skipped]: step ids, "|"-joined (ids never contain "|"). */
@Entity("active") data class Active(@PrimaryKey val id: String = "active", val momentId: String, val startedAt: Long, val checked: String, val note: String,
    /** steps skipped in the runner (DB v6) */
    @ColumnInfo(defaultValue = "''") val skipped: String = "")
@Entity("notified") data class Notified(
    @PrimaryKey @ColumnInfo(name = "nkey") val key: String,
    val ts: Long
)
@Entity("snoozes") data class Snooze(
    @PrimaryKey @ColumnInfo(name = "skey") val key: String,
    @ColumnInfo(name = "untilTs") val until: Long
)

/**
 * A kind of day (Office, Holiday, Sick…), when day types are on (DB v6). [newPaused]: new routines and habits
 * start paused on this kind (Sick has it). The usual week lives in settings.
 */
@Entity("day_kinds") data class DayKind(@PrimaryKey val id: String, val name: String, val icon: String, val sortOrder: Int,
    val newPaused: Boolean)
/** A day changed by hand to another kind (DB v6). */
@Entity("day_kind_changes") data class DayKindChange(@PrimaryKey val date: String, val kindId: String)
/** A past day fixed in Progress (only yesterday can be): shown as "Edited" (DB v6). */
@Entity("day_edits") data class DayEdit(@PrimaryKey val date: String, val editedAt: Long)
/** "Not today" on a routine: paused for that day only; not counted, streak kept (DB v6). */
@Entity("routine_skips", primaryKeys = ["momentId", "date"]) data class RoutineSkip(val momentId: String, val date: String)

@androidx.room.Dao interface Dao {
    @Query("SELECT * FROM habits ORDER BY sortOrder") fun habits(): Flow<List<Habit>>
    @Query("SELECT * FROM habits ORDER BY sortOrder") suspend fun habitsOnce(): List<Habit>
    @Query("SELECT * FROM habits WHERE id=:id") suspend fun habit(id: String): Habit?
    @Upsert suspend fun putHabit(h: Habit)
    @Query("DELETE FROM habits WHERE id=:id") suspend fun delHabit(id: String)

    @Query("SELECT * FROM habit_logs") fun logs(): Flow<List<HabitLog>>
    @Query("SELECT * FROM habit_logs WHERE date=:d AND habitId=:h") suspend fun log(d: String, h: String): HabitLog?
    @Query("SELECT * FROM habit_logs WHERE habitId=:h") suspend fun logsFor(h: String): List<HabitLog>
    @Upsert suspend fun putLog(l: HabitLog)
    @Query("INSERT OR IGNORE INTO habit_logs (date, habitId, value) VALUES (:d, :h, 0)") suspend fun ensureLog(d: String, h: String)
    @Query("UPDATE habit_logs SET value = MIN(MAX(value + :delta, 0), :max) WHERE date = :d AND habitId = :h")
    suspend fun addToLog(d: String, h: String, delta: Int, max: Int)

    @Query("SELECT * FROM tasks ORDER BY sortOrder") fun tasks(): Flow<List<Task>>
    @Query("SELECT * FROM tasks ORDER BY sortOrder") suspend fun tasksOnce(): List<Task>
    @Query("SELECT * FROM tasks WHERE id=:id") suspend fun task(id: String): Task?
    @Upsert suspend fun putTask(t: Task)
    @Query("DELETE FROM tasks WHERE id=:id") suspend fun delTask(id: String)

    @Query("SELECT * FROM task_items ORDER BY sortOrder") fun items(): Flow<List<TaskItem>>
    @Query("SELECT * FROM task_items ORDER BY sortOrder") suspend fun itemsOnce(): List<TaskItem>
    @Upsert suspend fun putItem(i: TaskItem)
    @Query("DELETE FROM task_items WHERE id=:id") suspend fun delItem(id: String)
    @Query("DELETE FROM task_items WHERE taskId=:id") suspend fun delItemsOf(id: String)

    @Query("SELECT * FROM task_done") fun taskDone(): Flow<List<TaskDone>>
    @Query("SELECT * FROM task_done") suspend fun taskDoneOnce(): List<TaskDone>
    @Upsert suspend fun putTaskDone(d: TaskDone)
    @Query("DELETE FROM task_done WHERE taskId = :id AND date = :d") suspend fun delTaskDone(id: String, d: String)

    @Query("SELECT * FROM moments ORDER BY sortOrder") fun routines(): Flow<List<Routine>>
    @Query("SELECT * FROM moments ORDER BY sortOrder") suspend fun routinesOnce(): List<Routine>
    @Query("SELECT * FROM moments WHERE id=:id") suspend fun routine(id: String): Routine?
    @Upsert suspend fun putRoutine(m: Routine)
    @Query("DELETE FROM moments WHERE id=:id") suspend fun delRoutine(id: String)

    @Query("SELECT * FROM moment_items ORDER BY sortOrder") fun steps(): Flow<List<RoutineStep>>
    @Query("SELECT * FROM moment_items ORDER BY sortOrder") suspend fun stepsOnce(): List<RoutineStep>
    @Upsert suspend fun putStep(i: RoutineStep)
    @Query("DELETE FROM moment_items WHERE id=:id") suspend fun delStep(id: String)
    @Query("DELETE FROM moment_items WHERE momentId=:id") suspend fun delStepsOf(id: String)

    @Query("SELECT * FROM moment_runs ORDER BY ts DESC") fun runs(): Flow<List<RoutineRun>>
    @Query("SELECT * FROM moment_runs ORDER BY ts DESC") suspend fun runsOnce(): List<RoutineRun>
    /** ids of routines completed on day [d] — they are hidden from home until the next day */
    @Query("SELECT DISTINCT momentId FROM moment_runs WHERE date = :d") suspend fun completedOn(d: String): List<String>
    @Upsert suspend fun putRun(r: RoutineRun)

    @Query("SELECT * FROM sleep ORDER BY end DESC") fun sleeps(): Flow<List<SleepEntry>>
    @Query("SELECT * FROM sleep ORDER BY end DESC") suspend fun sleepsOnce(): List<SleepEntry>
    @Upsert suspend fun putSleep(s: SleepEntry)

    @Query("SELECT * FROM medicines ORDER BY createdAt") fun meds(): Flow<List<Medicine>>
    @Query("SELECT * FROM medicines ORDER BY createdAt") suspend fun medsOnce(): List<Medicine>
    @Upsert suspend fun putMed(m: Medicine)
    @Query("DELETE FROM medicines WHERE id=:id") suspend fun delMed(id: String)

    @Query("SELECT * FROM med_logs") fun medLogs(): Flow<List<MedLog>>
    @Query("SELECT * FROM med_logs WHERE date=:d AND medId=:m") suspend fun medLog(d: String, m: String): MedLog?
    @Upsert suspend fun putMedLog(l: MedLog)



    @Query("SELECT * FROM active WHERE id='active'") fun active(): Flow<Active?>
    @Query("SELECT * FROM active WHERE id='active'") suspend fun activeOnce(): Active?
    @Upsert suspend fun putActive(a: Active)
    /** Stops the running routine. Other routines' set-aside progress stays (rows "paused:<routine id>", see RoutineRepo). */
    @Query("DELETE FROM active WHERE id='active'") suspend fun clearActive()
    @Query("SELECT * FROM active WHERE id != 'active'") suspend fun pausedOnce(): List<Active>
    @Query("SELECT * FROM active WHERE id = :id") suspend fun activeRow(id: String): Active?
    @Query("DELETE FROM active WHERE id = :id") suspend fun delActiveRow(id: String)

    @Query("SELECT * FROM notified") suspend fun notified(): List<Notified>
    /** Records [n] unless its key is already there; -1 when it was (a reminder already posted). */
    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE) suspend fun claimNotified(n: Notified): Long
    @Upsert suspend fun putNotified(n: Notified)
    @Query("DELETE FROM notified WHERE nkey = :k") suspend fun delNotified(k: String)
    @Query("DELETE FROM notified") suspend fun wipeNotified()
    @Query("SELECT * FROM snoozes") suspend fun snoozes(): List<Snooze>
    @Upsert suspend fun putSnooze(s: Snooze)
    @Query("DELETE FROM snoozes WHERE skey = :k") suspend fun delSnooze(k: String)
    @Query("DELETE FROM notified WHERE ts < :cut") suspend fun pruneNotified(cut: Long)
    @Query("DELETE FROM snoozes WHERE untilTs < :cut") suspend fun pruneSnoozes(cut: Long)
    @Query("SELECT COUNT(*) FROM habits") suspend fun count(): Int

    // ---- DB v6 ----
    @Query("SELECT * FROM med_times ORDER BY time") fun medTimes(): Flow<List<MedTime>>
    @Query("SELECT * FROM med_times ORDER BY time") suspend fun medTimesOnce(): List<MedTime>
    @Query("SELECT time FROM med_times WHERE medId = :id ORDER BY time") suspend fun timesOf(id: String): List<String>
    @Query("DELETE FROM med_times WHERE medId = :id") suspend fun delTimesOf(id: String)
    @Upsert suspend fun putMedTime(t: MedTime)

    @Query("SELECT * FROM run_missed") suspend fun missedOnce(): List<RunMissed>
    @Query("DELETE FROM run_missed WHERE runId = :runId") suspend fun delMissedOf(runId: String)
    @Query("SELECT * FROM run_missed WHERE runId = :runId ORDER BY sortOrder") suspend fun missedOf(runId: String): List<RunMissed>
    @Query("SELECT * FROM moment_runs WHERE id = :id") suspend fun run(id: String): RoutineRun?
    @Upsert suspend fun putMissed(m: RunMissed)
    @Query("DELETE FROM moment_runs WHERE id = :id") suspend fun delRun(id: String)

    @Query("SELECT * FROM day_kinds ORDER BY sortOrder") fun kinds(): Flow<List<DayKind>>
    @Query("SELECT * FROM day_kinds ORDER BY sortOrder") suspend fun kindsOnce(): List<DayKind>
    @Upsert suspend fun putKind(k: DayKind)
    @Query("DELETE FROM day_kinds WHERE id = :id") suspend fun delKind(id: String)

    @Query("SELECT * FROM day_kind_changes") fun kindChanges(): Flow<List<DayKindChange>>
    @Query("SELECT * FROM day_kind_changes") suspend fun kindChangesOnce(): List<DayKindChange>
    @Upsert suspend fun putKindChange(c: DayKindChange)
    @Query("DELETE FROM day_kind_changes WHERE date = :d") suspend fun delKindChange(d: String)
    @Query("DELETE FROM day_kind_changes WHERE kindId = :id") suspend fun delKindChangesTo(id: String)

    @Query("SELECT * FROM day_edits") fun edits(): Flow<List<DayEdit>>
    @Query("SELECT * FROM day_edits WHERE date = :d") suspend fun edit(d: String): DayEdit?
    @Upsert suspend fun putEdit(e: DayEdit)

    @Query("SELECT * FROM routine_skips") fun skips(): Flow<List<RoutineSkip>>
    @Query("SELECT * FROM routine_skips") suspend fun skipsOnce(): List<RoutineSkip>
    @Upsert suspend fun putSkip(s: RoutineSkip)
    @Query("DELETE FROM routine_skips WHERE momentId = :id AND date = :d") suspend fun delSkip(id: String, d: String)

    // ---- one-time removal of the old built-in sample data (see Repo.removeSampleData) ----
    @Query("SELECT * FROM habit_logs") suspend fun logsOnce(): List<HabitLog>
    @Query("DELETE FROM habit_logs WHERE date < :d") suspend fun delLogsBefore(d: String)
    @Query("DELETE FROM habit_logs WHERE date = :d AND habitId = :h") suspend fun delLog(d: String, h: String)
    @Query("DELETE FROM habit_logs WHERE habitId = :h") suspend fun delLogsOf(h: String)
    @Query("DELETE FROM sleep WHERE date < :d") suspend fun delSleepsBefore(d: String)
    @Query("DELETE FROM moment_runs WHERE date < :d") suspend fun delRunsBefore(d: String)
    @Query("DELETE FROM med_logs WHERE medId = :id OR medId LIKE :id || '@%'") suspend fun delMedLogsOf(id: String)

    // plan history (DB v7, History.kt): the first version kept for a day wins
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun putVersion(v: PlanVersion)
    @Query("SELECT * FROM plan_versions") fun versions(): Flow<List<PlanVersion>>
    /** Versions that matter for days from [from] on (a version applies up to its `until`). */
    @Query("SELECT * FROM plan_versions WHERE until >= :from") fun versionsSince(from: String): Flow<List<PlanVersion>>
    @Query("SELECT * FROM plan_versions") suspend fun versionsOnce(): List<PlanVersion>

    // ── DB v8: read only what's needed (docs/DB_OPTIMIZATION.md R1, R5, R6) ──
    // one day (widgets, reminders, the daily roll); moment_runs and task_done are indexed by date
    @Query("SELECT * FROM moment_runs WHERE date = :d ORDER BY ts DESC") suspend fun runsOn(d: String): List<RoutineRun>
    @Query("SELECT * FROM routine_skips WHERE date = :d") suspend fun skipsOn(d: String): List<RoutineSkip>
    @Query("SELECT * FROM task_done WHERE date = :d") suspend fun taskDoneOn(d: String): List<TaskDone>
    @Query("SELECT * FROM task_items WHERE taskId IN (:ids) ORDER BY sortOrder") suspend fun itemsOf(ids: List<String>): List<TaskItem>
    @Query("SELECT * FROM task_items WHERE taskId = :id ORDER BY sortOrder") suspend fun itemsOf(id: String): List<TaskItem>
    @Query("SELECT * FROM task_items WHERE id = :id") suspend fun item(id: String): TaskItem?
    @Query("SELECT * FROM moment_items WHERE momentId = :id ORDER BY sortOrder") suspend fun stepsOf(id: String): List<RoutineStep>
    /** Tasks still in play: open, repeating, or finished since [sinceMs] (finished long ago ones are only read on demand). */
    @Query("SELECT * FROM tasks WHERE done = 0 OR `repeat` != 'none' OR doneAt IS NULL OR doneAt >= :sinceMs ORDER BY sortOrder")
    fun liveTasks(sinceMs: Long): Flow<List<Task>>
    @Query("SELECT * FROM tasks WHERE done = 0 OR `repeat` != 'none' OR doneAt IS NULL OR doneAt >= :sinceMs ORDER BY sortOrder")
    suspend fun liveTasksOnce(sinceMs: Long): List<Task>
    @Query("SELECT * FROM tasks WHERE done = 0 OR `repeat` != 'none' ORDER BY sortOrder") suspend fun openTasksOnce(): List<Task>
    @Query("SELECT i.* FROM task_items i JOIN tasks t ON t.id = i.taskId " +
        "WHERE t.done = 0 OR t.`repeat` != 'none' OR t.doneAt IS NULL OR t.doneAt >= :sinceMs ORDER BY i.sortOrder")
    fun liveItems(sinceMs: Long): Flow<List<TaskItem>>
    // a window of history for the screens (from = the oldest day they need, at least 400 days back)
    @Query("SELECT * FROM habit_logs WHERE date >= :from") fun logsSince(from: String): Flow<List<HabitLog>>
    @Query("SELECT * FROM moment_runs WHERE date >= :from ORDER BY ts DESC") fun runsSince(from: String): Flow<List<RoutineRun>>
    @Query("SELECT * FROM task_done WHERE date >= :from") fun taskDoneSince(from: String): Flow<List<TaskDone>>
    @Query("SELECT * FROM med_logs WHERE date >= :from") fun medLogsSince(from: String): Flow<List<MedLog>>
    @Query("SELECT * FROM sleep WHERE date >= :from ORDER BY `end` DESC") fun sleepsSince(from: String): Flow<List<SleepEntry>>
    @Query("SELECT COUNT(*) FROM tasks") suspend fun taskCount(): Int
    @Query("SELECT MAX(sortOrder) FROM tasks") suspend fun maxTaskOrder(): Int?
    @Query("SELECT COUNT(*) FROM (SELECT date FROM habit_logs UNION SELECT date FROM moment_runs)") suspend fun historyDays(): Int
    /** The first day with any history (Progress can go back to it). */
    @Query("SELECT MIN(d) FROM (SELECT MIN(date) AS d FROM habit_logs UNION ALL SELECT MIN(date) FROM moment_runs UNION ALL SELECT MIN(date) FROM task_done)")
    fun firstDay(): Flow<String?>
}

/** The database file, in the app's private databases/ folder. */
const val DB_FILE = "dinam.db"

@Database(entities = [Habit::class, HabitLog::class, Task::class, TaskItem::class, Routine::class,
    RoutineStep::class, RoutineRun::class, SleepEntry::class, Medicine::class, MedLog::class,
    Active::class, Notified::class, Snooze::class, TaskDone::class,
    MedTime::class, RunMissed::class, DayKind::class, DayKindChange::class, DayEdit::class, RoutineSkip::class,
    PlanVersion::class],
    version = 8, exportSchema = true)   // bump + add a Migration (Migrations.kt) for every schema change
@TypeConverters(Converters::class)
abstract class Db : RoomDatabase() {
    abstract fun dao(): Dao
    companion object {
        fun build(ctx: Context): Db =
            // no destructive fallback: a missing migration must fail loudly in testing, never wipe user data
            Room.databaseBuilder(ctx, Db::class.java, DB_FILE).addMigrations(*ALL_MIGRATIONS)
                .openHelperFactory(KeepDamagedFactory()).build()
        /** Lives only in memory and disappears with the process — for instrumented tests. */
        fun inMemory(ctx: Context): Db = Room.inMemoryDatabaseBuilder(ctx, Db::class.java).build()
    }
}

/**
 * Opens databases like Room's default, except that a damaged file is never deleted (Dec 2026, F-DAT-01). SQLite's
 * default handler deletes a damaged file and opens an empty one: the app then started with no data and no word, and a
 * damaged backup passed the check as an empty one. Here opening fails instead: the app shows "Dinam can't open your
 * data" with "Save a copy of my data", and a backup check says the file isn't a Dinam backup.
 */
class KeepDamagedFactory(
    private val base: androidx.sqlite.db.SupportSQLiteOpenHelper.Factory = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory(),
) : androidx.sqlite.db.SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration): androidx.sqlite.db.SupportSQLiteOpenHelper {
        val cb = configuration.callback
        val keep = object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(cb.version) {
            override fun onConfigure(db: androidx.sqlite.db.SupportSQLiteDatabase) = cb.onConfigure(db)
            override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = cb.onCreate(db)
            override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = cb.onUpgrade(db, oldVersion, newVersion)
            override fun onDowngrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = cb.onDowngrade(db, oldVersion, newVersion)
            override fun onOpen(db: androidx.sqlite.db.SupportSQLiteDatabase) = cb.onOpen(db)
            override fun onCorruption(db: androidx.sqlite.db.SupportSQLiteDatabase) =
                throw android.database.sqlite.SQLiteDatabaseCorruptException("damaged database kept, not deleted: ${db.path}")
        }
        return base.create(androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(configuration.context)
            .name(configuration.name).callback(keep).noBackupDirectory(configuration.useNoBackupDirectory)
            .allowDataLossOnRecovery(configuration.allowDataLossOnRecovery).build())
    }
}
