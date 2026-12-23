package com.devsstream.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.devsstream.pos.data.FullOrder
import com.devsstream.pos.data.OrderRepository
import com.devsstream.pos.data.OrderStatus
import com.devsstream.pos.data.Outcome
import com.devsstream.pos.data.PaymentEntity
import com.devsstream.pos.data.PaymentState
import com.devsstream.pos.data.PosDatabase
import com.devsstream.pos.domain.POISHA_PER_BDT
import com.devsstream.pos.domain.formatBdt
import com.devsstream.pos.domain.parseBdt
import com.devsstream.pos.payment.PaymentCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Holds only the id of the order on screen. The order itself is always read from Room. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PaymentViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val orders: OrderRepository,
    private val payments: PaymentCoordinator,
    db: PosDatabase,
) : ViewModel() {
    private val dao = db.orders()

    val message = MutableStateFlow<String?>(null)

    /** The order being paid, or just paid ("Done") until the cashier starts a new one. */
    val order: StateFlow<FullOrder?> = saved.getStateFlow<String?>(ORDER_ID, null)
        .flatMapLatest { id -> if (id == null) flowOf(null) else dao.observeOrder(id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            dao.observeOpenOrderId().filterNotNull().collect { saved[ORDER_ID] = it }
        }
    }

    fun payCash(tendered: Long) = perform { payments.payCash(it, tendered) }

    fun chargeCard(amount: Long) = perform { payments.chargeCard(it, amount) }

    fun cancel() = perform { id -> orders.cancel(id).also { if (it is Outcome.Ok) saved[ORDER_ID] = null } }

    fun recheck(ref: String) = viewModelScope.launch { payments.recheck(ref) }

    fun resolve(ref: String, approved: Boolean) =
        viewModelScope.launch { payments.resolveFromSlip(ref, approved) }

    fun done() {
        message.value = null
        saved[ORDER_ID] = null
    }

    private fun perform(action: suspend (String) -> Outcome<*>) = viewModelScope.launch {
        val id = order.value?.order?.clientOrderId ?: return@launch
        message.value = (action(id) as? Outcome.Rejected)?.message
    }

    private companion object {
        const val ORDER_ID = "orderId"
    }
}

@Composable
fun PaymentScreen(full: FullOrder, viewModel: PaymentViewModel) {
    val message by viewModel.message.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val open = full.order.status == OrderStatus.OPEN
        Text(if (open) "Payment" else "Done", style = MaterialTheme.typography.headlineSmall)
        full.order.receiptNo?.let { Text("Receipt $it") }
        BreakdownView(full.breakdown())
        HorizontalDivider()
        full.payments.sortedBy { it.createdAt }.forEach { PaymentRow(it) }

        val unresolved = full.unresolvedCard
        when {
            !open -> {
                full.payments.firstNotNullOfOrNull { it.change }
                    ?.let { Text("Change ${it.formatBdt()}", style = MaterialTheme.typography.headlineMedium) }
                Text(statusLabel(full.order.status))
                Button(onClick = viewModel::done, Modifier.fillMaxWidth()) { Text("New order") }
            }
            unresolved?.state == PaymentState.CHARGING -> {
                Text("Waiting for the card terminal...")
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            unresolved != null -> UnknownCard(unresolved, viewModel)
            else -> Tenders(full, viewModel)
        }
        message?.let { ErrorText(it) }
    }
}

@Composable
private fun PaymentRow(payment: PaymentEntity) {
    val state = payment.state.name + (payment.declineReason?.let { " ($it)" } ?: "")
    AmountRow("${payment.type} $state", payment.amount)
    if (payment.tendered != null) AmountRow("  Tendered", payment.tendered)
}

@Composable
private fun UnknownCard(payment: PaymentEntity, viewModel: PaymentViewModel) {
    ErrorText("The card result is unknown. Do not charge again: look at the terminal slip.")
    Text("Ref ${payment.ref}", style = MaterialTheme.typography.bodySmall)
    Button(onClick = { viewModel.recheck(payment.ref) }, Modifier.fillMaxWidth()) { Text("Check again") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { viewModel.resolve(payment.ref, true) }) { Text("Slip: approved") }
        OutlinedButton(onClick = { viewModel.resolve(payment.ref, false) }) { Text("Slip: not charged") }
    }
}

@Composable
private fun Tenders(full: FullOrder, viewModel: PaymentViewModel) {
    val remaining = full.remaining
    AmountRow("Left to pay", remaining, bold = true)

    Text("Split payment: take the card part first, then cash for the rest.")
    val whole = (remaining / POISHA_PER_BDT).toString()
    AmountEntry("Card amount", whole, "Charge card", key = remaining) { viewModel.chargeCard(it) }
    AmountEntry("Cash tendered", "", "Take cash", key = remaining) { viewModel.payCash(it) }

    if (full.paid == 0L) TextButton(onClick = { viewModel.cancel() }) { Text("Back to cart") }
}

@Composable
private fun AmountEntry(label: String, initial: String, action: String, key: Any, onSubmit: (Long) -> Unit) {
    var text by rememberSaveable(key) { mutableStateOf(initial) }
    val amount = parseBdt(text)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            text, { text = it }, Modifier.weight(1f), label = { Text(label) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        Button(onClick = { amount?.let(onSubmit) }, enabled = amount != null) { Text(action) }
    }
}
