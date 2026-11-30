package dev.duma.android.hal.service.ui.connections

import androidx.lifecycle.ViewModel
import dev.duma.android.hal.service.config.ServerConfig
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
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Connections state: transports and the broadcast event list, re-read from [backend] every [pollMillis]
 * while observed and right after each write (a switch shows the transport's answer, not the UI's guess;
 * a failed write puts the switch back and says so in [messages]), plus the Server settings form.
 */
class ConnectionsViewModel(
    private val backend: ConnectionsBackend,
    private val onChanged: () -> Unit = {},
    pollMillis: Long = 1_000,
    private val io: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val refreshes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val ticks = merge(flow { while (true) { emit(Unit); delay(pollMillis) } }, refreshes)

    val uiState: StateFlow<ConnectionsUiState> = ticks
        .map { ConnectionsMapper.map(backend.readTransports(), backend.readServer(), backend.development) }
        .distinctUntilChanged()
        .flowOn(io)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConnectionsUiState())

    val broadcast: StateFlow<BroadcastUiState> = ticks
        .map { ConnectionsMapper.mapBroadcast(backend.readBroadcast()) }
        .distinctUntilChanged()
        .flowOn(io)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BroadcastUiState())

    private val messageChannel = Channel<ConnectionsMessage>(Channel.BUFFERED)
    val messages = messageChannel.receiveAsFlow()

    fun toggle(row: TransportRowUi, enabled: Boolean) = write(ConnectionsMessage.ToggleFailed(row.displayName)) {
        backend.setTransportEnabled(row.id, enabled)
    }

    fun setBroadcastMaster(enabled: Boolean) = write(ConnectionsMessage.BroadcastFailed) {
        backend.setTransportEnabled("broadcast", enabled)
    }

    fun setBroadcastEvent(name: String, enabled: Boolean) = write(ConnectionsMessage.BroadcastFailed) {
        backend.setBroadcastEvent(name, enabled)
    }

    private fun write(failure: ConnectionsMessage, action: () -> Unit) {
        viewModelScope.launch(io) {
            try {
                action()
            } catch (_: Exception) {
                messageChannel.trySend(failure)
            }
            refreshes.tryEmit(Unit)
            onChanged()
        }
    }

    // ------------------------------------------------------------------ server settings

    private var saved = ServerFacts(false, 8400, false)
    private val form = MutableStateFlow(ServerForm(false, "8400", false))
    private val saving = MutableStateFlow(false)
    private val portBusy = MutableStateFlow(false)

    val server: StateFlow<ServerSettingsUiState> = combine(form, saving, portBusy) { f, s, busy -> ConnectionsMapper.serverState(f, saved, s, busy) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ServerSettingsUiState())

    /** Loads the saved settings into the form; call when the Server settings screen opens. */
    fun openServerSettings() {
        saved = backend.readServer()
        saving.value = false
        portBusy.value = false
        form.value = ConnectionsMapper.form(saved)
    }

    fun setCustomPort(on: Boolean) { portBusy.value = false; form.update { it.copy(customPort = on) } }

    /** Keeps digits only and at most five of them. */
    fun setPortText(text: String) { portBusy.value = false; form.update { it.copy(portText = text.filter { c -> c in '0'..'9' }.take(5)) } }

    fun setLan(on: Boolean) { portBusy.value = false; form.update { it.copy(lan = on) } }

    /** Saves the form and restarts the server so it applies. Does nothing while the form is invalid or unchanged. */
    fun saveServer() {
        val state = server.value
        if (!state.canSave) return
        val f = state.form
        val port = ConnectionsMapper.parsePort(f.portText)
        saving.value = true
        viewModelScope.launch(io) {
            // A port that is taken would make the server fail to start after the restart: refuse it here.
            val effective = if (f.customPort) port else ServerConfig.DEFAULT_PORT
            if (effective != null && !backend.isPortAvailable(effective, f.lan)) {
                saving.value = false
                portBusy.value = true
                return@launch
            }
            try {
                backend.saveServer(f.customPort, port, f.lan)
            } catch (_: Exception) {
                saving.value = false
                messageChannel.trySend(ConnectionsMessage.SaveFailed)
                return@launch
            }
            saved = backend.readServer()
            messageChannel.trySend(ConnectionsMessage.SavedRestarting)
            try {
                backend.restart()
            } catch (_: Exception) {
                // The settings are saved; the next start applies them.
            }
            saving.value = false
            refreshes.tryEmit(Unit)
            onChanged()
        }
    }
}
