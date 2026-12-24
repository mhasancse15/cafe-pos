package com.devsstream.pos.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

data class DaySummary(val day: String, val totals: DayTotals, val top: TopItem?)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SummaryViewModel @Inject constructor(db: PosDatabase, clock: TrustedClock) : ViewModel() {
    private val dao = db.orders()

    /** Every business day with sales, and today, newest first. */
    private val days = combine(dao.observeBusinessDays(), clock.businessDays()) { days, today ->
        (days + listOfNotNull(today)).distinct().sortedDescending()
    }.distinctUntilChanged()

    val state = days.flatMapLatest { days ->
        if (days.isEmpty()) flowOf(emptyList()) else combine(days.map(::observeDay)) { it.toList() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private fun observeDay(day: String) =
        combine(dao.observeTotals(day), dao.observeTopItem(day)) { totals, top -> DaySummary(day, totals, top) }
}

private val dayFormat = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)
private val weekdayFormat = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)

@Composable
fun SummaryScreen(viewModel: SummaryViewModel = hiltViewModel()) {
    val days by viewModel.state.collectAsStateWithLifecycle()

    PageHeader("Sales summary")
    LazyColumn(Modifier.fillMaxSize()) {
        items(days, key = { it.day }) {
            RowDivider()
            DaySection(it)
        }
    }
}

@Composable
private fun DaySection(summary: DaySummary) = Section(spacing = 6.dp) {
    val date = LocalDate.parse(summary.day)
    val totals = summary.totals
    SectionHeader(date.format(weekdayFormat), date.format(dayFormat))
    AmountRow("Total payable (BDT)", totals.payable, bold = true)
    AmountRow("Cash", totals.cash)
    AmountRow("Card", totals.card)
    TextRow("Orders", "${totals.orders}")
    TextRow("Top item", summary.top?.let { "${it.name} (${plural(it.units, "unit")})" } ?: "-")
    TextRow("Not yet synced", "${totals.unsynced}")
}

@Composable
private fun TextRow(label: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    Text(value, style = MaterialTheme.typography.bodyMedium)
}
