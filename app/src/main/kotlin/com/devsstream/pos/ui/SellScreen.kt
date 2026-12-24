package com.devsstream.pos.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.devsstream.pos.R
import com.devsstream.pos.domain.Catalog
import com.devsstream.pos.domain.ModifierGroup
import com.devsstream.pos.domain.OrderLine
import com.devsstream.pos.domain.Product
import com.devsstream.pos.domain.Selection
import com.devsstream.pos.domain.formatBdt
import com.devsstream.pos.domain.unitPrice
import com.devsstream.pos.domain.validate
import kotlinx.serialization.json.Json

private fun categoryTitle(category: String) = category.lowercase().replaceFirstChar { it.uppercase() }

private fun priceLabel(product: Product) =
    (if (product.sizes.isEmpty()) "" else "From ") + "${product.basePrice.formatBdt()} BDT"

/** Menu and Cart behind one switch, with a bar at the bottom that leads to the next step. */
@Composable
fun ColumnScope.SellScreen(showCart: Boolean, onShowCart: (Boolean) -> Unit, viewModel: SellViewModel = hiltViewModel()) {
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
    val units = current.cart.sumOf { it.line.quantity }

    PageHeader(
        title = "New sale",
        eyebrow = current.time.instant.formatShopTime(),
        trailing = { OnlineChip(current.online) },
    ) {
        if (!current.time.verified) Notice("Time not verified: the phone restarted while offline", Tone.WARNING)
        Segmented(listOf("Menu", if (units == 0) "Cart" else "Cart ($units)"), if (showCart) 1 else 0) {
            onShowCart(it == 1)
        }
    }
    Column(Modifier.weight(1f)) {
        if (showCart) CartPage(current, message, viewModel) else MenuPage(current.catalog) { configuring = it }
    }
    val payable = current.preview?.payable?.formatBdt()
    val caption = if (payable == null) "Fix the marked items first" else "Payable (BDT)"
    when {
        current.cart.isEmpty() -> Unit
        showCart -> ActionBar(caption, payable.orEmpty(), "Pay", payable != null) { viewModel.pay() }
        else -> ActionBar(caption, payable.orEmpty(), "View cart") { onShowCart(true) }
    }

    configuring?.let(current.catalog::product)?.let { product ->
        ItemSheet(
            product, current.catalog,
            onAdd = { viewModel.add(it); configuring = null },
            onDismiss = { configuring = null },
        )
    }
}

@Composable
private fun MenuPage(catalog: Catalog, onPick: (String) -> Unit) = SectionPage {
    catalog.products.groupBy { it.category }.forEach { (category, products) ->
        Section(spacing = 0.dp) {
            SectionHeader("Menu", categoryTitle(category))
            products.forEachIndexed { index, product ->
                if (index > 0) RowDivider()
                ListRow(
                    R.drawable.ic_restaurant, Tone.PRIMARY, product.name, priceLabel(product),
                    Modifier.clickable(role = Role.Button) { onPick(product.id) }.padding(vertical = 14.dp),
                ) { StatusChip("Add", Tone.PRIMARY) }
            }
        }
    }
}

@Composable
private fun CartPage(state: SellState, message: String?, viewModel: SellViewModel) = SectionPage {
    Section {
        SectionHeader("Cart", "Items")
        if (state.cart.isEmpty()) {
            EmptyState(R.drawable.ic_shopping_cart, "The cart is empty", "Pick something from the menu to start an order.")
        }
        state.cart.forEachIndexed { index, item ->
            if (index > 0) RowDivider()
            CartLineRow(item, state.catalog, viewModel::setQuantity)
        }
        message?.let { Notice(it) }
    }
    if (state.cart.isEmpty()) return@SectionPage
    Section {
        SectionHeader("Discount", "Coupon")
        CouponField(state.coupon) { viewModel.setCoupon(it) }
    }
    state.preview?.let {
        Section(spacing = 8.dp) {
            SectionHeader("Total", "Price details")
            BreakdownView(it.breakdown(), showLines = false)
        }
    }
}

