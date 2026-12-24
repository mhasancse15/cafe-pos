package com.devsstream.pos.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.devsstream.pos.R
import com.devsstream.pos.backend.OrderEvents
import com.devsstream.pos.data.FullOrder
import com.devsstream.pos.data.OrderStatus
import com.devsstream.pos.data.PosDatabase
import com.devsstream.pos.domain.formatBdt
import com.devsstream.pos.sync.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** [serverOrderNo] can come from the live feed before our own upload has read its response. */
data class BoardRow(val full: FullOrder, val serverOrderNo: String?) {
    val status: OrderStatus get() = if (serverOrderNo != null) OrderStatus.SYNCED else full.order.status
}

@HiltViewModel
class OrdersViewModel @Inject constructor(
    db: PosDatabase,
    events: OrderEvents,
    private val sync: SyncScheduler,
) : ViewModel() {
    private val dao = db.orders()

    /**
     * Room is the source of truth; the live feed only moves a row to SYNCED sooner. It does not
     * write to Room, so the upload still finishes in the normal way.
     */
    private val confirmed = events.orderSaved
        .runningFold(emptyMap<String, String>()) { map, event -> map + (event.clientOrderId to event.serverOrderNo) }

    val board = combine(dao.observeSales(), confirmed) { sales, live ->
        sales.map { BoardRow(it, it.order.serverOrderNo ?: live[it.order.clientOrderId]) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun retry(orderId: String) = viewModelScope.launch {
        dao.retry(orderId)
        sync.syncNow()
    }
}

@Composable
fun OrdersScreen(viewModel: OrdersViewModel = hiltViewModel()) {
    val board by viewModel.board.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }

    PageHeader("Orders", eyebrow = plural(board.size, "sale"))
    LazyColumn(Modifier.fillMaxSize()) {
        if (board.isEmpty()) item {
            EmptyState(R.drawable.ic_receipt, "No sales yet", "Paid orders show up here with their upload status.")
        }
        items(board, key = { it.full.order.clientOrderId }) { row ->
            val id = row.full.order.clientOrderId
            Column(Modifier.clickable { expanded = if (expanded == id) null else id }) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = PageMargin, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OrderRow(row)
                    OrderDetails(row, expanded == id) { viewModel.retry(id) }
                }
                RowDivider()
            }
        }
    }
}

@Composable
private fun OrderDetails(row: BoardRow, expanded: Boolean, onRetry: () -> Unit) {
    val order = row.full.order
    if (row.status != OrderStatus.SYNCED && order.syncAttempts > 0) {
        ErrorText("Attempts ${order.syncAttempts}: ${order.lastSyncError.orEmpty()}")
    }
    if (row.status == OrderStatus.FAILED) SecondaryButton("Retry upload", onRetry, Modifier.fillMaxWidth())
    if (expanded) {
        RowDivider()
        BreakdownView(row.full.breakdown())
        row.full.payments.forEach {
            RowDivider()
            PaymentRow(it)
        }
    }
}

/** Receipt, time and amount, with the upload state as a chip. */
@Composable
fun OrderRow(row: BoardRow, modifier: Modifier = Modifier) {
    val order = row.full.order
    val tone = statusTone(row.status)
    ListRow(
        if (row.status == OrderStatus.FAILED) R.drawable.ic_warning else R.drawable.ic_receipt, tone,
        "${order.payable.formatBdt()} BDT",
        listOfNotNull(order.receiptNo, order.paidAt?.formatShort(), row.serverOrderNo).joinToString(" · "),
        modifier,
    ) { StatusChip(statusLabel(row.status), tone) }
}
