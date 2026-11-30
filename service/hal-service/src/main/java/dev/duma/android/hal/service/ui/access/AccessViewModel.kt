package dev.duma.android.hal.service.ui.access

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Access state. Tokens and the request log are live database queries, so a revoke (or a request that
 * resolves while the screen is open) shows up without a refresh; the token list is re-evaluated every
 * [tickMillis] so expiry texts and expired tokens stay right. Sign-in settings are preferences, re-read
 * after each write. Revoking is two steps: [requestRevoke] opens the confirmation (state in [pendingRevoke]),
 * [confirmRevoke] does it.
 */
class AccessViewModel(
    private val backend: AccessBackend,
    serviceRunning: Flow<Boolean>,
    private val onChanged: () -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
    tickMillis: Long = 30_000,
    private val io: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private val ticks = flow { while (true) { emit(Unit); delay(tickMillis) } }

    /** Stopped service: the spec shows [TokensUiState.ServiceStopped] instead of the list. */
    val tokens: StateFlow<TokensUiState> = combine(backend.tokens().catch { emit(emptyList()) }, serviceRunning, ticks) { entities, running, _ ->
        if (!running) TokensUiState.ServiceStopped else TokensUiState.Ready(TokenMapper.list(entities, clock()))
    }.flowOn(io).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TokensUiState.Loading)

    val requests: StateFlow<RequestsUiState> = backend.requests().catch { emit(emptyList()) }
        .map { RequestsUiState(loaded = true, items = RequestMapper.list(it)) }
        .flowOn(io).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RequestsUiState())

    private val messageChannel = Channel<AccessMessage>(Channel.BUFFERED)
    val messages = messageChannel.receiveAsFlow()

    // ------------------------------------------------------------------ revoke

    private val _pendingRevoke = MutableStateFlow<Long?>(null)

    /** Id of the token whose revoke confirmation is open. */
    val pendingRevoke: StateFlow<Long?> = _pendingRevoke

    fun requestRevoke(id: Long) { _pendingRevoke.value = id }

    fun dismissRevoke() { _pendingRevoke.value = null }

    fun confirmRevoke() {
        val id = _pendingRevoke.value ?: return
        _pendingRevoke.value = null
        val name = (tokens.value as? TokensUiState.Ready)?.items?.firstOrNull { it.id == id }?.name ?: return
        viewModelScope.launch(io) {
            try {
                backend.revoke(id)
                messageChannel.trySend(AccessMessage.Revoked(id, name))
            } catch (_: Exception) {
                messageChannel.trySend(AccessMessage.RevokeFailed(name))
            }
            onChanged()
        }
    }

    // ------------------------------------------------------------------ sign-in

    private val facts = MutableStateFlow(backend.readSignIn())
    private val keyShown = MutableStateFlow(false)
    private val revealedKey = MutableStateFlow<String?>(null)

    val signIn: StateFlow<SignInUiState> = combine(facts, keyShown, revealedKey) { f, shown, key ->
        SignInUiState(f.superAllowed, f.deviceKeyEnabled, keyShown = shown && f.deviceKeyEnabled, deviceKey = key.takeIf { shown && f.deviceKeyEnabled })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SignInUiState())

    /** Re-reads the preferences (the classic dashboard can change them too). */
    fun refreshSignIn() { facts.value = backend.readSignIn() }

    fun setSuperAllowed(allowed: Boolean) {
        backend.setSuperAllowed(allowed)
        refreshSignIn()
    }

    fun setDeviceKeyEnabled(enabled: Boolean) {
        backend.setDeviceKeyEnabled(enabled)
        if (!enabled) hideKey()
        refreshSignIn()
    }

    fun showKey() {
        revealedKey.value = backend.deviceKey()
        keyShown.value = true
    }

    /** Masks the key again and forgets it. Called on Hide and whenever the screen stops. */
    fun hideKey() {
        keyShown.value = false
        revealedKey.value = null
    }

    /** The key for the clipboard. Not kept in any state. */
    fun deviceKeyForCopy(): String = backend.deviceKey()
}
