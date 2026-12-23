package com.devsstream.pos

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.devsstream.pos.data.OrderStatus
import com.devsstream.pos.domain.OrderLine
import com.devsstream.pos.domain.Selection
import com.devsstream.pos.sync.SyncWorker
import com.devsstream.pos.sync.WorkManagerSyncScheduler
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SyncSchedulerTest {
    @Test fun `the worker waits for the network and then uploads`() = runBlocking {
        val world = World()
        val app = AppProcess(world)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context, workerClassName: String, workerParameters: WorkerParameters,
            ): ListenableWorker = SyncWorker(appContext, workerParameters, app.engine)
        }
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setWorkerFactory(factory).setExecutor(SynchronousExecutor()).build(),
        )
        val workManager = WorkManager.getInstance(context)

        app.startWithSyncedSeeds()
        val id = app.cashSale(OrderLine(Selection("brownie"), 1))
        WorkManagerSyncScheduler { workManager }.orderAdded()

        val work = workManager.getWorkInfosForUniqueWork(WorkManagerSyncScheduler.WORK_NAME).get().single()
        assertEquals(WorkInfo.State.ENQUEUED, work.state)
        assertEquals(NetworkType.CONNECTED, work.constraints.requiredNetworkType)
        assertEquals(OrderStatus.PENDING, app.dao.order(id)!!.order.status)

        WorkManagerTestInitHelper.getTestDriver(context)!!.setAllConstraintsMet(work.id)
        app.awaitOrder(id) { it.order.status == OrderStatus.SYNCED }
        assertEquals(1, world.api.orders().size)
    }
}
