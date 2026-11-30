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
        db = Db.build(app); dao = db.dao(); SettingsRepo.store = PrefsStore(appSettings(app))
    }

    /**
     * Instrumented tests only (called by the test runner before the Application starts): an in-memory database
     * and a separate settings file, so running the tests can never touch — or wipe — the data on the phone (ISS-33).
     */
    @Synchronized fun setupForTests(ctx: Context) {
        check(!::db.isInitialized) { "setupForTests must run before anything opens the real database" }
        app = ctx.applicationContext
        db = Db.inMemory(app); dao = db.dao(); SettingsRepo.store = PrefsStore(testSettings(app))
    }

    /** setup() plus first-run seeding and the daily roll; runs once per process even under concurrent callers. */
    suspend fun init(ctx: Context) {
        setup(ctx)
        if (initialized) return
        initLock.withLock {
            if (initialized) return
            if (!SettingsRepo.store.sampleRemoved()) {
                if (dao.count() == 0) seedEssentials() else removeSampleData()   // fresh install vs. early test install that still has demo data
                SettingsRepo.store.markSampleRemoved()
            }
            DayRepo.rollDay(); initialized = true
        }
    }

    /** Removes posted reminders whose key starts with [prefix] (keys of fired reminders are kept in `notified`). */
    internal suspend fun clearReminders(prefix: String) =
        dao.notified().filter { it.key.startsWith(prefix) }.forEach { com.dayflow.app.notify.Notifier.cancel(app, it.key) }
    suspend fun touch() {
        _changes.value = _changes.value + 1
        com.dayflow.app.widget.refreshAll(app)
        com.dayflow.app.notify.schedule(app)
    }
    suspend fun resetAll() {
        withContext(Dispatchers.IO) { db.clearAllTables() }  // blocking call; Room forbids it on the main thread
        SettingsRepo.store.clear(); seedEssentials(); SettingsRepo.store.markSampleRemoved(); touch()
    }

    /**
     * Built-in setup a fresh install needs, with no activity data: the Water habit (the water card, widget and
     * reminders look it up by id "water") and the four daily routines (sleep tracking, the morning agenda and the
     * quick-start chips depend on their mkeys). Everything else is created by the user.
     */
    private suspend fun seedEssentials() {
        dao.putHabit(Habit("water","Drink water","💧","#39D0D8",HabitType.Count,SettingsRepo.current().waterGoal,"glasses","0|1|2|3|4|5|6",null,true,0))
        listOf(
            Moment("m-wake","wake",MomentType.Routine,"I woke up","🌅","#FFB347","wake|wake up|woke up|walk up|good morning|morning",0,null,0),
            Moment("m-office","office",MomentType.Routine,"Before office","🏢","#5EA8FF","office|work|leaving for office|going to office",0,null,1),
            Moment("m-home","home",MomentType.Routine,"Back home","🏡","#4ADE80","home|back home|reached home|returned",0,null,2),
            Moment("m-sleep","sleep",MomentType.Routine,"Going to sleep","🌙","#8B7BFF","sleep|night|bed|going to bed|good night",0,null,3)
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
        // 1) Install day. The demo sleep entries have these exact durations with start/end exactly that far apart
        //    (a real tracked sleep is measured in ms, so an exact match is practically impossible).
        val demoSleeps = dao.sleepsOnce().filter { it.minutes in LEGACY_SLEEP_MINUTES && it.end - it.start == it.minutes * 60_000L }
        val demoRuns = dao.runsOnce().filter { r -> LEGACY_RUNS.any { it == listOf(r.momentId, r.done, r.total, r.unchecked) } && r.note.isEmpty() }
        val lastFakeDay = (demoSleeps.map { it.date } + demoRuns.map { it.date }).maxOrNull()
        if (lastFakeDay != null && demoSleeps.size + demoRuns.size >= 3) {
            val installDay = dstr(calOf(lastFakeDay).apply { add(Calendar.DAY_OF_YEAR, 1) })
            // The app only ever records *today*, so nothing real can be dated before the install day.
            dao.delLogsBefore(installDay); dao.delSleepsBefore(installDay); dao.delRunsBefore(installDay)
            // Install day: the demo pre-filled 3 glasses and ticked walk + meditate; keep only what the user added.
            dao.log(installDay, "water")?.let { if (it.value <= 3) dao.delLog(installDay, "water") else dao.putLog(it.copy(value = it.value - 3)) }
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
        // 5) Example medicine (seeded disabled), saved views, and reviews computed from the fake history.
        dao.medsOnce().find { it.id == "med-example" && it.name == "Example medicine" && !it.enabled }
            ?.let { dao.delMed(it.id); dao.delMedLogsOf(it.id) }
        dao.viewsOnce().filter { v -> LEGACY_VIEWS.any { it == listOf(v.name, v.filter, v.place, v.q, v.sort) } }.forEach { dao.delView(it.id) }
        dao.delReviews()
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
    private val LEGACY_VIEWS = listOf(listOf("🛒 Market run", "all", "m-market", "", "manual"), listOf("⏰ Timed today", "timed", "all", "", "time"))
}
