package com.dayflow.app.rules

/*
 * The welcome screens' starting plan (RELEASE_1.1.0 §2), from docs/design/dayflow-prototype-6.html (WG, RTPL,
 * TEMPLATES, PRESETS). Times are minutes since midnight; weekdays 0 = Sunday.
 */

/** A routine the plan suggests. [key] is the routine's mkey (wake, sleep, office, home, kids, college, back). */
data class RoutineTemplate(val key: String, val icon: String, val color: String, val name: String, val time: Int,
                           val days: Set<Int>, val steps: List<String>)

/** A habit template (welcome and Add habit). Water has no goal here: it uses the water settings. */
data class HabitTemplate(val id: String, val icon: String, val name: String, val count: Boolean, val goal: Int,
                         val unit: String, val days: Set<Int>, val time: Int?)

/** A suggested list of kinds of day. [usual] is Sunday first. */
data class KindPreset(val key: String, val name: String, val kinds: List<SuggestedKind>, val usual: List<String>)
/**
 * A suggested kind of day. [pauses]: routine mkeys and habit template ids paused on it; [keepOnly]: when set, only
 * these stay on (Sick keeps just I woke up and Going to sleep). Items not in the templates stay on.
 */
data class SuggestedKind(val id: String, val icon: String, val name: String, val newPaused: Boolean = false,
                         val pauses: Set<String> = emptySet(), val keepOnly: Set<String>? = null) {
    fun isOn(itemKey: String?): Boolean = when {
        keepOnly != null -> itemKey != null && itemKey in keepOnly
        else -> itemKey == null || itemKey !in pauses
    }
}
private val WORK = setOf("office", "home")
private val SICK = SuggestedKind("sick", "🤒", "Sick", newPaused = true, keepOnly = setOf("wake", "sleep"))

/** A welcome answer ("What fills your days?"). */
data class Answer(val key: String, val icon: String, val name: String, val wake: Int, val sleep: Int,
                  val routines: List<String>, val habits: List<String>, val preset: String, val medicine: Boolean = false)

private val ALL = (0..6).toSet()
private val MON_SAT = (1..6).toSet()
private val MON_FRI = (1..5).toSet()

val ROUTINE_TEMPLATES: Map<String, RoutineTemplate> = listOf(
    RoutineTemplate("wake", "🌅", "#FFB347", "I woke up", DEFAULT_WAKE, ALL,
        listOf("Drink a glass of water", "Brush and freshen up", "5-minute stretch", "Make the bed", "Check today's plan")),
    RoutineTemplate("office", "🏢", "#5EA8FF", "Before office", DEFAULT_OFFICE, MON_FRI,
        listOf("ID card", "Laptop + charger", "Keys and wallet", "Water bottle", "Check today's meetings")),
    RoutineTemplate("home", "🏡", "#4ADE80", "Back home", DEFAULT_HOME, ALL,
        listOf("Wash up", "Log water", "Family time", "Prepare tomorrow's bag")),
    RoutineTemplate("sleep", "🌙", "#8B7BFF", "Going to sleep", DEFAULT_SLEEP, ALL,
        listOf("Phone on charge", "Set alarm", "Review tomorrow", "Lights off", "Gratitude note")),
    RoutineTemplate("kids", "🎒", "#F472B6", "Kids to school", 450, MON_SAT,
        listOf("School bag", "Lunch box", "Water bottle", "ID card", "Homework diary")),
    RoutineTemplate("college", "🎒", "#8B7BFF", "Before college", 510, MON_SAT,
        listOf("ID card", "Notebooks", "Charger", "Water bottle", "Bus pass")),
    RoutineTemplate("back", "🏠", "#4ADE80", "Back from college", 990, MON_SAT,
        listOf("Unpack the bag", "Snack and water", "Plan study time")),
).associateBy { it.key }

val HABIT_TEMPLATES: Map<String, HabitTemplate> = listOf(
    HabitTemplate("water", "💧", "Water", true, 0, "ml", ALL, null),
    HabitTemplate("walk", "🚶", "Morning walk", false, 1, "", ALL, 420),
    HabitTemplate("exercise", "🏋️", "Exercise", true, 30, "minutes", MON_FRI, 1110),
    HabitTemplate("fruit", "🍎", "Eat fruit", false, 1, "", ALL, 960),
    HabitTemplate("study", "📚", "Study", true, 120, "minutes", MON_SAT, 1080),
    HabitTemplate("read", "📖", "Read", true, 20, "pages", MON_SAT, 1260),
    HabitTemplate("meditate", "🧘", "Meditate", true, 10, "minutes", ALL, 405),
    HabitTemplate("pray", "🙏", "Prayer", false, 1, "", ALL, 400),
    HabitTemplate("journal", "✍️", "Journal", false, 1, "", ALL, 1290),
    HabitTemplate("nophone", "📵", "No phone in bed", false, 1, "", ALL, 1350),
    HabitTemplate("floss", "🦷", "Floss", false, 1, "", ALL, 1335),
).associateBy { it.id }

