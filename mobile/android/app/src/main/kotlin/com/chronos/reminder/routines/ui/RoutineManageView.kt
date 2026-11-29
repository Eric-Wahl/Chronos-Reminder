package com.chronos.reminder.routines.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.chronos.reminder.R
import com.chronos.reminder.core.ui.components.ChronosCard
import com.chronos.reminder.core.ui.theme.AccentOrange
import com.chronos.reminder.core.ui.theme.DestructiveRed
import com.chronos.reminder.core.ui.theme.ForegroundMuted
import com.chronos.reminder.routines.data.RoutineDto
import com.chronos.reminder.routines.domain.MAX_ROUTINES

data class ManageActions(
    val onEdit: (RoutineDto) -> Unit,
    val onSetState: (RoutineDto, String) -> Unit,
    val onAskDelete: (RoutineDto) -> Unit,
    val onToggleArchived: () -> Unit,
)

fun LazyListScope.routineManageItems(
    routines: List<RoutineDto>,
    archived: List<RoutineDto>,
    showArchived: Boolean,
    busy: Boolean,
    actions: ManageActions,
) {
    item(key = "count") {
        Text(
            stringResource(R.string.routines_count, routines.size, MAX_ROUTINES),
            style = MaterialTheme.typography.labelSmall,
            color = ForegroundMuted,
        )
    }
    if (routines.isEmpty()) {
        item(key = "manage-empty") {
            Text(
                stringResource(R.string.routines_manage_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = ForegroundMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
            )
        }
    }
    items(routines, key = { it.id }) { RoutineCard(it, isArchived = false, busy, actions) }

    if (archived.isNotEmpty()) {
        item(key = "archived-toggle") {
            TextButton(onClick = actions.onToggleArchived) {
                Text(stringResource(R.string.routines_archived, archived.size), color = ForegroundMuted)
            }
        }
        if (showArchived) {
            items(archived, key = { it.id }) { RoutineCard(it, isArchived = true, busy, actions) }
        }
    }
}

@Composable
private fun RoutineCard(routine: RoutineDto, isArchived: Boolean, busy: Boolean, actions: ManageActions) {
    var menuOpen by remember { mutableStateOf(false) }
    ChronosCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = if (isArchived) null else ({ actions.onEdit(routine) }),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${routine.icon} ${routine.name}".trim(), style = MaterialTheme.typography.titleMedium)
                if (!isArchived && routine.paused) {
                    Text(stringResource(R.string.routines_paused_badge), style = MaterialTheme.typography.labelSmall, color = AccentOrange)
                }
                routine.slots.forEach { slot ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(describeSlot(slot), style = MaterialTheme.typography.bodySmall, color = ForegroundMuted)
                        if (slot.notify) {
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                Icons.Default.NotificationsActive,
                                stringResource(R.string.routines_notify),
                                tint = AccentOrange,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }
            Box {
                IconButton(onClick = { menuOpen = true }, enabled = !busy) {
                    Icon(Icons.Default.MoreVert, stringResource(R.string.routines_actions), tint = ForegroundMuted)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    @Composable
                    fun entry(label: Int, onClick: () -> Unit) {
                        DropdownMenuItem(
                            text = { Text(stringResource(label)) },
                            onClick = {
                                menuOpen = false
                                onClick()
                            },
                        )
                    }
                    if (isArchived) {
                        entry(R.string.routines_unarchive) { actions.onSetState(routine, "unarchive") }
                    } else {
                        entry(R.string.routines_edit) { actions.onEdit(routine) }
                        if (routine.paused) {
                            entry(R.string.routines_resume) { actions.onSetState(routine, "resume") }
                        } else {
                            entry(R.string.routines_pause) { actions.onSetState(routine, "pause") }
                        }
                        entry(R.string.routines_archive) { actions.onSetState(routine, "archive") }
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete), color = DestructiveRed) },
                        onClick = {
                            menuOpen = false
                            actions.onAskDelete(routine)
                        },
                    )
                }
            }
        }
    }
}
