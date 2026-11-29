package com.chronos.reminder.routines.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.chronos.reminder.routines.offline.PendingAnswer
import com.chronos.reminder.routines.offline.RoutineOutbox
import com.chronos.reminder.routines.offline.SubmitOutcome
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

// Handles the buttons of a routine notification without opening the app. There
// is deliberately no "exceptional skip" here.
@AndroidEntryPoint
class RoutineActionReceiver : BroadcastReceiver() {

    @Inject
    lateinit var outbox: RoutineOutbox

    @Inject
    lateinit var notifications: RoutineNotifications

    override fun onReceive(context: Context, intent: Intent) {
        val push = RoutinePush.decode(intent.getStringExtra(EXTRA_PUSH)) ?: return
        val id = intent.getIntExtra(EXTRA_NOTIFICATION_ID, push.defaultNotificationId)
        val option = intent.getStringExtra(EXTRA_OPTION)

        val answers: List<PendingAnswer> = when (intent.action) {
            ACTION_LATER -> {
                notifications.show(push, id, choosingLater = true, silent = true)
                return
            }
            ACTION_DONE -> push.items.map { outbox.answer(it.slotId, it.day, "done") }
            ACTION_SKIP -> push.items.map { outbox.answer(it.slotId, it.day, "skipped") }
            ACTION_SNOOZE -> option?.let { chosen -> push.items.map { outbox.snooze(it.slotId, it.day, chosen) } }
                ?: return
            else -> return
        }
        notifications.cancel(id)

        val result = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val outcomes = outbox.submit(answers)
                if (outcomes.any { it is SubmitOutcome.Rejected }) {
                    notifications.showRefused()
                } else if (intent.action == ACTION_SNOOZE && SubmitOutcome.Queued in outcomes) {
                    notifications.showOfflineSnooze()
                }
            } finally {
                result.finish()
            }
        }
    }

    companion object {
        const val ACTION_DONE = "com.chronos.reminder.ROUTINE_DONE"
        const val ACTION_SKIP = "com.chronos.reminder.ROUTINE_SKIP"
        const val ACTION_LATER = "com.chronos.reminder.ROUTINE_LATER"
        const val ACTION_SNOOZE = "com.chronos.reminder.ROUTINE_SNOOZE"
        const val EXTRA_PUSH = "routine_push"
        const val EXTRA_NOTIFICATION_ID = "routine_notification_id"
        const val EXTRA_OPTION = "routine_option"
    }
}
