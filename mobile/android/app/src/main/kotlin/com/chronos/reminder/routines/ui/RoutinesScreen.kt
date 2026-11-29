package com.chronos.reminder.routines.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chronos.reminder.R
import com.chronos.reminder.core.ui.components.ChronosButton
import com.chronos.reminder.core.ui.components.ChronosTopBar
import com.chronos.reminder.core.ui.components.ConfirmDeleteDialog
import com.chronos.reminder.core.ui.components.ErrorBanner
import com.chronos.reminder.core.ui.theme.AccentOrange
import com.chronos.reminder.core.ui.theme.BackgroundMain
import com.chronos.reminder.core.ui.theme.ForegroundMain
import com.chronos.reminder.core.ui.theme.ForegroundMuted
import com.chronos.reminder.routines.data.RoutineDto
import com.chronos.reminder.routines.domain.CalendarMode
import com.chronos.reminder.routines.domain.MAX_ROUTINES

private const val CALENDAR_TAB = 0
private const val MANAGE_TAB = 1

@Composable
fun RoutinesScreen(
    onCreateRoutine: () -> Unit,
    onEditRoutine: (String) -> Unit,
    viewModel: RoutinesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(CALENDAR_TAB) }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    var showException by rememberSaveable { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<RoutineDto?>(null) }

    // Also covers coming back from the form, from another app, or a new day
    LifecycleResumeEffect(Unit) {
        viewModel.load()
        onPauseOrDispose { }
    }

    val data = state.dayData
    val day = state.shownDay

    Scaffold(
        containerColor = BackgroundMain,
        topBar = {
            ChronosTopBar(
                title = stringResource(R.string.routines_title),
                actions = {
                    IconButton(onClick = viewModel::openSettings) {
                        Icon(Icons.Default.Settings, stringResource(R.string.routines_settings_title), tint = ForegroundMuted)
                    }
                },
            )
        },
        floatingActionButton = {
            if (data != null && state.routines.size < MAX_ROUTINES) {
                FloatingActionButton(
                    onClick = onCreateRoutine,
                    containerColor = AccentOrange,
                    contentColor = ForegroundMain,
                ) {
                    Icon(Icons.Default.Add, stringResource(R.string.routines_new))
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (data == null || day == null) {
                Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (state.loading) {
                        CircularProgressIndicator(color = AccentOrange)
                    } else {
                        ChronosButton(text = stringResource(R.string.routines_retry), onClick = viewModel::load)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    TabRow(selectedTabIndex = tab, containerColor = BackgroundMain, contentColor = AccentOrange) {
                        listOf(R.string.routines_tab_calendar, R.string.routines_tab_manage).forEachIndexed { index, label ->
                            Tab(
                                selected = tab == index,
                                onClick = { tab = index },
                                selectedContentColor = AccentOrange,
                                unselectedContentColor = ForegroundMuted,
                                text = { Text(stringResource(label)) },
                            )
                        }
                    }
                    val isStale = state.selectedDay != state.loadedDay
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().alpha(if (isStale && tab == CALENDAR_TAB && state.mode == CalendarMode.DAY) 0.5f else 1f),
                        // The bottom padding keeps the last row clear of the button
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (data.offline) {
                            item(key = "offline") { InfoBanner(stringResource(R.string.routines_offline_banner)) }
                        }
                        if (state.routines.any { routine -> routine.slots.any { it.notify } }) {
                            item(key = "notification-permission") { NotificationPermissionBanner() }
                        }

                        if (data.globalPause.paused) {
                            item(key = "pause-banner") {
                                GlobalPauseBanner(
                                    pause = data.globalPause,
                                    today = data.today,
                                    busy = state.busy,
                                    onSetResumeDay = viewModel::setGlobalPause,
                                    onResumeNow = viewModel::resumeGlobalPause,
                                )
                            }
                        } else {
                            item(key = "pause-all") {
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                    TextButton(onClick = { viewModel.setGlobalPause(null) }, enabled = !state.busy) {
                                        Icon(Icons.Default.Pause, null, tint = ForegroundMuted, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.routines_pause_all), color = ForegroundMuted)
                                    }
                                }
                            }
                        }

                        if (tab == CALENDAR_TAB) {
                            item(key = "calendar-mode") { CalendarModeSelector(state.mode, viewModel::setMode) }
                            val progress = state.progress
                            if (state.mode == CalendarMode.DAY && state.selectedDay == null &&
                                progress != null && state.routines.isNotEmpty()
                            ) {
                                item(key = "progress") { ProgressCard(progress) }
                            }
                            if (state.mode == CalendarMode.DAY) {
                                routineDayItems(
                                    data = data,
                                    day = day,
                                    busy = state.busy || isStale,
                                    actions = DayActions(
                                        onSelectDay = viewModel::selectDay,
                                        onAnswer = viewModel::answer,
                                        onSnooze = viewModel::snooze,
                                        onAskException = {
                                            viewModel.clearError()
                                            showException = true
                                        },
                                    ),
                                )
                            } else {
                                routineRangeItems(
                                    mode = state.mode,
                                    anchor = state.anchorDay ?: data.today,
                                    today = data.today,
                                    calendar = state.visibleCalendar,
                                    loading = state.calendarLoading,
                                    onSelectDay = viewModel::selectDay,
                                    onOpenDay = viewModel::openDay,
                                    onRetry = viewModel::load,
                                )
                            }
                        } else {
                            routineManageItems(
                                routines = state.routines,
                                archived = state.archived,
                                showArchived = showArchived,
                                busy = state.busy,
                                actions = ManageActions(
                                    onEdit = { onEditRoutine(it.id) },
                                    onSetState = viewModel::setRoutineState,
                                    onAskDelete = { toDelete = it },
                                    onToggleArchived = { showArchived = !showArchived },
                                ),
                            )
                        }
                    }
                }
            }

            // Over the list, since the progress card may be scrolled away
            DayCompleteCelebration(
                show = state.celebrate,
                onShown = viewModel::celebrationShown,
                modifier = Modifier.align(Alignment.TopCenter),
            )

            ErrorBanner(
                // The exception dialog shows its own errors
                message = if (showException || state.settingsOpen) null else errorText(state.error),
                modifier = Modifier.align(Alignment.BottomCenter),
                onDismiss = viewModel::clearError,
            )
        }
    }

    if (showException && data != null && day != null) {
        ExceptionDialog(
            day = day,
            today = data.today,
            occurrences = data.occurrences,
            quota = data.exceptions,
            busy = state.busy,
            errorMessage = errorText(state.error),
            onConfirm = { slotIds, reason ->
                viewModel.excuse(day, slotIds, reason) { showException = false }
            },
            onDismiss = {
                viewModel.clearError()
                showException = false
            },
        )
    }

    if (state.settingsOpen) {
        RoutineSettingsDialog(
            settings = state.settings,
            busy = state.busy,
            errorMessage = errorText(state.error),
            onChange = viewModel::editSettings,
            onSave = viewModel::saveSettings,
            onDismiss = viewModel::closeSettings,
        )
    }

    toDelete?.let { routine ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.routines_delete_title),
            text = stringResource(R.string.routines_delete_description, routine.name),
            onConfirm = {
                viewModel.delete(routine)
                toDelete = null
            },
            onDismiss = { toDelete = null },
        )
    }
}
