package com.dayflow.app.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** The user's settings (DataStore). [store] is opened by [Repo.setup]; its setters write one setting each. */
object SettingsRepo {
    lateinit var store: PrefsStore
    val flow: Flow<Prefs> get() = store.flow
    /** The settings right now. */
    suspend fun current(): Prefs = store.flow.first()
}
