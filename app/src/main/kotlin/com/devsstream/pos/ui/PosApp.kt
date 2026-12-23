package com.devsstream.pos.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private enum class Tab(val label: String) {
    SELL("Sell"), ORDERS("Orders"), SUMMARY("Summary"), TEST("Test hooks")
}

@Composable
fun PosApp(payment: PaymentViewModel = hiltViewModel()) = MaterialTheme {
    var tab by rememberSaveable { mutableStateOf(Tab.SELL) }
    val order by payment.order.collectAsStateWithLifecycle()

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach {
                    NavigationBarItem(
                        selected = tab == it,
                        onClick = { tab = it },
                        icon = {},
                        label = { Text(it.label) },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            when (tab) {
                // An unfinished order always comes back here, also after a kill.
                Tab.SELL -> order?.let { PaymentScreen(it, payment) } ?: SellScreen()
                Tab.ORDERS -> OrdersScreen()
                Tab.SUMMARY -> SummaryScreen()
                Tab.TEST -> TestHooksScreen()
            }
        }
    }
}
