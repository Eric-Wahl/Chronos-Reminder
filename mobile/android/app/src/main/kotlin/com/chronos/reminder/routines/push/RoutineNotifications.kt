package com.chronos.reminder.routines.push

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import com.chronos.reminder.ChronosApp
import com.chronos.reminder.MainActivity
import com.chronos.reminder.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "routine"
private const val EXTRA_PAYLOAD = "routine_payload"
private const val FAILURE_ID = 4202
private const val OFFLINE_ID = 4203

@Singleton
class RoutineNotifications @Inject constructor(
    @ApplicationContext private val context: Context,
) : RoutineNotificationCenter {

    private val manager: NotificationManager
        get() = context.getSystemService(NotificationManager::class.java)

    // Whether anything about routines can be shown: either channel is enough
    override fun areEnabled(): Boolean =
        isChannelEnabled(ChronosApp.ROUTINES_CHANNEL_ID) ||
            isChannelEnabled(ChronosApp.ROUTINE_SUMMARY_CHANNEL_ID)

    fun isChannelEnabled(channel: String): Boolean =
        manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(channel)?.importance != NotificationManager.IMPORTANCE_NONE

    // choosingLater swaps the buttons for the delays: that works without
    // opening the app, and offline
    fun show(
        push: RoutinePush,
        id: Int = push.defaultNotificationId,
        choosingLater: Boolean = false,
        silent: Boolean = false,
    ) {
        if (push.isSummary) {
            showSummary(push, id, silent)
            return
        }
        val now = System.currentTimeMillis()
        val single = push.items.singleOrNull()
        val title = single?.label
            ?: context.getString(R.string.routines_notification_group_title, push.items.size)
        val text = when {
            choosingLater -> context.getString(R.string.routines_notification_later_prompt)
            single != null -> context.getString(R.string.routines_notification_question)
            else -> push.items.joinToString(", ") { it.label }
        }

        val builder = builder(title, text)
            .setContentIntent(openRoutines(id))
            .setOnlyAlertOnce(silent)
            .setSilent(silent)
            .addExtras(android.os.Bundle().apply { putString(EXTRA_PAYLOAD, RoutinePush.encode(push)) })
        // Gone by itself once the routine day is over
        if (push.dayEnd > now) builder.setTimeoutAfter(push.dayEnd - now)
        if (single == null && !choosingLater) {
            val inbox = NotificationCompat.InboxStyle()
            push.items.forEach { inbox.addLine(it.label) }
            builder.setStyle(inbox)
        }

        val later = push.laterChoices(now)
        fun action(label: Int, action: String, option: String? = null) {
            builder.addAction(R.drawable.ic_notification, context.getString(label), broadcast(push, id, action, option))
        }
        when {
            choosingLater -> later.forEach { option ->
                val label = when (option) {
                    "15m" -> R.string.routines_notification_15m
                    "3h" -> R.string.routines_notification_3h
                    else -> R.string.routines_snooze_tonight
                }
                action(label, RoutineActionReceiver.ACTION_SNOOZE, option)
            }
            single != null -> {
                action(R.string.routines_done, RoutineActionReceiver.ACTION_DONE)
                action(R.string.routines_skip, RoutineActionReceiver.ACTION_SKIP)
                if (later.isNotEmpty()) action(R.string.routines_later, RoutineActionReceiver.ACTION_LATER)
            }
            else -> {
                action(R.string.routines_notification_all_done, RoutineActionReceiver.ACTION_DONE)
                builder.addAction(R.drawable.ic_notification, context.getString(R.string.routines_notification_view), openRoutines(id))
            }
        }
        manager.notify(TAG, id, builder.build())
    }

    private fun showSummary(push: RoutinePush, id: Int, silent: Boolean) {
        val title = if (push.total > 0) {
            context.getString(R.string.routines_recap_title_counts, push.validated, push.total)
        } else {
            context.getString(R.string.routines_recap_title)
        }
        val names = push.items.joinToString(", ") { it.label } + if (push.more > 0) " +${push.more}" else ""
        val text = if (push.items.isEmpty()) {
            context.getString(R.string.routines_recap_complete)
        } else {
            context.getString(R.string.routines_recap_open, names)
        }

        val builder = builder(title, text, ChronosApp.ROUTINE_SUMMARY_CHANNEL_ID)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openRoutines(id))
            .setOnlyAlertOnce(silent)
            .setSilent(silent)
            .addExtras(android.os.Bundle().apply { putString(EXTRA_PAYLOAD, RoutinePush.encode(push)) })
        val now = System.currentTimeMillis()
        if (push.dayEnd > now) builder.setTimeoutAfter(push.dayEnd - now)
        if (push.items.isNotEmpty()) {
            // "All done" must not leave out routines the push couldn't list
            if (push.more == 0) {
                builder.addAction(
                    R.drawable.ic_notification,
                    context.getString(R.string.routines_notification_all_done),
                    broadcast(push, id, RoutineActionReceiver.ACTION_DONE, null),
                )
            }
            builder.addAction(R.drawable.ic_notification, context.getString(R.string.routines_notification_view), openRoutines(id))
        }
        manager.notify(TAG, id, builder.build())
    }

    fun cancel(id: Int) = manager.cancel(TAG, id)

    // Answered elsewhere: drop those lines, and the notification once empty
    override fun dismiss(keys: Set<String>) {
        activeRoutineNotifications().forEach { (id, notification) ->
            val push = RoutinePush.decode(notification.extras.getString(EXTRA_PAYLOAD)) ?: return@forEach
            val remaining = push.without(keys)
            when {
                remaining.items.size == push.items.size -> Unit
                remaining.items.isEmpty() -> cancel(id)
                else -> show(remaining, id, silent = true)
            }
        }
    }

    override fun cancelAll() {
        activeRoutineNotifications().forEach { (id, _) -> cancel(id) }
        manager.cancel(FAILURE_ID)
        manager.cancel(OFFLINE_ID)
    }

    private fun activeRoutineNotifications(): List<Pair<Int, Notification>> =
        manager.activeNotifications.filter { it.tag == TAG }.map { it.id to it.notification }

    override fun showRefused() = manager.notify(
        FAILURE_ID,
        builder(
            context.getString(R.string.routines_notification_refused_title),
            context.getString(R.string.routines_notification_refused_text),
        ).setContentIntent(openRoutines(FAILURE_ID)).setSilent(true).build(),
    )

    fun showOfflineSnooze() = manager.notify(
        OFFLINE_ID,
        builder(
            context.getString(R.string.routines_notification_offline_title),
            context.getString(R.string.routines_notification_offline_snooze),
        ).setContentIntent(openRoutines(OFFLINE_ID)).setSilent(true).build(),
    )

    private fun builder(title: String, text: String, channel: String = ChronosApp.ROUTINES_CHANNEL_ID) =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

    private fun openRoutines(requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_ROUTINES, true)
        }
        return PendingIntent.getActivity(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun broadcast(push: RoutinePush, id: Int, action: String, option: String?): PendingIntent {
        val intent = Intent(context, RoutineActionReceiver::class.java).apply {
            this.action = action
            // The data URI keeps each button's PendingIntent distinct
            data = Uri.parse("chronos-routine://$id/$action/${option.orEmpty()}")
            putExtra(RoutineActionReceiver.EXTRA_PUSH, RoutinePush.encode(push))
            putExtra(RoutineActionReceiver.EXTRA_NOTIFICATION_ID, id)
            option?.let { putExtra(RoutineActionReceiver.EXTRA_OPTION, it) }
        }
        return PendingIntent.getBroadcast(
            context, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
