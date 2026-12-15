package dev.duma.android.hal.client.core

import kotlinx.serialization.Serializable

/** Snapshot of what the embedded runtime can run in this process. */
@Serializable
data class LocalCatalog(
    val plugins: List<LocalPluginEntry> = emptyList(),
    /** interfaceId -> InterfaceContract JSON. */
    val interfaceContracts: Map<String, String> = emptyMap(),
)

@Serializable
data class LocalPluginEntry(
    val pluginId: String,
    val version: Int,
    val available: Boolean,
    val shared: Boolean,
    /** Own provider component when [shared]; what HAL's `implementation.sourceId` is compared with. */
    val sourceId: String? = null,
    val buildVersionCode: Long? = null,
    val buildVersionName: String? = null,
    /** hal-contract `PluginDescriptor` JSON. */
    val descriptorJson: String,
    val methods: List<String> = emptyList(),
    val events: List<String> = emptyList(),
    val interfaces: List<LocalInterfaceBinding> = emptyList(),
    val definedInterfaces: List<String> = emptyList(),
    /**
     * Set by the runtime when HAL chose another copy of this SHARED plugin and the local instance was disposed
     * via `releaseOwnership`. Local execution is still allowed and reclaims ownership.
     */
    val ownershipReleased: Boolean = false,
    /**
     * HAL currently holds a live REMOTE lease on this instance, so HAL has chosen this copy and that choice is
     * authoritative: it is fresher than any remote catalog snapshot. Published atomically with
     * [ownershipReleased] (the REMOTE acquire clears the release and sets this in the same snapshot), so the
     * ownership coordinator never hands over a copy HAL is activating.
     */
    val remoteLeased: Boolean = false,
)

@Serializable
data class LocalInterfaceBinding(
    val interfaceId: String,
    val priority: Int,
    val features: List<String> = emptyList(),
)
