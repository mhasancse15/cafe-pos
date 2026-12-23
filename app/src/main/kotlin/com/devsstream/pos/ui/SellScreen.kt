package com.devsstream.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.devsstream.pos.domain.Catalog
import com.devsstream.pos.domain.ModifierGroup
import com.devsstream.pos.domain.OrderLine
import com.devsstream.pos.domain.Product
import com.devsstream.pos.domain.Selection
import com.devsstream.pos.domain.formatBdt
import com.devsstream.pos.domain.unitPrice
import com.devsstream.pos.domain.validate
import kotlinx.serialization.json.Json

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SellScreen(viewModel: SellViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    var configuring by rememberSaveable { mutableStateOf<String?>(null) }

    val current = state
    if (current == null) {
        Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Text("Getting the menu from the server...", Modifier.padding(16.dp))
        }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "Server time ${current.time.instant.formatShopTime()}" + if (current.online) "" else "  (offline)",
            style = MaterialTheme.typography.labelMedium,
        )
        if (!current.time.verified) ErrorText("Time not verified: the phone restarted while offline")

        current.catalog.products.groupBy { it.category }.forEach { (category, products) ->
            Text(category, style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                products.forEach { product ->
                    Card(onClick = { configuring = product.id }, Modifier.padding(vertical = 4.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(product.name)
                            Text(product.basePrice.formatBdt(), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        HorizontalDivider()
        Text("Cart", style = MaterialTheme.typography.titleMedium)
        if (current.cart.isEmpty()) Text("Tap a product to start an order.")
        current.cart.forEach { CartLineRow(it, current.catalog, viewModel::setQuantity) }

        CouponField(current.coupon) { viewModel.setCoupon(it) }
        current.preview?.let { BreakdownView(it.breakdown(), showLines = false) }
        message?.let { ErrorText(it) }
        Button(onClick = { viewModel.pay() }, Modifier.fillMaxWidth(), enabled = current.preview != null) {
            Text(current.preview?.let { "Pay ${it.payable.formatBdt()}" } ?: "Pay")
        }
    }

    configuring?.let(current.catalog::product)?.let { product ->
        ItemDialog(
            product, current.catalog,
            onAdd = { viewModel.add(it); configuring = null },
            onDismiss = { configuring = null },
        )
    }
}

@Composable
private fun CartLineRow(item: CartLine, catalog: Catalog, setQuantity: (OrderLine, Int) -> Unit) {
    val selection = item.line.selection
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val size = catalog.product(selection.productId)?.sizes?.find { it.id == selection.sizeId }?.name
                val options = selection.options.filterValues { it > 0 }
                    .map { (id, quantity) -> catalog.optionName(id) + if (quantity > 1) " x$quantity" else "" }
                Text((listOf(listOfNotNull(item.name, size).joinToString(" ")) + options).joinToString(", "))
                if (item.violations.isEmpty()) {
                    val total = unitPrice(selection, catalog) * item.line.quantity
                    Text(total.formatBdt(), style = MaterialTheme.typography.bodySmall)
                }
            }
            Stepper(item.line.quantity, min = 0) { setQuantity(item.line, it) }
        }
        item.violations.forEach { ErrorText(it.message) }
    }
}

@Composable
private fun CouponField(saved: String?, apply: (String) -> Unit) {
    var text by rememberSaveable(saved) { mutableStateOf(saved.orEmpty()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(text, { text = it }, Modifier.weight(1f), label = { Text("Coupon") }, singleLine = true)
        TextButton(onClick = { apply(text) }) { Text("Apply") }
    }
}

@Composable
fun Stepper(value: Int, min: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onChange(value - 1) }, enabled = value > min) { Text("-") }
        Text("$value")
        TextButton(onClick = { onChange(value + 1) }) { Text("+") }
    }
}

private val selectionSaver = Saver<Selection, String>(
    save = { Json.encodeToString(it) },
    restore = { Json.decodeFromString(it) },
)

@Composable
private fun ItemDialog(product: Product, catalog: Catalog, onAdd: (OrderLine) -> Unit, onDismiss: () -> Unit) {
    var selection by rememberSaveable(stateSaver = selectionSaver) { mutableStateOf(Selection(product.id)) }
    var quantity by rememberSaveable { mutableIntStateOf(1) }
    val violations = validate(selection, product, catalog)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(product.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (product.sizes.isNotEmpty()) {
                    Text("Size")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        product.sizes.forEach { size ->
                            FilterChip(
                                selected = selection.sizeId == size.id,
                                onClick = { selection = selection.copy(sizeId = size.id) },
                                label = { Text("${size.name} +${size.priceDelta.formatBdt()}") },
                            )
                        }
                    }
                }
                catalog.groupsOf(product).forEach { group ->
                    GroupPicker(group, selection) { selection = it }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Quantity", Modifier.weight(1f))
                    Stepper(quantity, min = 1) { quantity = it }
                }
                violations.forEach { ErrorText(it.message) }
                if (violations.isEmpty()) Text("Unit price ${unitPrice(selection, catalog).formatBdt()}")
            }
        },
        confirmButton = {
            Button(onClick = { onAdd(OrderLine(selection, quantity)) }, enabled = violations.isEmpty()) {
                Text("Add to order")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Chips when an option can be picked only once, a stepper otherwise. The controls do not enforce
 * the limits: validate() does, so the cashier always sees which rule was broken.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupPicker(group: ModifierGroup, selection: Selection, onChange: (Selection) -> Unit) {
    fun set(id: String, quantity: Int) = onChange(
        selection.copy(options = (selection.options + (id to quantity)).filterValues { it > 0 })
    )
    Text(group.name, Modifier.padding(top = 8.dp))
    val single = group.max == 1 || group.maxPerOption == 1
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        group.options.forEach { option ->
            val quantity = selection.options[option.id] ?: 0
            val label = "${option.name} +${option.price.formatBdt()}"
            if (single) {
                FilterChip(
                    selected = quantity > 0,
                    onClick = { set(option.id, if (quantity > 0) 0 else 1) },
                    label = { Text(label) },
                )
            } else {
                Box { Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label)
                    Stepper(quantity, min = 0) { set(option.id, it) }
                } }
            }
        }
    }
}
