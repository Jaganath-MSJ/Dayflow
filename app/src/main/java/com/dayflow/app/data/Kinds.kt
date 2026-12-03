package com.dayflow.app.data

import androidx.room.TypeConverter

/*
 * Typed values that used to be bare strings ("tick", "daily"…) — ISS-36. The database still stores the same
 * text ([db]), through [Converters], so the schema and existing data are unchanged. An unknown stored value
 * falls back to the first entry instead of crashing.
 */

/** Tick = done or not; Count = a number toward [Habit.goal]. */
enum class HabitType(val db: String) {
    Tick("tick"), Count("count");
    companion object { fun of(s: String) = entries.firstOrNull { it.db == s } ?: Tick }
}

enum class TaskKind(val db: String) {
    Note("note"), Checklist("checklist");
    companion object { fun of(s: String) = entries.firstOrNull { it.db == s } ?: Note }
}

enum class Repeat(val db: String) {
    None("none"), Daily("daily"), Weekdays("weekdays");
    companion object { fun of(s: String) = entries.firstOrNull { it.db == s } ?: None }
}

/** A daily routine, or a checklist for a place (market, gym…). */
enum class RoutineType(val db: String) {
    Routine("routine"), Place("place");
    companion object { fun of(s: String) = entries.firstOrNull { it.db == s } ?: Routine }
}

class Converters {
    @TypeConverter fun habitType(v: HabitType) = v.db
    @TypeConverter fun habitType(s: String) = HabitType.of(s)
    @TypeConverter fun taskKind(v: TaskKind) = v.db
    @TypeConverter fun taskKind(s: String) = TaskKind.of(s)
    @TypeConverter fun repeat(v: Repeat) = v.db
    @TypeConverter fun repeat(s: String) = Repeat.of(s)
    @TypeConverter fun momentType(v: RoutineType) = v.db
    @TypeConverter fun momentType(s: String) = RoutineType.of(s)
}
