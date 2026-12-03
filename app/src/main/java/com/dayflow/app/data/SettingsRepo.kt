package com.dayflow.app.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** The user's settings (DataStore). [store] is opened by [Repo.setup]; its setters write one setting each. */
object SettingsRepo {
    lateinit var store: PrefsStore
    val flow: Flow<Prefs> get() = store.flow
    /** The settings right now. */
    suspend fun current(): Prefs = store.flow.first()

    /*
     * Settings that change more than the setting itself (A3). Plain settings are written with [store]'s setters;
     * reminders and widgets follow them by themselves (the watcher in DayflowApp, B4).
     */
    /** The Profile wake-up time; "I woke up" follows it. */
    suspend fun setWake(hhmm: String) { store.wake(hhmm); RoutineRepo.syncUsualTime("wake", hhmm) }
    /** The Profile sleep time; "Going to sleep" follows it. */
    suspend fun setSleep(hhmm: String) { store.sleepTime(hhmm); RoutineRepo.syncUsualTime("sleep", hhmm) }
}
