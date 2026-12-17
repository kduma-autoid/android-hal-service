package dev.duma.android.hal.contract

import dev.duma.android.hal.descriptor.Contract

// Temporary projection until clients switch to versioned metadata.
private fun Contract.methods() = methods.map { m ->
    val example = m.examples.first()
    MethodDescriptor(m.name, m.description, m.requiredPermission, m.superRequired, m.experimental,
        example.input.toString(), example.output?.toString() ?: "{}")
}
private fun Contract.events() = events.map { e ->
    EventDescriptor(e.name, e.description, e.requiredPermission, e.experimental, e.examples.first().payload.toString())
}

fun Contract.toInterfaceContract() = InterfaceContract(
    id, version, methods(), events(),
    features.map { (key, value) -> InterfaceFeature(key, value, methods.filter { it.feature == key }.map { it.name }) },
    experimental, description = description
)

fun Contract.toPluginDescriptor(capabilities: List<String>): PluginDescriptor {
    val commands = methods()
    val notifications = events()
    val groups = (methods.map { it.group } + events.map { it.group }).distinct().map { group ->
        DescriptorGroup(group, commands.filterIndexed { i, _ -> methods[i].group == group },
            notifications.filterIndexed { i, _ -> events[i].group == group })
    }
    return PluginDescriptor(id, name, version, experimental, capabilities, groups,
        interfaces = bindings.map { InterfaceBinding(it.interfaceId, it.priority, it.features.toList()) },
        description = description)
}