val KIND_PRESETS: Map<String, KindPreset> = listOf(
    KindPreset("office", "Office worker", listOf(SuggestedKind("office", "🏢", "Office"), SuggestedKind("home", "🏡", "Home", pauses = WORK),
        SuggestedKind("holiday", "🌴", "Holiday", pauses = WORK), SICK, SuggestedKind("travel", "🧳", "Travel", pauses = WORK + "walk")),
        listOf("home", "office", "office", "office", "office", "office", "home")),
    KindPreset("student", "Student", listOf(SuggestedKind("college", "🎓", "College"), SuggestedKind("exam", "📝", "Exam", pauses = setOf("walk")),
        SuggestedKind("holiday", "🌴", "Holiday", pauses = WORK + setOf("college", "back")), SICK),
        listOf("holiday", "college", "college", "college", "college", "college", "holiday")),
    KindPreset("homemaker", "Homemaker", listOf(SuggestedKind("home", "🏡", "Home", pauses = WORK), SuggestedKind("guests", "🎉",
        "Guests or festival", pauses = WORK + "read"),
        SICK, SuggestedKind("travel", "🧳", "Travel", pauses = WORK + setOf("walk", "kids"))),
        List(7) { "home" }),
    KindPreset("retired", "Retired", listOf(SuggestedKind("home", "🏡", "Home", pauses = WORK), SuggestedKind("doctor", "🩺", "Doctor visit",
        pauses = WORK + "walk"),
        SICK, SuggestedKind("travel", "🧳", "Travel", pauses = WORK + "walk")),
        List(7) { "home" }),
).associateBy { it.key }

/** The 16 icons a kind of day can have. */
val KIND_EMOJIS = listOf("🏢", "🏡", "💻", "🎓", "📝", "🌴", "🤒", "🧳", "🎉", "🩺", "🛕", "🏋️", "👶", "🌙", "☕", "🚗")

val ANSWERS: Map<String, Answer> = listOf(
    Answer("work", "💼", "Work", 390, 1380, listOf("office", "home"), listOf("walk", "read"), "office"),
    Answer("home", "🏡", "Home and family", 360, 1350, listOf("kids"), listOf("pray", "walk"), "homemaker"),
    Answer("health", "💊", "My health", 360, 1320, emptyList(), listOf("walk", "meditate"), "retired", medicine = true),
    Answer("study", "🎓", "Study", 420, 1410, listOf("college", "back"), listOf("study", "read"), "student"),
).associateBy { it.key }

/** A routine on the plan timeline, with the answer that suggested it ([from] null for wake and sleep). */
data class PlannedRoutine(val key: String, val time: Int, val from: String?)

/** The starting plan shown on step 3. Water is always in [habits]; [preset] is used if day types are turned on. */
data class WelcomePlan(val wake: Int, val sleep: Int, val routines: List<PlannedRoutine>, val habits: List<String>,
                       val medicine: Boolean, val preset: String?)

/** Default times of day, minutes since midnight: wake 06:30, sleep 23:00, Before office 09:00, Back home 18:30. */
const val DEFAULT_WAKE = 390
const val DEFAULT_SLEEP = 1380
const val DEFAULT_OFFICE = 540
const val DEFAULT_HOME = 1110

/**
 * The starting plan for the answers ([answers] in the order picked; the first is the main one, which sets wake
 * and sleep and the suggested kinds). I woke up and Going to sleep are always in. Up to 3 habits come from the
 * answers (in order, no repeats), plus water. With no answers the plan is wake, sleep, water and a walk.
 * [skipped] ("Skip, I'll set it up myself") gives the basic starter plan: wake, sleep and water only.
 */
fun welcomePlan(answers: List<String>, skipped: Boolean = false): WelcomePlan {
    val picked = answers.mapNotNull { ANSWERS[it] }.distinctBy { it.key }
    val main = picked.firstOrNull()
    val wake = main?.wake ?: DEFAULT_WAKE; val sleep = main?.sleep ?: DEFAULT_SLEEP
    val ends = listOf(PlannedRoutine("wake", wake, null)) to PlannedRoutine("sleep", sleep, null)
    if (skipped) return WelcomePlan(wake, sleep, ends.first + ends.second, listOf("water"), medicine = false, preset = null)
    val mid = mutableListOf<PlannedRoutine>()
    picked.forEach { a -> a.routines.forEach { k ->
        if (mid.none { it.key == k }) ROUTINE_TEMPLATES[k]?.let { mid += PlannedRoutine(k, it.time, a.key) } } }
    val habits = picked.flatMap { it.habits }.distinct().ifEmpty { listOf("walk") }.take(3)
    return WelcomePlan(wake, sleep, ends.first + mid.sortedBy { it.time } + ends.second, listOf("water") + habits,
        medicine = picked.any { it.medicine }, preset = main?.preset)
}
