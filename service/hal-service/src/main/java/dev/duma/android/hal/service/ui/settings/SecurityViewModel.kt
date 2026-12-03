package dev.duma.android.hal.service.ui.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** [deviceKey] is only filled while the key is revealed. */
@Immutable
data class SecurityUiState(
    val superAllowed: Boolean = false,
    val deviceKeyEnabled: Boolean = false,
    val keyShown: Boolean = false,
    val deviceKey: String? = null,
)

/**
 * Settings -> Security: super permissions in requests and the device key. Preferences, re-read after each write.
 * The key is in state only while revealed; the host masks it whenever the app stops.
 */
class SecurityViewModel(private val backend: SecurityBackend) : ViewModel() {
    private val facts = MutableStateFlow(backend.read())
    private val keyShown = MutableStateFlow(false)
    private val revealedKey = MutableStateFlow<String?>(null)

    val state: StateFlow<SecurityUiState> = combine(facts, keyShown, revealedKey) { f, shown, key ->
        SecurityUiState(f.superAllowed, f.deviceKeyEnabled, keyShown = shown && f.deviceKeyEnabled, deviceKey = key.takeIf { shown && f.deviceKeyEnabled })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SecurityUiState())

    /** Re-reads the preferences (the classic dashboard can change them too). */
    fun refresh() { facts.value = backend.read() }

    fun setSuperAllowed(allowed: Boolean) {
        backend.setSuperAllowed(allowed)
        refresh()
    }

    fun setDeviceKeyEnabled(enabled: Boolean) {
        backend.setDeviceKeyEnabled(enabled)
        if (!enabled) hideKey()
        refresh()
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
