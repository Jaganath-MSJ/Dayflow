package com.dayflow.app.data

import android.content.Context
import androidx.room.withTransaction
import com.dayflow.app.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar

/** How long after a write widgets and reminders are refreshed (more writes in that time share the refresh). */
const val REFRESH_DELAY_MS = 300L
/** The longest [Repo.settle] waits. */
const val SETTLE_TIMEOUT_MS = 8_000L

/**
 * The storage core: opens the database and settings, seeds a fresh install, and [touch]es widgets and reminders
 * after every write. The app's rules live in the area repositories — [HabitRepo], [WaterRepo], [TaskRepo],
 * [RoutineRepo], [MedicineRepo], [DayRepo] and [SettingsRepo] (ISS-36).
 */
object Repo {
    lateinit var db: Db; lateinit var dao: Dao
    internal lateinit var app: Context
    @Volatile private var initialized = false
    private val initLock = Mutex()
    private val _changes = MutableStateFlow(0L)
    /** Bumped on every write via touch(); widgets and polled UI re-query when it changes. */
    val changes: StateFlow<Long> = _changes

    /** Creates the DB/prefs handles. Cheap (Room opens lazily) and safe to call from the main thread. */
    @Synchronized fun setup(ctx: Context) {
        if (::db.isInitialized) return
        app = ctx.applicationContext
        db = Db.build(app); dao = HistoryDao(db.dao()); SettingsRepo.store = PrefsStore(appSettings(app))
    }

    /**
     * Instrumented tests only (called by the test runner before the Application starts): an in-memory database
     * and a separate settings file, so running the tests can never touch — or wipe — the data on the phone (ISS-33).
     */
    @Synchronized fun setupForTests(ctx: Context) {
        check(!::db.isInitialized) { "setupForTests must run before anything opens the real database" }
        app = ctx.applicationContext
        db = Db.inMemory(app); dao = HistoryDao(db.dao()); SettingsRepo.store = PrefsStore(testSettings(app))
    }

    /** setup() plus first-run seeding and the daily roll; runs once per process even under concurrent callers. */
    suspend fun init(ctx: Context) {
        setup(ctx)
        if (initialized) return
        initLock.withLock {
            if (initialized) return
            var fresh = false
            if (!SettingsRepo.store.sampleRemoved()) {
                if (dao.count() == 0) { SettingsRepo.store.historyFrom(routineDay()); seedEssentials(); fresh = true } else removeSampleData()   // fresh install vs. early test install that still has demo data
                SettingsRepo.store.markSampleRemoved()
            }
            if (!SettingsRepo.store.v6Upgraded()) {
                upgradeV6()
                // someone upgrading from 1.0.x already has a plan: no welcome screens for them
                if (!fresh) SettingsRepo.store.welcome(true, emptyList())
                SettingsRepo.store.markV6Upgraded()
            }
            DayRepo.rollDay(); initialized = true
        }
    }

    /**
     * The half of the 1.1.0 upgrade that needs settings (MIGRATION_5_6 does the database half): "I woke up" and
     * "Going to sleep" take their usual time from the Profile wake-up and sleep times. Runs once; harmless on a
     * fresh install (the seeded routines already match).
     */
    internal suspend fun upgradeV6() {
        val p = SettingsRepo.current()
        dao.momentsOnce().forEach { m ->
            val t = when (m.mkey) { "wake" -> tmin(p.wake); "sleep" -> tmin(p.sleep); else -> null } ?: return@forEach
            if (m.usualTime != t) dao.putMoment(m.copy(usualTime = t))
        }
    }

