package com.dinam.app

import androidx.core.graphics.toColorInt
import androidx.compose.ui.graphics.Color
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.UUID

/** Logs a handled error (A6): nothing is swallowed without a trace in `adb logcat -s Dinam`. */
// runCatching: in JVM unit tests android.util.Log isn't there, and logging must never be what fails
fun logError(what: String, e: Throwable) { runCatching { android.util.Log.w("Dinam", what, private(e)) } }

/**
 * [e] as it may go into the log. A JSON parsing error's message quotes the text it read, which can be a whole
 * settings file with the person's name (TC-SEC-013), so its message is left out; the type and stack trace stay.
 */
internal fun private(e: Throwable): Throwable {
    if (generateSequence(e) { it.cause }.take(10).none { it is org.json.JSONException }) return e
    return Exception("${e.javaClass.name} (message hidden: it can quote personal data)").apply { stackTrace = e.stackTrace }
}

fun uid(): String = UUID.randomUUID().toString().take(18)
fun pad(n: Int) = if (n < 10) "0$n" else "$n"
/**
 * The app's clock. Everything that asks "what time is it" goes through [nowMs]; tests set [AppClock.now] (e.g. to
 * 01:00, to check the hours before the app day ends at 4 am).
 */
object AppClock { @Volatile var now: () -> Long = { System.currentTimeMillis() } }
fun nowMs() = AppClock.now()
/*
 * Dates and times: java.time only (C2), always through the app clock and the phone's time zone. Days are stored as
 * "yyyy-MM-dd" (LocalDate.toString()), times of day as minutes since midnight or "HH:mm".
 */
/** The routine [ms] as the phone's local date and time. */
fun localOf(ms: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())
/** Now, by the app clock, as the phone's local date and time. */
fun nowLocal(): LocalDateTime = localOf(nowMs())
/** The calendar day. For the day the person is living (Today, habits, water, tasks) use routineDay(), which ends at 4 am. */
fun today(): String = nowLocal().toLocalDate().toString()
/** The first routine of [date] ("yyyy-MM-dd"), in ms. */
fun startOfDayMs(date: String): Long = LocalDate.parse(date).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
/** Minutes since midnight for "HH:mm", or null if blank/malformed (user-entered times are free text). */
fun tmin(t: String?): Int? {
    val p = t?.trim()?.split(":") ?: return null
    if (p.size != 2) return null
    val h = p[0].toIntOrNull() ?: return null; val m = p[1].toIntOrNull() ?: return null
    return if (h in 0..23 && m in 0..59) h * 60 + m else null
}
/** "HH:mm" for minutes since midnight; wraps, so 1500 is "01:00" and -30 is "23:30". */
fun hhmm(minutes: Int): String { val m = ((minutes % 1440) + 1440) % 1440; return "${pad(m / 60)}:${pad(m % 60)}" }
/** Minutes since midnight of the routine [ms] (phone time zone). */
fun minuteOfDay(ms: Long): Int = localOf(ms).let { it.hour * 60 + it.minute }
/** Sorts after every real time of day: "no time set" goes last. */
const val NO_TIME = 9999
/** 12:00, minutes since midnight. */
const val NOON = 720
/** Canonical "HH:mm" for a valid time string, else null. */
fun normTime(t: String?): String? = tmin(t)?.let(::hhmm)
/** Minutes since midnight now, by the app clock. */
fun nowMin(): Int = minuteOfDay(nowMs())
fun fmtMin(m: Int) = fmtT(hhmm(m))
/**
 * [minutes] since midnight as the phone shows time: 12 or 24 hour, in the phone's language (ISS-31). For screens
 * and notifications alike.
 */
fun fmtClock(ctx: android.content.Context, minutes: Int): String {
    val m = ((minutes % 1440) + 1440) % 1440
    val skeleton = if (android.text.format.DateFormat.is24HourFormat(ctx)) "Hm" else "hm"
    val pattern = android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton)
    return java.time.LocalTime.of(m / 60, m % 60).format(java.time.format.DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
}
fun fmtT(t: String?): String {
    if (t.isNullOrBlank()) return ""
    val mins = tmin(t) ?: return t
    var h = mins / 60; val m = mins % 60
    val ap = if (h >= 12) "PM" else "AM"; h %= 12; if (h == 0) h = 12
    return "$h:${pad(m)} $ap"
}
/** "750 ml", or "1.25 L" from 1 L up. */
fun fmtMl(ml: Int): String = if (ml >= 1000) litres(ml) + " L" else "$ml ml"
/** ml as litres without trailing zeros: 1250 → "1.25", 2000 → "2", 750 → "0.75". */
fun litres(ml: Int): String = String.format(Locale.US, "%.2f", ml / 1000.0).trimEnd('0').trimEnd('.')
fun fmtDur(min: Int) = "${min/60}h ${pad(min%60)}m"
fun col(hex: String): Color = Color(hex.toColorInt())
fun colA(hex: String, a: Float): Color = col(hex).copy(alpha = a)
fun norm(s: String) = s.lowercase(Locale.US).replace(Regex("[^a-z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()
fun titleCase(s: String) = s.split(" ").joinToString(" ") { if (it.isEmpty()) it else it[0].uppercase() + it.substring(1) }
fun csv(l: List<String>) = l.joinToString("|")
fun uncsv(s: String) = if (s.isBlank()) emptyList() else s.split("|").filter { it.isNotBlank() }
val PALETTE = listOf("#FFB347","#39D0D8","#8B7BFF","#4ADE80","#5EA8FF","#FF5D73","#F472B6","#FF8A5C")
val EMOJIS = listOf("💧","🏋️","🚶","📖","🧘","🌙","🌅","🏢","🏡","🛒","💊","📚","🎒","🍎","🥗","🦷","☀️","🌳","🧺","💻","📞","✍️","🎵","🙏","🧹","🏃","🌿","🔑","💼","🍳","🛏️","✨")
val DOW = listOf("S","M","T","W","T","F","S")
val DOWFULL = listOf("Sun","Mon","Tue","Wed","Thu","Fri","Sat")

/**
 * A typed date as yyyy-MM-dd, or null if it can't be read. Year-first (2026-11-5, 2026/11/05) or day-first
 * (16/11/2026, 16-11-26, 16.11.2026 — day/month order, as written in India). Impossible dates (31/02) → null.
 */
fun normDate(s: String?): String? {
    val p = s?.trim()?.split('-', '/', '.', ' ')?.filter { it.isNotEmpty() } ?: return null
    if (p.size != 3) return null
    val n = p.map { it.toIntOrNull() ?: return null }
    val (y, m, d) = when {
        p[0].length == 4 -> Triple(n[0], n[1], n[2])
        p[2].length == 4 -> Triple(n[2], n[1], n[0])
        p[2].length == 2 -> Triple(2000 + n[2], n[1], n[0])
        else -> return null
    }
    return try { java.time.LocalDate.of(y, m, d).toString() } catch (e: java.time.DateTimeException) { null }
}
/** "Thu, Nov 20" for a yyyy-MM-dd date (the raw text if it isn't one). */
fun fmtDate(s: String?): String =
    normDate(s)?.let { java.time.LocalDate.parse(it).format(java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)) } ?: (s ?: "")
