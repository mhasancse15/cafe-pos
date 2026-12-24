package com.devsstream.pos.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.devsstream.pos.R
import com.devsstream.pos.data.OrderStatus

private enum class Tab(val label: String, @param:DrawableRes val icon: Int, @param:DrawableRes val selectedIcon: Int) {
    SELL("Sell", R.drawable.ic_shopping_cart, R.drawable.ic_shopping_cart_filled),
    ORDERS("Orders", R.drawable.ic_receipt, R.drawable.ic_receipt_filled),
    SUMMARY("Summary", R.drawable.ic_bar_chart, R.drawable.ic_bar_chart_filled),
    TEST("Test hooks", R.drawable.ic_build, R.drawable.ic_build_filled),
}

@Composable
fun PosApp(payment: PaymentViewModel = hiltViewModel()) = PosTheme {
    var tab by rememberSaveable { mutableStateOf(Tab.SELL) }
    // Kept here so that "Back to cart" on the payment screen returns to the cart, not to the menu.
    var showCart by rememberSaveable { mutableStateOf(false) }
    val order by payment.order.collectAsStateWithLifecycle()
    val tabStates = rememberSaveableStateHolder()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        bottomBar = { BottomBar(tab) { tab = it } },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            tabStates.SaveableStateProvider(tab.name) {
                when (tab) {
                    // An unfinished order always comes back here, also after a kill.
                    Tab.SELL -> order?.takeIf { it.order.status != OrderStatus.CANCELLED }?.let {
                        PaymentScreen(it, payment, onNewOrder = { showCart = false; payment.done() })
                    } ?: SellScreen(showCart, { showCart = it })
                    Tab.ORDERS -> OrdersScreen()
                    Tab.SUMMARY -> SummaryScreen()
                    Tab.TEST -> TestHooksScreen()
                }
            }
        }
    }
}

/** White bar with a line on top; the active icon sits in a lavender pill. */
@Composable
private fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    Column(Modifier.background(MaterialTheme.colorScheme.surface).navigationBarsPadding()) {
        RowDivider()
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            Tab.entries.forEach { tab ->
                val on = tab == selected
                val color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                Column(
                    Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                        .selectable(on, role = Role.Tab) { onSelect(tab) }
                        .padding(top = 8.dp, bottom = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        Modifier.clip(CircleShape)
                            .background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            painterResource(if (on) tab.selectedIcon else tab.icon), null,
                            Modifier.size(20.dp), tint = color,
                        )
                    }
                    Text(tab.label, color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
}
