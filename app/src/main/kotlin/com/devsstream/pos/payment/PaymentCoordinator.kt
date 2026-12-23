package com.devsstream.pos.payment

import com.devsstream.pos.data.OrderRepository
import com.devsstream.pos.data.Outcome
import com.devsstream.pos.data.PosDatabase
import com.devsstream.pos.sync.SyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * Connects the database and the terminal. Card work runs in [scope], which lives as long as the
 * process, so a rotation or a closed screen does not interrupt it. The UI only watches Room.
 */
class PaymentCoordinator(
    db: PosDatabase,
    private val orders: OrderRepository,
    private val gateway: CardGateway,
    private val sync: SyncScheduler,
    private val scope: CoroutineScope,
) {
    private val dao = db.orders()

    /**
     * Payments still CHARGING when the process starts were cut off by a kill. Ask the terminal;
     * never charge. New charges wait for this, so it cannot pick up a live one.
     */
    private val recovery = scope.launch {
        dao.chargingPayments().forEach { settle(it.ref, gateway.query(it.ref)) }
    }

    /** Returns as soon as the charge has started or was rejected; the result arrives in Room. */
    suspend fun chargeCard(orderId: String, amount: Long): Outcome<String> = scope.async {
        recovery.join()
        val started = orders.beginCard(orderId, amount)
        if (started is Outcome.Ok) {
            scope.launch { settle(started.value, gateway.charge(amount, started.value)) }
        }
        started
    }.await()

    suspend fun payCash(orderId: String, tendered: Long): Outcome<Unit> =
        orders.payCash(orderId, tendered).also { if (it is Outcome.Ok) sync.orderAdded() }

    /** "Check again" on an UNKNOWN payment. */
    suspend fun recheck(ref: String) = settle(ref, gateway.query(ref))

    /** The cashier read the terminal slip. A clear answer from the terminal still wins. */
    suspend fun resolveFromSlip(ref: String, approved: Boolean) {
        val answer = gateway.query(ref)
        settle(
            ref,
            when {
                answer != CardResult.Unknown -> answer
                approved -> CardResult.Approved(authCode = null)
                else -> CardResult.Declined("NOT_CHARGED_PER_SLIP")
            },
        )
    }

    private suspend fun settle(ref: String, result: CardResult) {
        orders.settleCard(ref, result)
        sync.orderAdded()
    }
}
