package com.chronos.reminder.notifications

import com.chronos.reminder.core.storage.TokenStore
import com.chronos.reminder.routines.push.RoutineNotifications
import com.chronos.reminder.routines.push.RoutinePush
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class ChronosFcmService : FirebaseMessagingService() {

    @Inject
    lateinit var fcmTokenManager: FcmTokenManager

    @Inject
    lateinit var notificationHelper: NotificationHelper

    @Inject
    lateinit var routineNotifications: RoutineNotifications

    @Inject
    lateinit var tokenStore: TokenStore

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        serviceScope.launch { fcmTokenManager.registerToken(token) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        when (message.data["type"]) {
            RoutinePush.TYPE, RoutinePush.SUMMARY_TYPE -> {
                if (tokenStore.getToken() != null) {
                    RoutinePush.fromData(message.data)?.let { routineNotifications.show(it) }
                }
                return
            }
            RoutinePush.DISMISS_TYPE -> {
                routineNotifications.dismiss(RoutinePush.dismissKeys(message.data))
                return
            }
        }
        val body = message.data["message"]
            ?: message.data["body"]
            ?: message.notification?.body
            ?: return
        notificationHelper.showReminderNotification(
            message = body,
            reminderId = message.data["reminder_id"],
        )
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
