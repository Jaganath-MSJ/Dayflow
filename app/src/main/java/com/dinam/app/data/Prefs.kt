package com.dinam.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.ds by preferencesDataStore("dinam_settings")
/** A separate settings file for instrumented tests, so running them never resets the user's settings (ISS-33). */
private val Context.testDs by preferencesDataStore("dinam_settings_test")
fun appSettings(ctx: Context): DataStore<Preferences> = ctx.applicationContext.ds
fun testSettings(ctx: Context): DataStore<Preferences> = ctx.applicationContext.testDs

/** Light, dark, or follow the phone (Settings › Look and widgets). */
enum class Theme(val key: String) {
    Follow("follow"), Light("light"), Dark("dark");
    companion object { fun of(s: String?) = entries.firstOrNull { it.key == s } ?: Follow }
}

/** What the morning briefing includes (Settings › Morning and evening). */
enum class BriefPart(val key: String) { Kind("type"), Routine("routine"), Tasks("tasks"), Meds("meds") }

/**
 * How one home-screen widget is set up (RELEASE_1.1.0 §12). Today: [show] (it shows as many rows as fit its height).
 * Routines: [routines] are the picked ids (none = all of today's), [doneRoutines] what happens to one finished today:
 * "hide" (the default) or "dim". The Water widget has no setup: + adds your glass.
 */
data class WidgetSetup(
    val show: Set<String> = setOf("next", "tasks", "habits", "water"),
    val routines: List<String> = emptyList(),
    val doneRoutines: String = "hide",
)

data class Prefs(
    val name: String = "",
    /** minutes between water reminders, counted from the last glass (60, 90, 120 or 180) */
    val waterInterval: Int = 120,
    val wake: String = "06:30", val sleep: String = "23:00",
    val notifications: Boolean = true,
    val sleeping: Boolean = false, val sleepStart: Long = 0L,
    /** home-screen widget background opacity, percent: 100 solid … 0 clear */
    val widgetAlpha: Int = 100,
    // ---- 1.1.0 (phase 2) ----
    val theme: Theme = Theme.Follow,
    /** one glass or bottle, ml: 150, 200, 250, 300 or 500 */
    val glassMl: Int = 250,
    /** day types on; off in a new install (RELEASE_1.1.0 §8) */
    val dayTypesOn: Boolean = false,
    /** the usual kind of day for each weekday, index 0 = Sunday; null = none set */
    val usualWeek: List<String?> = List(7) { null },
    /** the welcome screens were finished or skipped */
    val welcomeDone: Boolean = false,
    /** welcome answers ("work", "home", "health", "study"); the first is the main one */
    val welcomeAnswers: List<String> = emptyList(),
    /** sleep and work hours measured from routines (welcome switch) */
    val trackSleepWork: Boolean = true,
    val morningOn: Boolean = true,
    /** "HH:mm"; null = the wake-up time */
    val morningAt: String? = null,
    val morningParts: Set<BriefPart> = BriefPart.entries.toSet(),
    val wrapUpOn: Boolean = true,
    /** "HH:mm"; null = 1 h before the sleep time */
    val wrapUpAt: String? = null,
    val beforeBedOn: Boolean = true,
    /** minutes before the sleep time: 15, 30 or 60 */
    val beforeBedMin: Int = 30,
    /** a running routine shows on the lock screen */
    val liveLock: Boolean = true,
    /** tell me when I'm running late */
    val liveLate: Boolean = true,
    /** medicine rings on the exact minute (optional, needs Android's "Alarms and reminders") */
    val exactMedAlarms: Boolean = false,
    /** the day the evening wrap-up was last finished (yyyy-MM-dd) */
    val wrappedOn: String? = null,
    /** reminders stay quiet while you sleep (Settings › Reminders) */
    val quietSleep: Boolean = true,
    /** today's last glass: "yyyy-MM-dd|minutes since midnight" (water reminders count from it, ISS-39) */
    val lastGlass: String? = null,
    /** when everything was last exported to a file (ms), or 0 */
    val lastExport: Long = 0L,
    /** First day plan history is kept from (a new install's day); null = always (DB v7, see History.kt). */
    val historyFrom: String? = null,
) {
    /** The wake-up time, minutes since midnight (the default when unreadable). */
    val wakeMin: Int get() = com.dinam.app.tmin(wake) ?: com.dinam.app.rules.DEFAULT_WAKE
    /** The sleep time, minutes since midnight (the default when unreadable). */
    val sleepMin: Int get() = com.dinam.app.tmin(sleep) ?: com.dinam.app.rules.DEFAULT_SLEEP
    /** When the morning briefing comes: its own time, or the wake-up time. */
    val morningMin: Int get() = com.dinam.app.tmin(morningAt) ?: wakeMin
    /** When the evening wrap-up comes: its own time, or 1 h before the sleep time. */
    val wrapUpMin: Int get() = com.dinam.app.tmin(wrapUpAt) ?: (sleepMin - 60)
    /** Minutes since midnight of the last glass on [day], or null. */
    fun lastGlassOn(day: String): Int? = lastGlass?.split('|')?.takeIf { it.size == 2 && it[0] == day }?.get(1)?.toIntOrNull()
}

