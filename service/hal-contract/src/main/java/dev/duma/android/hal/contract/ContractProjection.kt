package dev.duma.android.hal.contract

import dev.duma.android.hal.descriptor.Contract

import dev.duma.android.hal.descriptor.Shape

fun Contract.toInterfaceContract() = InterfaceContract(
    id, version, methods, events,
    features.map { (key, value) -> InterfaceFeature(key, value, methods.filter { it.feature == key }.map { it.name }) },
    experimental, description = description
)

fun Contract.toPluginDescriptor(capabilities: List<String>, models: Map<String, Shape> = emptyMap()): PluginDescriptor {
    val groups = (methods.map { it.group } + events.map { it.group }).distinct().map { group ->
        DescriptorGroup(group, methods.filter { it.group == group },
            events.filter { it.group == group })
    }
    return PluginDescriptor(id, name, version, experimental, capabilities, groups,
        interfaces = bindings.map { InterfaceBinding(it.interfaceId, it.priority, it.features.toList()) },
        description = description, models = models)
}
