package com.dinam.app.data

import androidx.room.Entity
import org.json.JSONObject

/*
 * Plan history (DB v7): changing a habit's goal, a routine's weekdays or a task's date today must not rewrite the
 * days before. Every write of a habit, routine or task goes through [HistoryDao]; when it changes the item's plan
 * (or adds or deletes the item) the version that applied up to yesterday is kept in `plan_versions`. Past days read
 * the plan through [PlanHistory]. Today always uses the live rows.
 */

/**
 * The [kind] ("habit", "routine" or "task") item [itemId] as it was up to and including [until] (yyyy-MM-dd),
 * back to the previous version's [until]. [data] is the item as JSON; null = it didn't exist then.
 */
@Entity("plan_versions", primaryKeys = ["kind", "itemId", "until"])
data class PlanVersion(val kind: String, val itemId: String, val until: String, val data: String?)

const val H_HABIT = "habit"; const val H_ROUTINE = "routine"; const val H_TASK = "task"

// ── what counts as a change to the plan (names, icons, ticks and run counts don't) ──
internal fun planKey(h: Habit) = listOf(h.type, h.goal, h.days, h.kinds)
internal fun planKey(m: Routine) = listOf(m.type, m.days, m.kinds, m.showOnHome, m.usualTime)
// a repeating task's date is moved forward by the daily roll every day; it isn't a change to the plan (B2)
internal fun planKey(t: Task) = listOf(if (t.repeat == Repeat.None) t.date else null, t.repeat, t.createdAt)

// ── JSON (org.json; the whole row, so a deleted item can still be shown on its past days) ──
internal fun Habit.toJson(): String = JSONObject().put("id", id).put("name", name).put("icon", icon).put("color", color)
    .put("type", type.db).put("goal", goal).put("unit", unit).put("days", days).put("time", time ?: JSONObject.NULL)
    .put("remind", remind).put("sortOrder", sortOrder).put("kinds", kinds ?: JSONObject.NULL).toString()
internal fun habitOf(s: String): Habit = JSONObject(s).run {
    Habit(getString("id"), getString("name"), getString("icon"), getString("color"), HabitType.of(getString("type")), getInt("goal"),
        getString("unit"), getString("days"), nStr("time"), getBoolean("remind"), getInt("sortOrder"), nStr("kinds"))
}
internal fun Routine.toJson(): String = JSONObject().put("id", id).put("mkey", mkey ?: JSONObject.NULL).put("type", type.db).put("name", name)
    .put("icon", icon).put("color", color).put("runs", runs).put("lastRun", lastRun ?: JSONObject.NULL)
    .put("sortOrder", sortOrder).put("showOnHome", showOnHome).put("optionalChecklist", optionalChecklist).put("days", days)
    .put("usualTime", usualTime ?: JSONObject.NULL).put("readyBy", readyBy ?: JSONObject.NULL).put("kinds", kinds ?: JSONObject.NULL).toString()
internal fun routineOf(s: String): Routine = JSONObject(s).run {
    Routine(getString("id"), nStr("mkey"), RoutineType.of(getString("type")), getString("name"), getString("icon"), getString("color"),
        getInt("runs"), nLong("lastRun"), getInt("sortOrder"), getBoolean("showOnHome"), getBoolean("optionalChecklist"),
        getString("days"), nInt("usualTime"), nInt("readyBy"), nStr("kinds"))
}
internal fun Task.toJson(): String = JSONObject().put("id", id).put("title", title).put("kind", kind.db).put("date", date ?: JSONObject.NULL)
    .put("time", time ?: JSONObject.NULL).put("placeId", placeId ?: JSONObject.NULL).put("repeat", repeat.db).put("notify", notify)
    .put("done", done).put("doneAt", doneAt ?: JSONObject.NULL).put("createdAt", createdAt).put("sortOrder", sortOrder).toString()
internal fun taskOf(s: String): Task = JSONObject(s).run {
    Task(getString("id"), getString("title"), TaskKind.of(getString("kind")), nStr("date"), nStr("time"), nStr("placeId"),
        Repeat.of(getString("repeat")), getBoolean("notify"), getBoolean("done"), nLong("doneAt"), getLong("createdAt"), getInt("sortOrder"))
}
// not optInt/optLong: JSONObject has members with those names, which would win and turn null into 0
private fun JSONObject.nStr(k: String): String? = if (isNull(k)) null else getString(k)
private fun JSONObject.nInt(k: String): Int? = if (isNull(k)) null else getInt(k)
private fun JSONObject.nLong(k: String): Long? = if (isNull(k)) null else getLong(k)

/**
 * Records plan history around every habit, routine and task write, so no caller can forget to. The first change
 * of a day wins: its "before" is what yesterday had. Nothing is recorded for days before [Prefs.historyFrom]
 * (a new install's setup and welcome don't make fake history).
 */
class HistoryDao(private val d: Dao) : Dao by d {
    /** The last day a change made now leaves untouched: yesterday, by the routine day (which ends at 4 am). */
    private suspend fun until(): String? {
        val y = java.time.LocalDate.parse(routineDay()).minusDays(1).toString()
        val from = SettingsRepo.current().historyFrom
        return if (from != null && y < from) null else y
    }
    private suspend fun keep(kind: String, id: String, data: String?) { until()?.let { d.putVersion(PlanVersion(kind, id, it, data)) } }

