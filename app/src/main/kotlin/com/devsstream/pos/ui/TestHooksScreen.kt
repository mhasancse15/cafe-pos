package com.devsstream.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.devsstream.pos.backend.FailureMode
import com.devsstream.pos.backend.FakePosApi
import com.devsstream.pos.data.CatalogRepository
import com.devsstream.pos.domain.SHOP_ZONE
import com.devsstream.pos.domain.TrustedClock
import com.devsstream.pos.domain.TrustedTime
import com.devsstream.pos.platform.AndroidConnectivity
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeParseException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HooksState(
    val serverTime: Instant,
    val appTime: TrustedTime?,
    val failureMode: FailureMode,
    val catalogVersion: Int?,
    val serverOrders: List<String>,
)

/** The Appendix C test hooks. The only screen that knows the server is a fake. */
@HiltViewModel
class TestHooksViewModel @Inject constructor(
    private val server: FakePosApi,
    private val connectivity: AndroidConnectivity,
    private val catalogs: CatalogRepository,
    private val clock: TrustedClock,
) : ViewModel() {
    val offline = connectivity.forceOffline

    private val everySecond = flow { while (true) { emit(Unit); delay(1_000) } }

    val state = combine(everySecond, catalogs.catalog) { _, catalog ->
        HooksState(
            server.serverTime(), clock.now(), server.failureMode, catalog?.version,
            server.orders().map { "${it.receiptNo}  ${it.clientOrderId.take(13)}" },
        )
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The app then learns the new time from its next response, as it would with a real server. */
    fun setServerTime(time: LocalDateTime) = change { server.setServerTime(time.atZone(SHOP_ZONE).toInstant()) }

    fun bumpCatalog() = change { server.bumpCatalogToV2() }

    fun setFailureMode(mode: FailureMode) { server.failureMode = mode }

    fun setOffline(offline: Boolean) { connectivity.forceOffline.value = offline }

    private fun change(hook: () -> Unit) = viewModelScope.launch(Dispatchers.IO) {
        hook()
        catalogs.refreshUntilSuccess()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TestHooksScreen(viewModel: TestHooksViewModel = hiltViewModel()) {
    val state = viewModel.state.collectAsStateWithLifecycle().value ?: return
    val offline by viewModel.offline.collectAsStateWithLifecycle()
    var time by rememberSaveable { mutableStateOf("2026-11-20T15:30:00") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Test hooks", style = MaterialTheme.typography.headlineSmall)
        Text("Server clock: ${state.serverTime.formatShopTime()}")
        Text("App's server time: ${state.appTime?.instant?.formatShopTime() ?: "unknown"}")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(time, { time = it }, Modifier.weight(1f), label = { Text("Dhaka time") }, singleLine = true)
            val parsed = try { LocalDateTime.parse(time) } catch (_: DateTimeParseException) { null }
            Button(onClick = { parsed?.let { viewModel.setServerTime(it) } }, enabled = parsed != null) { Text("Set") }
        }
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("No network", Modifier.weight(1f))
            Switch(offline, viewModel::setOffline)
        }
        Text("API failures")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FailureMode.entries.forEach { mode ->
                FilterChip(
                    selected = mode == state.failureMode,
                    onClick = { viewModel.setFailureMode(mode) },
                    label = { Text(mode.name) },
                )
            }
        }
        HorizontalDivider()
        Text("Catalog version: ${state.catalogVersion ?: "-"}")
        OutlinedButton(onClick = { viewModel.bumpCatalog() }, Modifier.fillMaxWidth()) { Text("Change to catalog version 2") }
        HorizontalDivider()
        Text("Orders on the server: ${state.serverOrders.size}")
        state.serverOrders.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
