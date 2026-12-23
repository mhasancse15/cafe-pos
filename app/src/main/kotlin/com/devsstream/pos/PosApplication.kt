package com.devsstream.pos

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.devsstream.pos.data.CatalogRepository
import com.devsstream.pos.domain.TrustedClock
import com.devsstream.pos.payment.PaymentCoordinator
import com.devsstream.pos.platform.Connectivity
import com.devsstream.pos.sync.SyncScheduler
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

@HiltAndroidApp
class PosApplication : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var scope: CoroutineScope
    @Inject lateinit var catalog: CatalogRepository
    @Inject lateinit var connectivity: Connectivity
    @Inject lateinit var sync: SyncScheduler
    @Inject lateinit var clock: TrustedClock

    // Injected here so that interrupted card payments are recovered as soon as the process starts.
    @Inject lateinit var payments: PaymentCoordinator

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            while (true) {
                catalog.refreshUntilSuccess()
                sync.orderAdded() // the first refresh adds the seed orders
                delay(CATALOG_REFRESH_MILLIS)
            }
        }
        // Runs at start when online, and each time the network comes back.
        scope.launch { connectivity.online.filter { it }.collect { sync.syncNow() } }
        scope.launch {
            while (true) {
                delay(CLOCK_CHECKPOINT_MILLIS)
                clock.checkpoint()
            }
        }
    }

    private companion object {
        const val CATALOG_REFRESH_MILLIS = 5 * 60_000L
        const val CLOCK_CHECKPOINT_MILLIS = 60_000L
    }
}
