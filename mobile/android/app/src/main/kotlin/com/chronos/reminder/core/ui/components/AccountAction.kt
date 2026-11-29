package com.chronos.reminder.core.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.chronos.reminder.R
import com.chronos.reminder.core.ui.theme.ForegroundMain

// Provided by the navigation host once signed in; null hides the button
val LocalOpenAccount = compositionLocalOf<(() -> Unit)?> { null }

@Composable
fun AccountAction(modifier: Modifier = Modifier) {
    val openAccount = LocalOpenAccount.current ?: return
    IconButton(onClick = openAccount, modifier = modifier) {
        Icon(Icons.Default.AccountCircle, stringResource(R.string.nav_account), tint = ForegroundMain)
    }
}
