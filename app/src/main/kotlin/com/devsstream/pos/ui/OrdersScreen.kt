package com.devsstream.pos.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.devsstream.pos.backend.OrderEvents
import com.devsstream.pos.data.FullOrder
import com.devsstream.pos.data.OrderStatus
import com.devsstream.pos.data.PosDatabase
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

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item { Text("Orders", Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.headlineSmall) }
        if (board.isEmpty()) item { Text("No sales yet.") }
        items(board, key = { it.full.order.clientOrderId }) { row ->
            val order = row.full.order
            val id = order.clientOrderId
            Column(
                Modifier.fillMaxWidth()
                    .clickable { expanded = if (expanded == id) null else id }
                    .padding(vertical = 8.dp),
            ) {
                AmountRow(order.receiptNo.orEmpty(), order.payable, bold = true)
                Text(order.paidAt?.formatShopTime().orEmpty(), style = MaterialTheme.typography.bodySmall)
                Text(listOfNotNull(statusLabel(row.status), row.serverOrderNo).joinToString("  "))
                if (row.status != OrderStatus.SYNCED && order.syncAttempts > 0) {
                    ErrorText("Attempts ${order.syncAttempts}: ${order.lastSyncError.orEmpty()}")
                }
                if (row.status == OrderStatus.FAILED) {
                    Button(onClick = { viewModel.retry(id) }) { Text("Retry") }
                }
                if (expanded == id) {
                    BreakdownView(row.full.breakdown())
                    row.full.payments.forEach { AmountRow("${it.type} ${it.state}", it.amount) }
                }
            }
            HorizontalDivider()
        }
    }
}
