package dev.duma.android.hal.service.ui.shell

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.duma.android.hal.service.ui.overview.OverviewMapper
import dev.duma.android.hal.service.ui.overview.OverviewService
import dev.duma.android.hal.service.ui.state.HalStateRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** What the app bar and navigation need on every destination. */
data class ShellUiState(
    val service: OverviewService = OverviewService.Starting,
    /** Dot on the Overview destination while "Needs attention" is not empty. */
    val attentionBadge: Boolean = false,
    val stopDialogVisible: Boolean = false,
)

/** Owns service actions and the Stop confirmation so every destination shares them. */
class ShellViewModel(private val repository: HalStateRepository) : ViewModel() {
    private val stopDialog = MutableStateFlow(false)

    val uiState: StateFlow<ShellUiState> = combine(repository.snapshot, stopDialog) { snap, dialog ->
        ShellUiState(
            service = OverviewMapper.map(snap).service,
            attentionBadge = OverviewMapper.attention(snap).isNotEmpty(),
            stopDialogVisible = dialog,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ShellUiState())

    fun start() = repository.start()

    fun requestStop() = stopDialog.update { true }

    fun dismissStop() = stopDialog.update { false }

    fun confirmStop() {
        stopDialog.update { false }
        repository.stop()
    }

    fun refresh() = repository.refresh()
}
