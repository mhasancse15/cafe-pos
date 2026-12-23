package com.devsstream.pos.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import com.devsstream.pos.backend.FakePosApi
import com.devsstream.pos.backend.OrderEvents
import com.devsstream.pos.backend.PosApi
import com.devsstream.pos.data.OrderRepository
import com.devsstream.pos.data.PosDatabase
import com.devsstream.pos.domain.MonotonicClock
import com.devsstream.pos.domain.TrustedClock
import com.devsstream.pos.payment.CardGateway
import com.devsstream.pos.payment.PaymentCoordinator
import com.devsstream.pos.platform.AndroidConnectivity
import com.devsstream.pos.platform.AndroidMonotonicClock
import com.devsstream.pos.platform.Connectivity
import com.devsstream.pos.platform.PrefsServerStateStore
import com.devsstream.pos.platform.PrefsTimeAnchorStore
import com.devsstream.pos.sync.SyncScheduler
import com.devsstream.pos.sync.WorkManagerSyncScheduler
import com.devsstream.terminal.LegacyCardTerminal
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /** Lives as long as the process. */
    @Provides @Singleton
    fun appScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides @Singleton
    fun database(@ApplicationContext context: Context): PosDatabase =
        Room.databaseBuilder(context, PosDatabase::class.java, "pos.db").build()

    @Provides @Singleton
    fun monotonicClock(@ApplicationContext context: Context): MonotonicClock = AndroidMonotonicClock(context)

    @Provides @Singleton
    fun trustedClock(@ApplicationContext context: Context, monotonic: MonotonicClock) = TrustedClock(
        monotonic,
        PrefsTimeAnchorStore(context.getSharedPreferences("time_anchor", Context.MODE_PRIVATE)),
    )

    @Provides @Singleton
    fun androidConnectivity(@ApplicationContext context: Context, scope: CoroutineScope) =
        AndroidConnectivity(context, scope)

    @Provides
    fun connectivity(impl: AndroidConnectivity): Connectivity = impl

    /** The only place the phone's wall clock is read: to start the fake server's own clock. */
    @Provides @Singleton
    fun fakeApi(
        @ApplicationContext context: Context,
        monotonic: MonotonicClock,
        connectivity: Connectivity,
    ) = FakePosApi(
        store = PrefsServerStateStore(context.getSharedPreferences("fake_server", Context.MODE_PRIVATE)),
        monotonic = monotonic,
        realTimeMillis = System::currentTimeMillis,
        isOnline = { connectivity.online.value },
    )

    @Provides
    fun api(fake: FakePosApi): PosApi = fake

    @Provides
    fun orderEvents(fake: FakePosApi): OrderEvents = fake

    @Provides @Singleton
    fun terminal() = LegacyCardTerminal()

    @Provides @Singleton
    fun syncScheduler(@ApplicationContext context: Context): SyncScheduler =
        WorkManagerSyncScheduler { WorkManager.getInstance(context) }

    @Provides @Singleton
    fun paymentCoordinator(
        db: PosDatabase,
        orders: OrderRepository,
        terminal: LegacyCardTerminal,
        sync: SyncScheduler,
        scope: CoroutineScope,
    ) = PaymentCoordinator(db, orders, CardGateway(terminal), sync, scope)
}
