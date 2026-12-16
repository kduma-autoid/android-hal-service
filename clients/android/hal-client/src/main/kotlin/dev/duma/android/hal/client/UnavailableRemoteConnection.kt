package dev.duma.android.hal.client

import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.RemoteConnection
import dev.duma.android.hal.client.core.RemoteSession
import dev.duma.android.hal.client.core.ServiceUnavailableException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow

/** The remote side of [HalMode.LOCAL_ONLY]: permanently UNAVAILABLE, never binds anything. */
internal object UnavailableRemoteConnection : RemoteConnection {
    override val state: StateFlow<ConnectionState> = MutableStateFlow(ConnectionState.UNAVAILABLE).asStateFlow()
    override val events: Flow<HalEvent> = emptyFlow()
    override val sessions: StateFlow<RemoteSession?> = MutableStateFlow<RemoteSession?>(null).asStateFlow()

    override suspend fun connect(): RemoteSession =
        throw ServiceUnavailableException("HAL Service access is disabled (HalMode.LOCAL_ONLY)")

    override fun disconnect() {}
    override fun dispose() {}
}
