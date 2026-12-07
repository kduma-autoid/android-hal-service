package dev.duma.android.hal.service.ui.overview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.duma.android.hal.service.ui.state.HalStateRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Maps the repository snapshot to [OverviewUiState]. Holds no actions: start/stop live on the shell. */
class OverviewViewModel(
    repository: HalStateRepository,
    clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    val uiState: StateFlow<OverviewUiState> = repository.snapshot
        .map { OverviewMapper.map(it, clock()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OverviewUiState())
}