/**
 * A stored setting, or null when it's missing or of another type. A backup's settings.json can hold "glass_ml" as text;
 * reading it as a number crashed every start (TC-BKP-016). With a wrong type the default applies instead.
 */
private inline fun <reified T> Preferences.typed(k: Preferences.Key<T>): T? = asMap()[k] as? T

class PrefsStore(private val store: DataStore<Preferences>) {
    private object K {
        // 1.0 keys no longer read ("wg", "ws", "we", "qe", "qs", "qn", "sound", "accent", "focus", "re", "rt") stay in old
        // settings files untouched; they're ignored
        val name = stringPreferencesKey("name"); val wi = intPreferencesKey("wi")
        val wake = stringPreferencesKey("wake"); val slp = stringPreferencesKey("slp")
        val notif = booleanPreferencesKey("notif")
        val sleeping = booleanPreferencesKey("sleeping"); val ss = longPreferencesKey("ss")
        val wbg = intPreferencesKey("wbg")
        /** true once the old built-in sample data has been removed (or never existed: fresh install). */
        val noSample = booleanPreferencesKey("no_sample")
        // 1.1.0
        val theme = stringPreferencesKey("theme"); val glass = intPreferencesKey("glass_ml")
        val dtOn = booleanPreferencesKey("day_types_on"); val usual = stringPreferencesKey("usual_week")
        val wDone = booleanPreferencesKey("welcome_done"); val wAns = stringPreferencesKey("welcome_answers")
        val track = booleanPreferencesKey("track_sleep_work")
        val mOn = booleanPreferencesKey("morning_on"); val mAt = stringPreferencesKey("morning_at"); val mParts = stringPreferencesKey("morning_parts")
        val eOn = booleanPreferencesKey("wrapup_on"); val eAt = stringPreferencesKey("wrapup_at")
        val bOn = booleanPreferencesKey("before_bed_on"); val bMin = intPreferencesKey("before_bed_min")
        val lLock = booleanPreferencesKey("live_lock"); val lLate = booleanPreferencesKey("live_late")
        val exact = booleanPreferencesKey("exact_med_alarms")
        /** true once the one-time v6 upgrade (settings → database values) has run */
        val v6 = booleanPreferencesKey("v6_upgraded")
        /** the day rollDay last cleared repeating checklists */
        val roll = stringPreferencesKey("last_roll_day")
        /** the day the evening wrap-up was finished */
        val wrapped = stringPreferencesKey("wrapped_on")
        val quietSleep = booleanPreferencesKey("quiet_sleep")
        val lastGlass = stringPreferencesKey("last_glass")
        val lastExport = longPreferencesKey("last_export"); val historyFrom = stringPreferencesKey("history_from")
        fun widget(id: Int) = stringPreferencesKey("widget_$id")
    }
    val flow: Flow<Prefs> = store.data.map { p ->
        Prefs(name = p.typed(K.name) ?: "", waterInterval = p.typed(K.wi) ?: 120, wake = p.typed(K.wake) ?: "06:30", sleep = p.typed(K.slp) ?: "23:00",
            notifications = p.typed(K.notif) ?: true, sleeping = p.typed(K.sleeping) ?: false, sleepStart = p.typed(K.ss) ?: 0L, widgetAlpha = p.typed(K.wbg) ?: 100,
            theme = Theme.of(p.typed(K.theme)), glassMl = p.typed(K.glass) ?: 250,
            dayTypesOn = p.typed(K.dtOn) ?: false, usualWeek = decodeWeek(p.typed(K.usual)),
            welcomeDone = p.typed(K.wDone) ?: false, welcomeAnswers = p.typed(K.wAns)?.split(',')?.filter { it.isNotEmpty() } ?: emptyList(),
            trackSleepWork = p.typed(K.track) ?: true,
            morningOn = p.typed(K.mOn) ?: true, morningAt = p.typed(K.mAt),
            morningParts = p.typed(K.mParts)?.let { s -> BriefPart.entries.filter { it.key in s.split(',') }.toSet() } ?: BriefPart.entries.toSet(),
            wrapUpOn = p.typed(K.eOn) ?: true, wrapUpAt = p.typed(K.eAt),
            beforeBedOn = p.typed(K.bOn) ?: true, beforeBedMin = p.typed(K.bMin) ?: 30,
            liveLock = p.typed(K.lLock) ?: true, liveLate = p.typed(K.lLate) ?: true, exactMedAlarms = p.typed(K.exact) ?: false,
            wrappedOn = p.typed(K.wrapped), quietSleep = p.typed(K.quietSleep) ?: true, lastGlass = p.typed(K.lastGlass),
            lastExport = p.typed(K.lastExport) ?: 0L, historyFrom = p.typed(K.historyFrom))
    }
    suspend fun set(b: (MutablePreferences) -> Unit) { store.edit { b(it) } }
    suspend fun clear() = set { it.clear() }
    suspend fun sampleRemoved(): Boolean = store.data.first().typed(K.noSample) ?: false
    suspend fun markSampleRemoved() = set { it[K.noSample] = true }
    suspend fun v6Upgraded(): Boolean = store.data.first().typed(K.v6) ?: false
    suspend fun markV6Upgraded() = set { it[K.v6] = true }
    suspend fun lastRollDay(): String? = store.data.first().typed(K.roll)
    suspend fun lastRollDay(d: String) = set { it[K.roll] = d }
    suspend fun wrappedOn(d: String) = set { it[K.wrapped] = d }
    suspend fun quietSleep(v: Boolean) = set { it[K.quietSleep] = v }
    suspend fun lastExport(ms: Long) = set { it[K.lastExport] = ms }
    suspend fun historyFrom(day: String) = set { it[K.historyFrom] = day }