@Composable
private fun CartLineRow(item: CartLine, catalog: Catalog, setQuantity: (OrderLine, Int) -> Unit) {
    val selection = item.line.selection
    val product = catalog.product(selection.productId)
    val size = product?.sizes?.find { it.id == selection.sizeId }?.name
    val options = selection.options.filterValues { it > 0 }
        .map { (id, quantity) -> catalog.optionName(id) + if (quantity > 1) " x$quantity" else "" }
    val total = if (item.violations.isEmpty()) {
        (unitPrice(selection, catalog) * item.line.quantity).formatBdt()
    } else null
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ListRow(
            R.drawable.ic_restaurant, if (item.violations.isEmpty()) Tone.PRIMARY else Tone.ERROR,
            listOfNotNull(item.name, size).joinToString(" "),
            (options + listOfNotNull(total)).joinToString(" · "),
        ) { Stepper(item.line.quantity, min = 0) { setQuantity(item.line, it) } }
        item.violations.forEach { ErrorText(it.message) }
    }
}

@Composable
private fun CouponField(saved: String?, apply: (String) -> Unit) {
    var text by rememberSaveable(saved) { mutableStateOf(saved.orEmpty()) }
    FieldWithButton("Coupon code", text, { text = it }, "Apply", { apply(text) }, primary = false)
}

@Composable
fun Stepper(value: Int, min: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StepButton(R.drawable.ic_remove, "Decrease", value > min) { onChange(value - 1) }
        Text(
            "$value", Modifier.widthIn(min = 28.dp),
            textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
        )
        StepButton(R.drawable.ic_add, "Increase", true) { onChange(value + 1) }
    }
}

@Composable
private fun StepButton(icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) = OutlinedIconButton(
    onClick, Modifier.size(36.dp), enabled, CircleShape,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
) { Icon(painterResource(icon), label, Modifier.size(18.dp)) }

private val selectionSaver = Saver<Selection, String>(
    save = { Json.encodeToString(it) },
    restore = { Json.decodeFromString(it) },
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ItemSheet(product: Product, catalog: Catalog, onAdd: (OrderLine) -> Unit, onDismiss: () -> Unit) {
    var selection by rememberSaveable(stateSaver = selectionSaver) { mutableStateOf(Selection(product.id)) }
    var quantity by rememberSaveable { mutableIntStateOf(1) }
    val violations = validate(selection, product, catalog)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(start = PageMargin, end = PageMargin, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ListRow(R.drawable.ic_restaurant, Tone.PRIMARY, product.name, priceLabel(product))
            if (product.sizes.isNotEmpty()) {
                RowDivider()
                Eyebrow("Size")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    product.sizes.forEach { size ->
                        ChoiceCard(
                            selection.sizeId == size.id, { selection = selection.copy(sizeId = size.id) },
                            size.name, "+${size.priceDelta.formatBdt()}",
                        )
                    }
                }
            }
            catalog.groupsOf(product).forEach { group -> GroupPicker(group, selection) { selection = it } }
            RowDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Quantity", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Stepper(quantity, min = 1) { quantity = it }
            }
            if (violations.isNotEmpty()) Notice(violations.joinToString("\n") { it.message }, Tone.WARNING)
        }
        val valid = violations.isEmpty()
        ActionBar(
            if (valid) "Unit price ${unitPrice(selection, catalog).formatBdt()}" else "Not ready to add",
            if (valid) (unitPrice(selection, catalog) * quantity).formatBdt() else "",
            "Add to order", valid,
        ) { onAdd(OrderLine(selection, quantity)) }
    }
}

/**
 * Cards when an option can be picked only once, a stepper otherwise. The controls do not enforce
 * the limits: validate() does, so the cashier always sees which rule was broken.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupPicker(group: ModifierGroup, selection: Selection, onChange: (Selection) -> Unit) {
    fun set(id: String, quantity: Int) = onChange(
        selection.copy(options = (selection.options + (id to quantity)).filterValues { it > 0 })
    )
    RowDivider()
    Eyebrow(group.name)
    val single = group.max == 1 || group.maxPerOption == 1
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        group.options.forEach { option ->
            val quantity = selection.options[option.id] ?: 0
            val price = "+${option.price.formatBdt()}"
            if (single) {
                ChoiceCard(quantity > 0, { set(option.id, if (quantity > 0) 0 else 1) }, option.name, price)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(option.name, style = MaterialTheme.typography.titleSmall)
                        Meta(price)
                    }
                    Stepper(quantity, min = 0) { set(option.id, it) }
                }
            }
        }
    }
}
