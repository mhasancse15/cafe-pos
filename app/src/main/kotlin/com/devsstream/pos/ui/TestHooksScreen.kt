package com.devsstream.pos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Switch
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

    PageHeader("Test hooks", eyebrow = "Fake server")
    SectionPage {
        Section {
            SectionHeader("Clock", "Server time")
            Meta("Server clock: ${state.serverTime.formatShopTime()}")
            Meta("App's server time: ${state.appTime?.instant?.formatShopTime() ?: "unknown"}")
            val parsed = try { LocalDateTime.parse(time) } catch (_: DateTimeParseException) { null }
            FieldWithButton(
                "Dhaka time", time, { time = it }, "Set", { parsed?.let { viewModel.setServerTime(it) } },
                enabled = parsed != null,
            )
        }
        Section {
            SectionHeader("Network", "Failures")
            ListRow(R.drawable.ic_wifi_off, Tone.WARNING, "No network", "The app acts as if it is offline") {
                Switch(offline, viewModel::setOffline)
            }
            RowDivider()
            Eyebrow("API failure mode")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FailureMode.entries.forEach { mode ->
                    ChoiceCard(mode == state.failureMode, { viewModel.setFailureMode(mode) }, mode.name)
                }
            }
        }
        Section {
            SectionHeader("Catalog", "Version ${state.catalogVersion ?: "-"}")
            SecondaryButton("Change to catalog version 2", { viewModel.bumpCatalog() }, Modifier.fillMaxWidth())
        }
        Section(spacing = 4.dp) {
            SectionHeader("Server", "${state.serverOrders.size} orders saved")
            state.serverOrders.forEach { Meta(it) }
        }
    }
}
