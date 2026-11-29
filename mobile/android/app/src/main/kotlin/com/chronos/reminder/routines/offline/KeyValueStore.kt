package com.chronos.reminder.routines.offline

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

// A tiny persisted store, behind an interface so the queue is testable
interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

@Singleton
class PreferencesKeyValueStore @Inject constructor(
    @ApplicationContext context: Context,
) : KeyValueStore {
    private val preferences = context.getSharedPreferences("chronos_routines", Context.MODE_PRIVATE)

    override fun get(key: String): String? = preferences.getString(key, null)

    // commit, not apply: an answer given from a notification must be on disk
    // before the process can be killed
    override fun put(key: String, value: String?) {
        val editor = preferences.edit()
        if (value == null) editor.remove(key) else editor.putString(key, value)
        editor.commit()
    }
}