    override suspend fun putHabit(h: Habit) {
        val old = d.habit(h.id)
        if (old == null) keep(H_HABIT, h.id, null) else if (planKey(old) != planKey(h)) keep(H_HABIT, h.id, old.toJson())
        d.putHabit(h)
    }
    override suspend fun delHabit(id: String) { d.habit(id)?.let { keep(H_HABIT, id, it.toJson()) }; d.delHabit(id) }

    override suspend fun putRoutine(m: Routine) {
        val old = d.routine(m.id)
        if (old == null) keep(H_ROUTINE, m.id, null) else if (planKey(old) != planKey(m)) keep(H_ROUTINE, m.id, old.toJson())
        d.putRoutine(m)
    }
    override suspend fun delRoutine(id: String) { d.routine(id)?.let { keep(H_ROUTINE, id, it.toJson()) }; d.delRoutine(id) }

    override suspend fun putTask(t: Task) {
        val old = d.task(t.id)
        // a new task already carries its creation time (createdAt), so only changes to existing ones are kept
        if (old != null && planKey(old) != planKey(t)) keep(H_TASK, t.id, old.toJson())
        d.putTask(t)
    }
    override suspend fun delTask(id: String) { d.task(id)?.let { keep(H_TASK, id, it.toJson()) }; d.delTask(id) }
}

/**
 * The plan as it was on a past day. For each item the version that applied on [day] is the one with the
 * smallest `until` ≥ day; no such version = the live row (it hasn't changed since). Items deleted later come back
 * on the days they existed.
 */
class PlanHistory(versions: List<PlanVersion>) {
    /** One stored version; its JSON is decoded the first time it's needed, then kept (P2). */
    private class V(val until: String, val data: String?) {
        @Volatile var decoded: Any? = null; @Volatile var isDecoded = false
        /** The stored JSON couldn't be read (a damaged backup): the live row is used instead of crashing (TC-DB-023). */
        @Volatile var broken = false
    }
    private val byItem: Map<Pair<String, String>, List<V>> =
        versions.groupBy { it.kind to it.itemId }.mapValues { (_, v) -> v.sortedBy { it.until }.map { V(it.until, it.data) } }
    private val kinds: Set<String> = byItem.keys.mapTo(HashSet()) { it.first }
    /** Each item's versions by kind, so a day's lookup only walks the items that have history. */
    private val idsByKind: Map<String, List<String>> = byItem.keys.groupBy({ it.first }, { it.second })

    /** The version of [kind]/[id] that applied on [day], or null when the live row applies. */
    private fun version(kind: String, id: String, day: String): V? = byItem[kind to id]?.firstOrNull { it.until >= day }

    @Suppress("UNCHECKED_CAST")
    private fun <T> V.value(decode: (String) -> T): T? {
        if (!isDecoded) {   // two threads may both decode: same result
            decoded = data?.let { d -> runCatching { decode(d) }.onFailure { broken = true; com.dinam.app.logError("plan history row", it) }.getOrNull() }
            isDecoded = true
        }
        return decoded as T?
    }

    /** The last answer per kind and day, for the live list it was worked out from (P2: a redraw asks the same day often). */
    private val memo = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, Pair<List<*>, List<*>>>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> on(kind: String, day: String, live: List<T>, id: (T) -> String, decode: (String) -> T, sort: (List<T>) -> List<T>): List<T> {
        if (kind !in kinds) return live
        memo[kind to day]?.let { (l, r) -> if (l === live) return r as List<T> }
        val ids = idsByKind[kind].orEmpty()
        val withHistory = ids.toHashSet()
        val liveIds = HashSet<String>(live.size)
        val kept = live.mapNotNull { x ->
            val i = id(x); liveIds += i
            if (i !in withHistory) x else { val v = version(kind, i, day); if (v == null) x else v.value(decode) ?: x.takeIf { v.broken } }
        }
        val gone = ids.filter { it !in liveIds }.mapNotNull { i -> version(kind, i, day)?.value(decode) }
        return sort(kept + gone).also { memo[kind to day] = live to it }
    }
    fun habitsOn(day: String, live: List<Habit>): List<Habit> = on(H_HABIT, day, live, { it.id }, ::habitOf) { l -> l.sortedBy { it.sortOrder } }
    fun routinesOn(day: String, live: List<Routine>): List<Routine> = on(H_ROUTINE, day, live, { it.id }, ::routineOf) { l -> l.sortedBy { it.sortOrder } }
    fun tasksOn(day: String, live: List<Task>): List<Task> = on(H_TASK, day, live, { it.id }, ::taskOf) { l -> l.sortedBy { it.sortOrder } }
    /** One habit as it was on [day]; null when it didn't exist then. */
    fun habitOn(day: String, live: Habit?, id: String): Habit? {
        val v = version(H_HABIT, id, day) ?: return live
        return v.value(::habitOf) ?: live.takeIf { v.broken }
    }
    /** Ids that have history (a deleted habit's logs are kept for its past days). */
    fun hasHistory(kind: String, id: String) = byItem.containsKey(kind to id)
}
