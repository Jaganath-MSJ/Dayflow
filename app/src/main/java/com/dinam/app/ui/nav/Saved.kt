package com.dinam.app.ui.nav

/*
 * The back stack and the open sheet as plain strings, so they can go in the ViewModel's SavedStateHandle and come
 * back after Android stops the app in the background (A5). One string per route: its name, then its arguments,
 * separated by a unit separator (ids never contain it). Unknown or damaged entries are dropped on the way back.
 */
private const val SEP = '\u001F'
private fun enc(vararg parts: String?) = parts.joinToString(SEP.toString()) { it ?: "" }
private fun String.orNull() = ifEmpty { null }

fun Route.saved(): String = when (this) {
    is Route.Tab -> enc("tab", name)
    Route.Settings -> enc("settings")
    is Route.SettingsPage -> enc("settings-page", page.name)
    Route.Runner -> enc("runner")
    is Route.RunDone -> enc("run-done", runId)
    is Route.HabitPage -> enc("habit", id)
    is Route.RoutineEdit -> enc("routine-edit", id)
    is Route.TaskEdit -> enc("task-edit", id, date)
    Route.WrapUp -> enc("wrap-up")
    is Route.MedEdit -> enc("med-edit", id)
    Route.Welcome -> enc("welcome")
    Route.Privacy -> enc("privacy")
    Route.Licences -> enc("licences")
}

fun routeOf(s: String): Route? {
    val p = s.split(SEP); fun arg(i: Int) = p.getOrNull(i).orEmpty()
    return runCatching {
        when (p[0]) {
            "tab" -> Route.Tab.valueOf(arg(1))
            "settings" -> Route.Settings
            "settings-page" -> Route.SettingsPage(SettingsSection.valueOf(arg(1)))
            "runner" -> Route.Runner
            "run-done" -> Route.RunDone(arg(1))
            "habit" -> Route.HabitPage(arg(1))
            "routine-edit" -> Route.RoutineEdit(arg(1).orNull())
            "task-edit" -> Route.TaskEdit(arg(1).orNull(), arg(2).orNull())
            "wrap-up" -> Route.WrapUp
            "med-edit" -> Route.MedEdit(arg(1).orNull())
            "welcome" -> Route.Welcome
            "privacy" -> Route.Privacy
            "licences" -> Route.Licences
            else -> null
        }
    }.getOrNull()
}

fun UiSheet.saved(): String = when (this) {
    UiSheet.WaterAmount -> enc("water")
    is UiSheet.Kind -> enc("kind", date)
    is UiSheet.Habit -> enc("habit", id)
    is UiSheet.TaskView -> enc("task", id, canEdit.toString())
    UiSheet.FixYesterday -> enc("fix-yesterday")
    is UiSheet.KindEdit -> enc("kind-edit", id)
    UiSheet.KindPresets -> enc("kind-presets")
}

fun sheetOf(s: String): UiSheet? {
    val p = s.split(SEP); fun arg(i: Int) = p.getOrNull(i).orEmpty()
    return when (p[0]) {
        "water" -> UiSheet.WaterAmount
        "kind" -> UiSheet.Kind(arg(1))
        "habit" -> UiSheet.Habit(arg(1).orNull())
        "task" -> UiSheet.TaskView(arg(1), arg(2).toBoolean())
        "fix-yesterday" -> UiSheet.FixYesterday
        "kind-edit" -> UiSheet.KindEdit(arg(1).orNull())
        "kind-presets" -> UiSheet.KindPresets
        else -> null
    }
}

/** A saved back stack, or just Today when there's nothing usable (the bottom is always a tab). */
fun backStackOf(saved: List<String>?): List<Route> =
    saved.orEmpty().mapNotNull(::routeOf).takeIf { it.firstOrNull() is Route.Tab } ?: listOf(Route.Tab.Today)
