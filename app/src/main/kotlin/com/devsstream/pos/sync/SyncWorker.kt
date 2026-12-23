package com.devsstream.pos.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val engine: SyncEngine,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        if (engine.syncPending()) Result.success() else Result.retry()
}

interface SyncScheduler {
    /** An order may be waiting. Runs after any upload that is already queued. */
    fun orderAdded()

    /** Start now, skipping the current backoff: Retry button, app start, network is back. */
    fun syncNow()
}

class WorkManagerSyncScheduler(private val workManager: () -> WorkManager) : SyncScheduler {

    // Appending means a sale saved while the worker is just finishing is not missed.
    override fun orderAdded() = enqueue(ExistingWorkPolicy.APPEND_OR_REPLACE)

    // Replacing may cancel a request halfway. That is safe: the API is idempotent.
    override fun syncNow() = enqueue(ExistingWorkPolicy.REPLACE)

    private fun enqueue(policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, WorkRequest.MIN_BACKOFF_MILLIS, TimeUnit.MILLISECONDS)
            .build()
        workManager().enqueueUniqueWork(WORK_NAME, policy, request)
    }

    companion object {
        const val WORK_NAME = "order-sync"
    }
}