    /** Every setting as JSON with its type, for a backup file. */
    suspend fun toJson(): org.json.JSONObject {
        val o = org.json.JSONObject()
        store.data.first().asMap().forEach { (k, v) ->
            val t = when (v) { is Boolean -> "b"; is Int -> "i"; is Long -> "l"; is String -> "s"; is Float -> "f"; is Double -> "d"; else -> return@forEach }
            o.put(k.name, org.json.JSONObject().put("t", t).put("v", v))
        }
        return o
    }
    /** Replaces every setting with the ones in [o] (from [toJson]). All or nothing: a bad file changes nothing. */
    suspend fun fromJson(o: org.json.JSONObject) { val apply = decode(o); set { p -> p.clear(); apply(p) } }
    /**
     * Reads a settings file without changing anything; throws when it can't be read. An import checks it before it
     * touches the database (F-DAT-05: a bad file used to fail after the data had already been replaced).
     */
    fun check(o: org.json.JSONObject) { decode(o) }
    private fun decode(o: org.json.JSONObject): (MutablePreferences) -> Unit {
        // every value read now (a bad one throws here), written later in one edit
        val sets = mutableListOf<(MutablePreferences) -> Unit>()
        for (k in o.keys()) {
            val e = o.getJSONObject(k)
            when (e.getString("t")) {
                "b" -> { val v = e.getBoolean("v"); sets += { p -> p[booleanPreferencesKey(k)] = v } }
                "i" -> { val v = e.getInt("v"); sets += { p -> p[intPreferencesKey(k)] = v } }
                "l" -> { val v = e.getLong("v"); sets += { p -> p[longPreferencesKey(k)] = v } }
                "s" -> { val v = e.getString("v"); sets += { p -> p[stringPreferencesKey(k)] = v } }
                "f" -> { val v = e.getDouble("v").toFloat(); sets += { p -> p[floatPreferencesKey(k)] = v } }
                "d" -> { val v = e.getDouble("v"); sets += { p -> p[doublePreferencesKey(k)] = v } }
            }
        }
        return { p -> sets.forEach { it(p) } }
    }
    suspend fun lastGlass(day: String, minute: Int) = set { it[K.lastGlass] = "$day|$minute" }
    suspend fun name(v: String) = set { it[K.name] = v }
    suspend fun waterInterval(v: Int) = set { it[K.wi] = v }
    suspend fun wake(v: String) = set { it[K.wake] = v }
    suspend fun sleepTime(v: String) = set { it[K.slp] = v }
    suspend fun notifications(v: Boolean) = set { it[K.notif] = v }
    suspend fun sleeping(v: Boolean, start: Long) = set { it[K.sleeping] = v; it[K.ss] = start }
    suspend fun widgetAlpha(v: Int) = set { it[K.wbg] = v.coerceIn(0, 100) }
    // 1.1.0
    suspend fun theme(v: Theme) = set { it[K.theme] = v.key }
    suspend fun glassMl(v: Int) = set { it[K.glass] = v }
    suspend fun dayTypesOn(v: Boolean) = set { it[K.dtOn] = v }
    suspend fun usualWeek(v: List<String?>) = set { it[K.usual] = encodeWeek(v) }
    suspend fun welcome(done: Boolean, answers: List<String>) = set { it[K.wDone] = done; it[K.wAns] = answers.joinToString(",") }
    suspend fun trackSleepWork(v: Boolean) = set { it[K.track] = v }
    suspend fun morning(on: Boolean, at: String?, parts: Set<BriefPart>) = set {
        it[K.mOn] = on; if (at == null) it.remove(K.mAt) else it[K.mAt] = at; it[K.mParts] = parts.joinToString(",") { p -> p.key } }
    suspend fun wrapUp(on: Boolean, at: String?) = set { it[K.eOn] = on; if (at == null) it.remove(K.eAt) else it[K.eAt] = at }
    suspend fun beforeBed(on: Boolean, minutes: Int) = set { it[K.bOn] = on; it[K.bMin] = minutes }
    suspend fun live(lock: Boolean, late: Boolean) = set { it[K.lLock] = lock; it[K.lLate] = late }
    suspend fun exactMedAlarms(v: Boolean) = set { it[K.exact] = v }
    suspend fun widgetSetup(id: Int): WidgetSetup = decodeWidget(store.data.first().typed(K.widget(id)))
    suspend fun widgetSetup(id: Int, w: WidgetSetup) = set { it[K.widget(id)] = encodeWidget(w) }
    suspend fun removeWidget(id: Int) = set { it.remove(K.widget(id)) }

