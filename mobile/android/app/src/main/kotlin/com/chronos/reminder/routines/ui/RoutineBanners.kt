package com.chronos.reminder.routines.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.chronos.reminder.ChronosApp
import com.chronos.reminder.R
import com.chronos.reminder.core.ui.components.ChronosCard
import com.chronos.reminder.core.ui.theme.AccentOrange
import com.chronos.reminder.core.ui.theme.ForegroundMuted
import com.chronos.reminder.routines.push.RoutineNotifications

@Composable
fun InfoBanner(text: String, actionLabel: String? = null, onAction: () -> Unit = {}) {
    ChronosCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(text, style = MaterialTheme.typography.bodySmall, color = ForegroundMuted)
            if (actionLabel != null) {
                TextButton(onClick = onAction) { Text(actionLabel, color = AccentOrange) }
            }
        }
    }
}

// The app settings when everything is blocked, otherwise the routines channel
private fun openNotificationSettings(context: Context) {
    val manager = context.getSystemService(android.app.NotificationManager::class.java)
    val intent = if (manager.areNotificationsEnabled()) {
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_CHANNEL_ID, ChronosApp.ROUTINES_CHANNEL_ID)
    } else {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
    }
    context.startActivity(intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
}

// Shown only while routine notifications can't be displayed on this phone
@Composable
fun NotificationPermissionBanner() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(true) }
    // Checked again when coming back from the settings
    LifecycleResumeEffect(Unit) {
        enabled = RoutineNotifications(context.applicationContext)
            .isChannelEnabled(ChronosApp.ROUTINES_CHANNEL_ID)
        onPauseOrDispose { }
    }
    if (!enabled) {
        InfoBanner(
            text = stringResource(R.string.routines_notifications_disabled),
            actionLabel = stringResource(R.string.routines_open_settings),
            onAction = { openNotificationSettings(context) },
        )
    }
}
