package com.chronos.reminder

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class ChronosApp : Application() {

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            REMINDERS_CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = getString(R.string.notification_channel_description)
            enableLights(true)
            lightColor = 0xFFC47A3A.toInt() // AccentOrange
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

        // Separate, so routines can be silenced without touching reminders
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                ROUTINES_CHANNEL_ID,
                getString(R.string.routines_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = getString(R.string.routines_channel_description) },
        )

        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                ROUTINE_SUMMARY_CHANNEL_ID,
                getString(R.string.routines_recap_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = getString(R.string.routines_recap_channel_description) },
        )
    }

    companion object {
        const val REMINDERS_CHANNEL_ID = "chronos_reminders"
        const val ROUTINES_CHANNEL_ID = "chronos_routines"
        const val ROUTINE_SUMMARY_CHANNEL_ID = "chronos_routine_summary"
    }
}
