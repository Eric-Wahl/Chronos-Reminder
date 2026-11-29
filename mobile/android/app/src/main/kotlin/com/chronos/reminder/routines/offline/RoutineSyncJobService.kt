package com.chronos.reminder.routines.offline

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

private const val SYNC_JOB_ID = 4201
private const val BACKOFF = 30_000L

// Sends queued answers as soon as there is a network, even with the app closed.
// After a reboot the queue is sent when the app is next opened.
@AndroidEntryPoint
class RoutineSyncJobService : JobService() {

    @Inject
    lateinit var outbox: RoutineOutbox

    private var running: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch { jobFinished(params, !outbox.flush()) }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }
}

@Singleton
class JobSyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) : SyncScheduler {
    override fun schedule() {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (scheduler.getPendingJob(SYNC_JOB_ID) != null) return
        scheduler.schedule(
            JobInfo.Builder(SYNC_JOB_ID, ComponentName(context, RoutineSyncJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(BACKOFF, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .build(),
        )
    }
}
