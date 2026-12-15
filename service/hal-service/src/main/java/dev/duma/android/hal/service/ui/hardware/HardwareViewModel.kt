package dev.duma.android.hal.service.ui.hardware

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** [lists] is null while the service is not running; [loaded] is false until the first read. */
data class HardwareUiState(val loaded: Boolean = false, val lists: HardwareListsUi? = null)

/** The detail page currently shown (what [HardwareViewModel.show] was last given). */
sealed interface HardwareDetail {
    data object None : HardwareDetail
    data class Plugin(val state: DetailState<PluginDetailUi>) : HardwareDetail
    data class Interface(val state: DetailState<InterfaceDetailUi>) : HardwareDetail
}

/**
 * Hardware state: the lists and the open detail page, re-read from [backend] every [pollMillis] while
 * something observes them, and right after each write (so a switch or a reorder shows the registry's
 * answer, not the UI's guess). Which page is open is navigation state owned by the UI; it tells the
 * view model with [show].
 */
class HardwareViewModel(
    private val backend: HardwareBackend,
    private val onChanged: () -> Unit = {},
    pollMillis: Long = 1_000,
    private val io: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val refreshes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val ticks = merge(flow { while (true) { emit(Unit); delay(pollMillis) } }, refreshes)
    private val shown = MutableStateFlow<HardwareRef?>(null)

    val uiState: StateFlow<HardwareUiState> = ticks
        .map { HardwareUiState(loaded = true, lists = backend.readLists()) }
        .distinctUntilChanged()
        .flowOn(io)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HardwareUiState())

    val detail: StateFlow<HardwareDetail> = combine(ticks, shown) { _, ref ->
        when (ref) {
            null -> HardwareDetail.None
            is HardwareRef.Plugin -> HardwareDetail.Plugin(backend.readPlugin(ref.id))
            is HardwareRef.Interface -> HardwareDetail.Interface(backend.readInterface(ref.id))
        }
    }
        .distinctUntilChanged()
        .flowOn(io)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HardwareDetail.None)

    /** Tells the view model which page is open (null = none). */
    fun show(ref: HardwareRef?) {
        shown.value = ref
    }

    fun setPluginSetting(pluginId: String, key: String, value: Boolean) = write { backend.setPluginSetting(pluginId, key, value) }

    fun setExperimental(pluginId: String, enabled: Boolean) = write { backend.setExperimental(pluginId, enabled) }

    fun setProviderEnabled(interfaceId: String, pluginId: String, enabled: Boolean) =
        write { backend.setProviderEnabled(interfaceId, pluginId, enabled) }

    fun moveProvider(interfaceId: String, pluginId: String, delta: Int) = write { backend.moveProvider(interfaceId, pluginId, delta) }

    fun setImplementation(pluginId: String, choice: ImplementationChoice) = write { backend.setImplementation(pluginId, choice) }

    /**
     * Writes are read-modify-write on the registry (a move reads the provider list and writes the new order), so
     * they run one after another, in the order they were made; two quick moves would otherwise read the same list.
     */
    private val writes = Channel<() -> Unit>(Channel.UNLIMITED)

    init {
        viewModelScope.launch(io) {
            for (action in writes) {
                action()
                refreshes.tryEmit(Unit)
                onChanged()
            }
        }
    }

    private fun write(action: () -> Unit) {
        writes.trySend(action)
    }
}