    /** Removes posted reminders whose key starts with [prefix] (keys of fired reminders are kept in `notified`). */
    internal suspend fun clearReminders(prefix: String) =
        dao.notified().filter { it.key.startsWith(prefix) }.forEach { com.dayflow.app.notify.Notifier.cancel(app, it.key) }
    /*
     * After a write: the screens update at once (they watch the database), and widgets and reminder planning are
     * refreshed by one background job a moment later (R4). A burst of writes (a preset, the welcome, an import)
     * refreshes once, and the tap that wrote doesn't wait for it.
     */
    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val refreshRequests = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private val requested = MutableStateFlow(0L); private val refreshed = MutableStateFlow(0L)
    private val refresher by lazy {
        refreshScope.launch {
            for (r in refreshRequests) {
                kotlinx.coroutines.delay(REFRESH_DELAY_MS)
                refreshRequests.tryReceive()   // writes during the wait are covered by this refresh
                val upTo = requested.value
                try { com.dayflow.app.widget.refreshAll(app); com.dayflow.app.notify.refresh(app) }
                catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; android.util.Log.w("Dayflow", "refresh failed", e) }
                finally { refreshCount++; refreshed.value = upTo }   // count first: settle() returns once refreshed moves
            }
        }
    }
    /** Runs [block] in one database transaction: all of it is saved, or none (B7). */
    suspend fun <T> tx(block: suspend () -> T): T = db.withTransaction { block() }
    /** How many background refreshes have run (tests check that a burst of writes makes one). */
    @Volatile var refreshCount = 0L; private set
    suspend fun touch() {
        _changes.update { it + 1 }   // atomic: writes come from the app, widgets and receivers at once (B9)
        requested.update { it + 1 }
        refresher; refreshRequests.trySend(Unit)
    }
    /**
     * Waits until widgets and reminders reflect every write so far. Code that runs without the app open (notification
     * buttons, alarms, workers, widget taps, the water shortcut) calls it before returning, so Android can't stop the
     * process with a refresh still pending.
     */
    suspend fun settle() {
        val want = requested.value
        // bounded: a receiver must finish within Android's broadcast limit even if a refresh is slow (B9)
        if (refreshed.value < want) kotlinx.coroutines.withTimeoutOrNull(SETTLE_TIMEOUT_MS) { refreshed.first { it >= want } }
    }
    suspend fun resetAll() {
        withContext(Dispatchers.IO) {   // blocking calls; Room forbids them on the main thread
            db.clearAllTables()
            db.openHelper.writableDatabase.execSQL("VACUUM")   // give the freed space back (R8)
        }
        SettingsRepo.store.clear(); SettingsRepo.store.historyFrom(routineDay()); seedEssentials(); SettingsRepo.store.markSampleRemoved(); SettingsRepo.store.markV6Upgraded()
        SettingsRepo.store.welcome(true, emptyList())   // Erase everything turns the welcome back on itself
        touch()
    }

    /**
     * Built-in setup a fresh install needs, with no activity data: the Water habit (the water card, widget and
     * reminders look it up by id "water") and the four daily routines (sleep tracking, the morning agenda and the
     * quick-start chips depend on their mkeys). Everything else is created by the user.
     */
    private suspend fun seedEssentials() {
        val p = SettingsRepo.current()
        dao.putHabit(Habit(WATER_ID,"Drink water","💧","#39D0D8",HabitType.Count,DEFAULT_WATER_GOAL_ML,"ml","0|1|2|3|4|5|6",null,true,0))
        listOf(
            Moment("m-wake","wake",MomentType.Routine,"I woke up","🌅","#FFB347",0,null,0, usualTime = tmin(p.wake)),
            Moment("m-office","office",MomentType.Routine,"Before office","🏢","#5EA8FF",0,null,1, usualTime = 540),
            Moment("m-home","home",MomentType.Routine,"Back home","🏡","#4ADE80",0,null,2, usualTime = 1110),
            Moment("m-sleep","sleep",MomentType.Routine,"Going to sleep","🌙","#8B7BFF",0,null,3, usualTime = tmin(p.sleep))
        ).forEach { dao.putMoment(it) }
        mapOf(
            "m-wake" to listOf("Drink a glass of water","Brush & freshen up","5-minute stretch","Make the bed","Check today's plan"),
            "m-office" to listOf("ID card","Laptop + charger","Keys & wallet","Water bottle","Check today's meetings"),
            "m-home" to listOf("Wash up","Log water","Gym if scheduled","Family time","Prep tomorrow's bag"),
            "m-sleep" to listOf("Phone on charge","Set alarm","Review tomorrow","Lights off","Gratitude note")
        ).forEach { (k, l) -> l.forEachIndexed { i, s -> dao.putMItem(MomentItem(uid(), k, s, i)) } }
    }

    /**
     * One-time cleanup for early test installs of v1.0 whose first launch wrote demo data (six days of fake
     * history, sample tasks/habits/places/medicine/views). Removes only what still matches that demo data;
     * anything the user created, used or edited is kept. Internal for tests.
     */
    internal suspend fun removeSampleData() {
        val dao = db.dao()   // not HistoryDao: removing demo data isn't a change to the user's plan
        // 1) Install day. The demo sleep entries have these exact durations with start/end exactly that far apart
        //    (a real tracked sleep is measured in ms, so an exact match is practically impossible).
        val demoSleeps = dao.sleepsOnce().filter { it.minutes in LEGACY_SLEEP_MINUTES && it.end - it.start == it.minutes * 60_000L }
        val missed = dao.missedOnce().groupBy { it.runId }.mapValues { (_, l) -> csv(l.sortedBy { it.sortOrder }.map { it.text }) }
        val demoRuns = dao.runsOnce().filter { r -> LEGACY_RUNS.any { it == listOf(r.momentId, r.done, r.total, missed[r.id] ?: "") } && r.note.isEmpty() }
        val lastFakeDay = (demoSleeps.map { it.date } + demoRuns.map { it.date }).maxOrNull()
        if (lastFakeDay != null && demoSleeps.size + demoRuns.size >= 3) {
            val installDay = dstr(calOf(lastFakeDay).apply { add(Calendar.DAY_OF_YEAR, 1) })
            // The app only ever records *today*, so nothing real can be dated before the install day.
            dao.delLogsBefore(installDay); dao.delSleepsBefore(installDay); dao.delRunsBefore(installDay)
            // Install day: the demo pre-filled 3 glasses and ticked walk + meditate; keep only what the user added.
            val demo = 3 * V6_GLASS_ML   // 3 glasses, in ml since DB v6
            dao.log(installDay, "water")?.let { if (it.value <= demo) dao.delLog(installDay, "water") else dao.putLog(it.copy(value = it.value - demo)) }
            dao.delLog(installDay, "walk"); dao.delLog(installDay, "meditate")
        }
        // 2) Demo tasks, matched on every seeded field the user could have edited (done/date may have changed).
        dao.tasksOnce().filter { t -> LEGACY_TASKS.any { it == listOf(t.title, t.kind.db, t.time, t.placeId, t.repeat.db) } }
            .forEach { dao.delTask(it.id); dao.delItemsOf(it.id) }
        // 3) Demo habits, unless renamed or logged by the user.
        val logged = dao.logsOnce().filter { it.value > 0 }.map { it.habitId }.toSet()
        LEGACY_HABITS.forEach { (id, name) ->
            val h = dao.habit(id) ?: return@forEach
            if (h.name == name && id !in logged) { dao.delHabit(id); dao.delLogsOf(id) }
        }
        // 4) Demo places, unless renamed, run by the user, or used by a task.
        val usedPlaces = dao.tasksOnce().mapNotNull { it.placeId }.toSet()
        LEGACY_PLACES.forEach { (id, name) ->
            val m = dao.moment(id) ?: return@forEach
            if (m.name == name && m.runs == 0 && id !in usedPlaces && dao.runsOnce().none { it.momentId == id }) {
                dao.delMoment(id); dao.delMItemsOf(id)
            }
        }
        // 5) Example medicine (seeded disabled). Saved views and reviews are gone since DB v8.
        dao.medsOnce().find { it.id == "med-example" && it.name == "Example medicine" && !it.enabled }
            ?.let { dao.delMed(it.id); dao.delMedLogsOf(it.id) }
    }

    private val LEGACY_SLEEP_MINUTES = (1..6).map { 390 + (it * 17) % 120 }.toSet()
    private val LEGACY_RUNS = listOf(
        listOf("m-wake", 5, 5, ""), listOf("m-home", 4, 5, "Log water"),
        listOf("m-office", 3, 5, "ID card|Laptop + charger"), listOf("m-market", 2, 4, "Cloth bag|Wallet / UPI"))
    private val LEGACY_TASKS = listOf(
        listOf("Prepare presentation", "checklist", "10:30", null, "none"),
        listOf("Pay electricity bill", "note", "17:00", null, "none"),
        listOf("Buy groceries", "checklist", null, "m-market", "none"),
        listOf("Call mom", "note", "20:00", null, "daily"),
        listOf("Pick up vitamins", "note", null, "m-pharmacy", "none"))
    private val LEGACY_HABITS = listOf("walk" to "Morning walk", "meditate" to "Meditate 10 min", "gym" to "Gym workout",
        "read" to "Read", "sleepby" to "Lights out by 11")
    private val LEGACY_PLACES = listOf("m-market" to "Market", "m-gym" to "Gym", "m-pharmacy" to "Pharmacy")
}
