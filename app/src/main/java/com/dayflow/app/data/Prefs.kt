package com.dayflow.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.ds by preferencesDataStore("dayflow_settings")
/** A separate settings file for instrumented tests, so running them never resets the user's settings (ISS-33). */
private val Context.testDs by preferencesDataStore("dayflow_settings_test")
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
 * How one home-screen widget is set up when added (RELEASE_1.1.0 §12). [show] and [rows] are for Today,
 * [waterAdd] for Water ("glass", "500" or "1000" ml). Routines: [routines] are the picked ids (none = all of today's),
 * [doneRoutines] what happens to one finished today: "hide" (the default) or "dim".
 */
data class WidgetSetup(
    val show: Set<String> = setOf("next", "tasks", "habits"),
    val rows: Int = 4,
    val waterAdd: String = "glass",
    val routines: List<String> = emptyList(),
    val doneRoutines: String = "hide",
)

data class Prefs(
    val name: String = "",
    /** 1.0.4 water goal in glasses. Read once by the v6 upgrade; the goal now lives on the water habit, in ml. */
    val waterGoal: Int = 8,
    /** minutes between water reminders, counted from the last glass (60, 90, 120 or 180) */
    val waterInterval: Int = 120,
    /** 1.0.4 water reminder window; replaced in phase 4 by the routine-based window (RELEASE_1.1.0 §11) */
    val waterStart: String = "08:00", val waterEnd: String = "22:00",
    val wake: String = "06:30", val sleep: String = "23:00",
    val quietEnabled: Boolean = false, val quietStart: String = "22:30", val quietEnd: String = "07:00",
    val notifications: Boolean = true, val sound: Boolean = true, val accent: String = "dawn",
    val focusMode: Boolean = false, val reviewEnabled: Boolean = true, val reviewTime: String = "20:00",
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
    /** Minutes since midnight of the last glass on [day], or null. */
    fun lastGlassOn(day: String): Int? = lastGlass?.split('|')?.takeIf { it.size == 2 && it[0] == day }?.get(1)?.toIntOrNull()
}

class PrefsStore(private val store: DataStore<Preferences>) {
    private object K {
        val name = stringPreferencesKey("name"); val wg = intPreferencesKey("wg"); val wi = intPreferencesKey("wi")
        val ws = stringPreferencesKey("ws"); val we = stringPreferencesKey("we")
        val wake = stringPreferencesKey("wake"); val slp = stringPreferencesKey("slp")
        val qe = booleanPreferencesKey("qe"); val qs = stringPreferencesKey("qs"); val qn = stringPreferencesKey("qn")
        val notif = booleanPreferencesKey("notif"); val sound = booleanPreferencesKey("sound")
        val accent = stringPreferencesKey("accent"); val focus = booleanPreferencesKey("focus")
        val re = booleanPreferencesKey("re"); val rt = stringPreferencesKey("rt")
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
        Prefs(p[K.name] ?: "", p[K.wg] ?: 8, p[K.wi] ?: 120, p[K.ws] ?: "08:00", p[K.we] ?: "22:00",
            p[K.wake] ?: "06:30", p[K.slp] ?: "23:00", p[K.qe] ?: false, p[K.qs] ?: "22:30", p[K.qn] ?: "07:00",
            p[K.notif] ?: true, p[K.sound] ?: true, p[K.accent] ?: "dawn", p[K.focus] ?: false,
            p[K.re] ?: true, p[K.rt] ?: "20:00", p[K.sleeping] ?: false, p[K.ss] ?: 0L, p[K.wbg] ?: 100,
            theme = Theme.of(p[K.theme]), glassMl = p[K.glass] ?: 250,
            dayTypesOn = p[K.dtOn] ?: false, usualWeek = decodeWeek(p[K.usual]),
            welcomeDone = p[K.wDone] ?: false, welcomeAnswers = p[K.wAns]?.split(',')?.filter { it.isNotEmpty() } ?: emptyList(),
            trackSleepWork = p[K.track] ?: true,
            morningOn = p[K.mOn] ?: true, morningAt = p[K.mAt],
            morningParts = p[K.mParts]?.let { s -> BriefPart.entries.filter { it.key in s.split(',') }.toSet() } ?: BriefPart.entries.toSet(),
            wrapUpOn = p[K.eOn] ?: true, wrapUpAt = p[K.eAt],
            beforeBedOn = p[K.bOn] ?: true, beforeBedMin = p[K.bMin] ?: 30,
            liveLock = p[K.lLock] ?: true, liveLate = p[K.lLate] ?: true, exactMedAlarms = p[K.exact] ?: false,
            wrappedOn = p[K.wrapped], quietSleep = p[K.quietSleep] ?: true, lastGlass = p[K.lastGlass],
            lastExport = p[K.lastExport] ?: 0L, historyFrom = p[K.historyFrom])
    }
    suspend fun set(b: (MutablePreferences) -> Unit) { store.edit { b(it) } }
    suspend fun clear() = set { it.clear() }
    suspend fun sampleRemoved(): Boolean = store.data.first()[K.noSample] ?: false
    suspend fun markSampleRemoved() = set { it[K.noSample] = true }
    suspend fun v6Upgraded(): Boolean = store.data.first()[K.v6] ?: false
    suspend fun markV6Upgraded() = set { it[K.v6] = true }
    suspend fun lastRollDay(): String? = store.data.first()[K.roll]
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
    /** Replaces every setting with the ones in [o] (from [toJson]). */
    suspend fun fromJson(o: org.json.JSONObject) = set { p ->
        p.clear()
        o.keys().forEach { k -> val e = o.getJSONObject(k)
            when (e.getString("t")) {
                "b" -> p[booleanPreferencesKey(k)] = e.getBoolean("v"); "i" -> p[intPreferencesKey(k)] = e.getInt("v")
                "l" -> p[longPreferencesKey(k)] = e.getLong("v"); "s" -> p[stringPreferencesKey(k)] = e.getString("v")
                "f" -> p[floatPreferencesKey(k)] = e.getDouble("v").toFloat(); "d" -> p[doublePreferencesKey(k)] = e.getDouble("v")
            }
        }
    }
    suspend fun lastGlass(day: String, minute: Int) = set { it[K.lastGlass] = "$day|$minute" }
    suspend fun name(v: String) = set { it[K.name] = v }
    suspend fun waterGoal(v: Int) = set { it[K.wg] = v }
    suspend fun waterInterval(v: Int) = set { it[K.wi] = v }
    suspend fun waterStart(v: String) = set { it[K.ws] = v }
    suspend fun waterEnd(v: String) = set { it[K.we] = v }
    suspend fun wake(v: String) = set { it[K.wake] = v }
    suspend fun sleepTime(v: String) = set { it[K.slp] = v }
    suspend fun quietEnabled(v: Boolean) = set { it[K.qe] = v }
    suspend fun quietStart(v: String) = set { it[K.qs] = v }
    suspend fun quietEnd(v: String) = set { it[K.qn] = v }
    suspend fun notifications(v: Boolean) = set { it[K.notif] = v }
    suspend fun sound(v: Boolean) = set { it[K.sound] = v }
    suspend fun accent(v: String) = set { it[K.accent] = v }
    suspend fun focus(v: Boolean) = set { it[K.focus] = v }
    suspend fun reviewEnabled(v: Boolean) = set { it[K.re] = v }
    suspend fun reviewTime(v: String) = set { it[K.rt] = v }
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
    suspend fun widgetSetup(id: Int): WidgetSetup = decodeWidget(store.data.first()[K.widget(id)])
    suspend fun widgetSetup(id: Int, w: WidgetSetup) = set { it[K.widget(id)] = encodeWidget(w) }
    suspend fun removeWidget(id: Int) = set { it.remove(K.widget(id)) }

    companion object {
        /** Seven slots, Sunday first, "|"-separated; an empty slot = none. Kind ids never contain "|". */
        internal fun encodeWeek(w: List<String?>) = (0..6).joinToString("|") { w.getOrNull(it) ?: "" }
        internal fun decodeWeek(s: String?): List<String?> {
            val p = s?.split('|') ?: return List(7) { null }
            return (0..6).map { p.getOrNull(it)?.ifEmpty { null } }
        }
        /** "show=a,b;rows=4;add=glass;r=id1,id2" (ids never contain "," or ";"). */
        internal fun encodeWidget(w: WidgetSetup) =
            "show=${w.show.sorted().joinToString(",")};rows=${w.rows};add=${w.waterAdd};r=${w.routines.joinToString(",")};done=${w.doneRoutines}"
        internal fun decodeWidget(s: String?): WidgetSetup {
            if (s == null) return WidgetSetup()
            val m = s.split(';').mapNotNull { it.split('=', limit = 2).takeIf { p -> p.size == 2 } }.associate { it[0] to it[1] }
            fun list(k: String) = m[k]?.split(',')?.filter { it.isNotEmpty() }
            val d = WidgetSetup()
            return WidgetSetup(list("show")?.toSet() ?: d.show, m["rows"]?.toIntOrNull() ?: d.rows, m["add"] ?: d.waterAdd, list("r") ?: d.routines,
                m["done"]?.takeIf { it == "hide" || it == "dim" } ?: d.doneRoutines)
        }
    }
}