    companion object {
        /** Seven slots, Sunday first, "|"-separated; an empty slot = none. Kind ids never contain "|". */
        internal fun encodeWeek(w: List<String?>) = (0..6).joinToString("|") { w.getOrNull(it) ?: "" }
        internal fun decodeWeek(s: String?): List<String?> {
            val p = s?.split('|') ?: return List(7) { null }
            return (0..6).map { p.getOrNull(it)?.ifEmpty { null } }
        }
        /** "show=a,b;r=id1,id2;done=hide" (ids never contain "," or ";"). Older "rows=" and "add=" parts are ignored. */
        internal fun encodeWidget(w: WidgetSetup) =
            "show=${w.show.sorted().joinToString(",")};r=${w.routines.joinToString(",")};done=${w.doneRoutines}"
        internal fun decodeWidget(s: String?): WidgetSetup {
            if (s == null) return WidgetSetup()
            val m = s.split(';').mapNotNull { it.split('=', limit = 2).takeIf { p -> p.size == 2 } }.associate { it[0] to it[1] }
            fun list(k: String) = m[k]?.split(',')?.filter { it.isNotEmpty() }
            val d = WidgetSetup()
            return WidgetSetup(list("show")?.toSet() ?: d.show, list("r") ?: d.routines,
                m["done"]?.takeIf { it == "hide" || it == "dim" } ?: d.doneRoutines)
        }
    }
}
