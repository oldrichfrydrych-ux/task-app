package cz.olda.tasks.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cz.olda.tasks.data.stats.StatsPeriod
import cz.olda.tasks.data.stats.StatsRepository
import cz.olda.tasks.data.stats.StatsSummary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/**
 * Which period the screen is showing, and the summary for it.
 *
 * The period is state and not a setting: it is a way of looking, so it is not written to the
 * database and does not survive leaving the screen. [state] is null until the first emission —
 * **not read yet**, which the screen must not draw as an empty period.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModel(private val repository: StatsRepository) : ViewModel() {

    private val chosen = MutableStateFlow(StatsPeriod.Week)

    val period: StateFlow<StatsPeriod> = chosen

    val state: StateFlow<StatsSummary?> = chosen
        .flatMapLatest { repository.observe(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setPeriod(period: StatsPeriod) = chosen.update { period }
}
