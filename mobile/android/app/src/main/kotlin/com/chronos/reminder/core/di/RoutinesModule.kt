package com.chronos.reminder.core.di

import com.chronos.reminder.routines.offline.JobSyncScheduler
import com.chronos.reminder.routines.offline.KeyValueStore
import com.chronos.reminder.routines.offline.PreferencesKeyValueStore
import com.chronos.reminder.routines.offline.SyncScheduler
import com.chronos.reminder.routines.push.RoutineNotificationCenter
import com.chronos.reminder.routines.push.RoutineNotifications
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class RoutinesModule {

    @Binds
    abstract fun bindKeyValueStore(store: PreferencesKeyValueStore): KeyValueStore

    @Binds
    abstract fun bindSyncScheduler(scheduler: JobSyncScheduler): SyncScheduler

    @Binds
    abstract fun bindNotificationCenter(notifications: RoutineNotifications): RoutineNotificationCenter
}
