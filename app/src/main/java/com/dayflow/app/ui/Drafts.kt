package com.dayflow.app.ui

import androidx.compose.runtime.saveable.Saver
import com.dayflow.app.data.*
import org.json.JSONArray
import org.json.JSONObject

/*
 * Savers for the editors' drafts (A5): a half-typed task, routine, medicine or habit survives Android stopping the
 * app in the background, not only rotation. Rows are saved as JSON text, the same encoding plan history uses.
 */

private fun <T : Any> jsonSaver(toJson: (T) -> String, of: (String) -> T): Saver<T, String> = Saver(save = { toJson(it) }, restore = { of(it) })
/** The same saver for a draft that is null until the person changes something. */
fun <T : Any> Saver<T, String>.nullable(): Saver<T?, String> = let { inner ->
    Saver(save = { v -> v?.let { with(inner) { save(it) } } ?: "" }, restore = { s -> s.ifEmpty { null }?.let { inner.restore(it) } })
}

val TaskDraftSaver = jsonSaver(Task::toJson, ::taskOf)
val RoutineDraftSaver = jsonSaver(Routine::toJson, ::routineOf)
val HabitDraftSaver = jsonSaver(Habit::toJson, ::habitOf)
val MedicineDraftSaver = jsonSaver<Medicine>(
    { m -> JSONObject().put("id", m.id).put("name", m.name).put("dose", m.dose).put("snoozeMin", m.snoozeMin)
        .put("overrideQuiet", m.overrideQuiet).put("enabled", m.enabled).put("createdAt", m.createdAt).toString() },
    { s -> JSONObject(s).run { Medicine(getString("id"), getString("name"), getString("dose"), getInt("snoozeMin"),
        getBoolean("overrideQuiet"), getBoolean("enabled"), getLong("createdAt")) } })

/** A list of small draft rows (checklist items, routine steps, dose times), each saved as its fields. */
fun <T> rowsSaver(fields: (T) -> List<String>, of: (List<String>) -> T): Saver<List<T>, String> = Saver(
    save = { l -> JSONArray(l.map { r -> JSONArray(fields(r)) }).toString() },
    restore = { s -> JSONArray(s).let { a -> (0 until a.length()).map { i -> a.getJSONArray(i).let { r -> of((0 until r.length()).map(r::getString)) } } } })

val TimesDraftSaver = rowsSaver<String>({ listOf(it) }, { it[0] })
