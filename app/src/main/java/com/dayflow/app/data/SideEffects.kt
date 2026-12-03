package com.dayflow.app.data

/**
 * What a write in data/ needs from outside it: widgets, notifications and alarms (A2). data/ only knows this
 * interface; [com.dayflow.app.DayflowApp] sets the Android one at start-up, and JVM tests keep the no-op, so the
 * data layer doesn't depend on the widget or notify packages.
 */
interface SideEffects {
    /** Refreshes the widgets and re-plans reminders after writes (run by [Repo.touch]'s background job). */
    suspend fun afterWrite()
    /** Removes the posted reminder [key] (it was done in the app). */
    fun cancelReminder(key: String)
    /** Runs a reminder pass [minutes] from now for [key] (a snooze is shorter than the 15-minute safety net). */
    fun wakeLater(key: String, minutes: Int)

    /** Nothing outside the database: the default until the app sets its own, and for tests. */
    object None : SideEffects {
        override suspend fun afterWrite() {}
        override fun cancelReminder(key: String) {}
        override fun wakeLater(key: String, minutes: Int) {}
    }
}
