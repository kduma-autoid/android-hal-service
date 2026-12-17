package dev.duma.android.hal.contract

import kotlinx.serialization.Serializable

/**
 * Plugin declaration — describes its methods and events organized into groups.
 * Used by Dashboard (API listing), system.describe (client queries available API),
 * broadcast configuration, and AIDL serialization (getDescriptorPayload).
 */
@Serializable
data class PluginDescriptor(
    val pluginId: String,
    val name: String,
    val version: Int,
    val experimental: Boolean = false,
    val capabilities: List<String>,
    val groups: List<DescriptorGroup>,
    /** Interfaces this plugin registers (defines). Usually a dedicated definer plugin. */
    val definesInterfaces: List<InterfaceContract> = emptyList(),
    /** Interfaces this plugin provides (implements). Each is an explicit provider opt-in. */
    val interfaces: List<InterfaceBinding> = emptyList(),
    /**
     * Short, human-readable summary shown next to [name]: what the plugin does and which hardware it
     * needs, in one or two sentences. Optional; omitted from JSON when null.
     */
    val description: String? = null,
    val models: Map<String, dev.duma.android.hal.descriptor.Shape> = emptyMap()
) {
    companion object {
        fun withFlatLists(
            pluginId: String,
            name: String,
            version: Int,
            experimental: Boolean = false,
            capabilities: List<String>,
            methods: List<MethodDescriptor> = emptyList(),
            events: List<EventDescriptor> = emptyList(),
            definesInterfaces: List<InterfaceContract> = emptyList(),
            interfaces: List<InterfaceBinding> = emptyList(),
            description: String? = null
        ) = PluginDescriptor(
            pluginId = pluginId,
            name = name,
            version = version,
            experimental = experimental,
            capabilities = capabilities,
            groups = listOf(DescriptorGroup(methods = methods, events = events)),
            definesInterfaces = definesInterfaces,
            interfaces = interfaces,
            description = description
        )
    }
}

val PluginDescriptor.allMethods: List<MethodDescriptor>
    get() = groups.flatMap { it.methods }

val PluginDescriptor.allEvents: List<EventDescriptor>
    get() = groups.flatMap { it.events }

/**
 * A plugin that only registers interface contracts (e.g. `interface.scale`): no methods or events of
 * its own and no interface it provides. UIs list these under interfaces, not among plugins.
 */
val PluginDescriptor.isInterfaceDefinerOnly: Boolean
    get() = definesInterfaces.isNotEmpty() && interfaces.isEmpty() &&
        allMethods.isEmpty() && allEvents.isEmpty()

/**
 * Returns a copy of this descriptor with all experimental content removed.
 *
 * - If the whole plugin is experimental, the result exposes nothing — empty groups, no interfaces
 *   defined and none provided, flag cleared. The `interfaces` bindings must go with the rest: they
 *   are an API surface of their own, the emptiness check treats a binding as a reason to register,
 *   and the cleared flag means the runtime gate would see an ordinary provider. Leaving them would
 *   let an experimental provider into a `stable` build as a normal one.
 * - Otherwise, experimental methods and events are dropped, and groups left empty by that filter
 *   are removed.
 * - Interfaces this plugin *defines* get the same treatment: an experimental contract disappears
 *   entirely, and a stable one loses its experimental methods and events. Without this a stable
 *   build would strip an experimental native method yet keep an experimental interface method.
 *
 * Used by plugins built in the `stable` stability flavor so experimental methods are absent from the
 * descriptor (and, together with the descriptor guard, non-invocable) in production builds.
 */
fun PluginDescriptor.stripExperimental(): PluginDescriptor =
    if (experimental) {
        copy(experimental = false, groups = emptyList(), models = emptyMap(), definesInterfaces = emptyList(), interfaces = emptyList())
    } else {
        copy(
            groups = groups.map { group ->
                group.copy(
                    methods = group.methods.filterNot { it.experimental },
                    events = group.events.filterNot { it.experimental }
                )
            }.filter { it.methods.isNotEmpty() || it.events.isNotEmpty() },
            definesInterfaces = definesInterfaces
                .filterNot { it.experimental }
                .map { contract ->
                    contract.copy(
                        methods = contract.methods.filterNot { it.experimental },
                        events = contract.events.filterNot { it.experimental }
                    )
                }
        )
    }
