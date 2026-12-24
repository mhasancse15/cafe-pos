package com.devsstream.pos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.devsstream.pos.R
import com.devsstream.pos.data.FullOrder
import com.devsstream.pos.data.OrderRepository
import com.devsstream.pos.data.OrderStatus
import com.devsstream.pos.data.Outcome
import com.devsstream.pos.data.PaymentEntity
import com.devsstream.pos.data.PaymentState
import com.devsstream.pos.data.PaymentType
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
fun PaymentScreen(full: FullOrder, viewModel: PaymentViewModel, onNewOrder: () -> Unit) {
    val message by viewModel.message.collectAsStateWithLifecycle()
    val open = full.order.status == OrderStatus.OPEN
    val unresolved = full.unresolvedCard

    Toolbar(
        if (open) "Payment" else "Done",
        onBack = if (open && unresolved == null && full.paid == 0L) ({ viewModel.cancel() }) else null,
    )
    SectionPage {
        if (open) {
            Hero("Left to pay", full.remaining.formatBdt(), "of ${full.order.payable.formatBdt()} BDT")
        } else {
            val change = full.payments.firstNotNullOfOrNull { it.change }
            Hero(
                if (change == null) "Paid" else "Change to give", (change ?: full.order.payable).formatBdt(),
                "Receipt ${full.order.receiptNo.orEmpty()}",
                actions = { HeroButton("New order", onNewOrder, Modifier.weight(1f)) },
            )
        }
        if (open || message != null) {
            Section {
                when {
                    !open -> Unit
                    unresolved?.state == PaymentState.CHARGING -> {
                        SectionHeader("Card", "Waiting for the card terminal")
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    unresolved != null -> UnknownCard(unresolved, viewModel)
                    else -> Tenders(full, viewModel)
                }
                message?.let { Notice(it) }
            }
        }
        if (full.payments.isNotEmpty()) {
            Section(spacing = 16.dp) {
                SectionHeader("Payments", "Received and tried")
                full.payments.sortedBy { it.createdAt }.forEachIndexed { index, payment ->
                    if (index > 0) RowDivider()
                    PaymentRow(payment)
                }
            }
        }
        Section(spacing = 8.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SectionHeader("Order", "Price details") }
                if (!open) StatusChip(statusLabel(full.order.status), statusTone(full.order.status))
            }
            BreakdownView(full.breakdown())
        }
    }
}

/** The bar of a screen opened from a tab: centred title, back arrow on the left. */
@Composable
private fun Toolbar(title: String, onBack: (() -> Unit)?) = Box(
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).heightIn(min = 64.dp)
        .padding(horizontal = 8.dp),
    contentAlignment = Alignment.Center,
) {
    if (onBack != null) {
        IconButton(onBack, Modifier.align(Alignment.CenterStart)) {
            Icon(painterResource(R.drawable.ic_arrow_back), "Back to cart")
        }
    }
    Text(title, style = MaterialTheme.typography.titleLarge)
}

@Composable
fun PaymentRow(payment: PaymentEntity) {
    val tone = when (payment.state) {
        PaymentState.APPROVED -> Tone.SUCCESS
        PaymentState.DECLINED -> Tone.ERROR
        PaymentState.CHARGING, PaymentState.UNKNOWN -> Tone.WARNING
    }
    ListRow(
        if (payment.type == PaymentType.CARD) R.drawable.ic_credit_card else R.drawable.ic_local_atm, tone,
        payment.amount.formatBdt(),
        listOfNotNull(
            if (payment.type == PaymentType.CARD) "Card" else "Cash",
            payment.tendered?.let { "tendered ${it.formatBdt()}" },
            payment.declineReason,
        ).joinToString(" · "),
    ) { StatusChip(payment.state.name.lowercase().replaceFirstChar { it.uppercase() }, tone) }
}

@Composable
private fun UnknownCard(payment: PaymentEntity, viewModel: PaymentViewModel) {
    SectionHeader("Card", "Result unknown")
    Notice("The card result is unknown. Do not charge again: look at the terminal slip.")
    Meta("Ref ${payment.ref}")
    PrimaryButton("Check again", { viewModel.recheck(payment.ref) }, Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton("Slip: approved", { viewModel.resolve(payment.ref, true) }, Modifier.weight(1f))
        SecondaryButton("Slip: not charged", { viewModel.resolve(payment.ref, false) }, Modifier.weight(1f))
    }
}

@Composable
private fun Tenders(full: FullOrder, viewModel: PaymentViewModel) {
    val remaining = full.remaining
    SectionHeader("Tender", "Take payment")
    Meta("Split payment: take the card part first, then cash for the rest.")
    val whole = (remaining / POISHA_PER_BDT).toString()
    AmountEntry("Card amount", whole, "Charge card", key = remaining) { viewModel.chargeCard(it) }
    AmountEntry("Cash tendered", "", "Take cash", key = remaining) { viewModel.payCash(it) }
}

@Composable
private fun AmountEntry(label: String, initial: String, action: String, key: Any, onSubmit: (Long) -> Unit) {
    var text by rememberSaveable(key) { mutableStateOf(initial) }
    val amount = parseBdt(text)
    FieldWithButton(
        label, text, { text = it }, action, { amount?.let(onSubmit) }, enabled = amount != null,
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}
