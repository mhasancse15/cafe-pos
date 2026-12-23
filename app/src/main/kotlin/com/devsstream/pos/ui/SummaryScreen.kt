package com.devsstream.pos.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.devsstream.pos.data.DayTotals
import com.devsstream.pos.data.PosDatabase
import com.devsstream.pos.data.TopItem
import com.devsstream.pos.domain.TrustedClock
import com.devsstream.pos.domain.businessDay
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

data class SummaryState(val day: String, val days: List<String>, val totals: DayTotals, val top: TopItem?)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SummaryViewModel @Inject constructor(db: PosDatabase, clock: TrustedClock) : ViewModel() {
    private val dao = db.orders()

    /** Null means "today", which moves on at midnight in Dhaka. */
    private val picked = MutableStateFlow<String?>(null)
    private val today = flow {
        while (true) {
            emit(clock.now()?.instant?.businessDay()?.toString())
            delay(1_000)
        }
    }.distinctUntilChanged()

    val state = combine(picked, today) { picked, today -> (picked ?: today) to today }
        .flatMapLatest { (day, today) ->
            if (day == null) return@flatMapLatest flowOf(null)
            combine(dao.observeBusinessDays(), dao.observeTotals(day), dao.observeTopItem(day)) { days, totals, top ->
                SummaryState(day, (days + listOfNotNull(today)).distinct().sortedDescending(), totals, top)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun pick(day: String) { picked.value = day }
}

@Composable
fun SummaryScreen(viewModel: SummaryViewModel = hiltViewModel()) {
    val state = viewModel.state.collectAsStateWithLifecycle().value ?: return
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Sales summary", style = MaterialTheme.typography.headlineSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            state.days.forEach { day ->
                FilterChip(selected = day == state.day, onClick = { viewModel.pick(day) }, label = { Text(day) })
            }
        }
        AmountRow("Total payable (BDT)", state.totals.payable, bold = true)
        AmountRow("Cash", state.totals.cash)
        AmountRow("Card", state.totals.card)
        Text("Orders: ${state.totals.orders}")
        Text("Top item: " + (state.top?.let { "${it.name} (${it.units} units)" } ?: "-"))
        Text("Not yet synced: ${state.totals.unsynced}")
    }
}
