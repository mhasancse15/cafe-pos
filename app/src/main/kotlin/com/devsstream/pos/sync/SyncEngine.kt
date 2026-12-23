package com.devsstream.pos.sync

import com.devsstream.pos.backend.HttpException
import com.devsstream.pos.backend.OrderDto
import com.devsstream.pos.backend.PaymentDto
import com.devsstream.pos.backend.PosApi
import com.devsstream.pos.backend.PostOrderResponse
import com.devsstream.pos.data.FullOrder
import com.devsstream.pos.data.PaymentState
import com.devsstream.pos.data.PosDatabase
import com.devsstream.pos.domain.PricedLine
import com.devsstream.pos.domain.TrustedClock
import com.devsstream.pos.platform.Connectivity
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Uploads paid orders, oldest first. Has no WorkManager code, so tests can call it directly. */
@Singleton
class SyncEngine @Inject constructor(
    db: PosDatabase,
    private val api: PosApi,
    private val clock: TrustedClock,
    private val connectivity: Connectivity,
) {
    private val dao = db.orders()
    private val mutex = Mutex()

    /**
     * True when nothing is left to send; false when it should be tried again later. It stops at
     * the first failure to keep the creation order, but a FAILED order no longer blocks the rest.
     */
    suspend fun syncPending(): Boolean = mutex.withLock { sendAll() }

    private suspend fun sendAll(): Boolean {
        while (true) {
            val next = dao.oldestPending() ?: return true
            if (!connectivity.online.value) return false // being offline is not a failed attempt

            val id = next.order.clientOrderId
            val error = try {
                val response = withTimeoutOrNull(REQUEST_TIMEOUT_MILLIS) { api.postOrder(next.toDto()) }
                if (response == null) {
                    "Timed out"
                } else {
                    onSaved(id, response)
                    null
                }
            } catch (e: IOException) {
                e.message ?: "Network error"
            } catch (e: HttpException) {
                e.message
            }
            if (error != null) {
                dao.recordSyncFailure(id, error, MAX_ATTEMPTS)
                if (next.order.syncAttempts + 1 < MAX_ATTEMPTS) return false
            }
        }
    }

    /** duplicate = true means an earlier attempt had reached the server: also a success. */
    private suspend fun onSaved(id: String, response: PostOrderResponse) {
        clock.sync(response.serverTime)
        dao.markSynced(id, response.serverOrderNo)
    }

    companion object {
        const val MAX_ATTEMPTS = 5
        private const val REQUEST_TIMEOUT_MILLIS = 30_000L
    }
}

/** Built only from saved rows, so a newer catalog cannot change what is sent (D5). */
internal fun FullOrder.toDto() = OrderDto(
    clientOrderId = order.clientOrderId,
    receiptNo = requireNotNull(order.receiptNo),
    businessDay = requireNotNull(order.businessDay),
    pricedAt = order.pricedAt,
    paidAt = requireNotNull(order.paidAt),
    timeVerified = order.timeVerified,
    catalogVersion = order.catalogVersion,
    couponCode = order.couponCode,
    lines = lines.sortedBy { it.position }.map {
        PricedLine(
            it.productId, it.productName, it.category, it.sizeId, it.sizeName, it.options,
            it.quantity, it.unitPrice, it.total,
        )
    },
    itemDiscounts = order.itemDiscounts,
    orderDiscount = order.orderDiscount,
    subtotal = order.subtotal,
    vat = order.vat,
    payable = order.payable,
    payments = payments.filter { it.state == PaymentState.APPROVED }.map {
        PaymentDto(it.ref, it.type.name, it.amount, it.tendered, it.change, it.authCode)
    },
)
