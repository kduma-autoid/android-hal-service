package dev.duma.android.hal.descriptor

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

enum class ValidationMode { OFF, OBSERVE, ENFORCE }

fun interface ExecutionPolicy<R> {
    suspend fun run(block: suspend () -> R): R

    companion object {
        fun <R> direct() = ExecutionPolicy<R> { it() }
        fun <R> serialized(mutex: Mutex) = ExecutionPolicy<R> { block -> mutex.withLock { block() } }
    }
}

data class Violation(val method: String, val path: String, val reason: String)

/** A route is bound once at startup. Descriptor export never constructs the hardware receiver. */
class Registration<H, R>(
    val command: Command,
    val group: String? = null,
    val interfaceHandler: (suspend (H, JsonObject) -> R)? = null,
    val invoke: suspend (H, JsonObject) -> R
)

/** Instance-scoped dispatch table. Shared groups use the same policy instance for all their calls. */
class Registry<H, R>(
    private val receiver: H,
    registrations: List<Registration<H, R>>,
    private val unsupported: (String) -> R,
    private val badRequest: (String) -> R,
    private val mode: ValidationMode = ValidationMode.ENFORCE,
    private val report: (Violation) -> Unit = {},
    private val validator: Validator = Validator(),
    private val features: Set<String> = emptySet(),
    policies: Map<String, ExecutionPolicy<R>> = emptyMap(),
    private val defaultPolicy: ExecutionPolicy<R> = ExecutionPolicy.direct(),
    development: Boolean = false
) {
    private val routes = registrations.filter { development || !it.command.experimental }.associateBy { it.command.name }
    private val execution = policies.toMap()
    val methods = routes.values.map { it.command }

    init {
        require(registrations.distinctBy { it.command.name }.size == registrations.size) { "Duplicate handler" }
        registrations.forEach { require(it.group == null || it.group in execution) { "Unknown policy ${it.group}" } }
    }

    suspend fun dispatch(method: String, params: JsonObject): R {
        val route = routes[method] ?: return unsupported(method)
        val command = route.command
        if (command.feature != null && command.feature !in features) return unsupported(method)
        val input = if (mode == ValidationMode.OFF) params else try {
            val checked = validator.validate(command.inputs, params, features).jsonObject
            if (mode == ValidationMode.OBSERVE) params else checked
        } catch (error: InvalidValue) {
            if (mode == ValidationMode.ENFORCE) return badRequest(error.message.orEmpty())
            report(Violation(method, error.path, error.reason))
            params
        }
        val policy = route.group?.let(execution::getValue) ?: defaultPolicy
        return policy.run { route.invoke(receiver, input) }
    }
}

/** Attach the definer's schema to each explicitly declared provider implementation. */
fun <H, R> List<Registration<H, R>>.implement(
    contract: Contract, aliases: Map<String, String>, features: Set<String>
): List<Registration<H, R>> {
    require(contract.isInterface)
    val required = contract.methods.filter { it.feature == null || it.feature in features }
    require(required.map { it.name }.toSet() == aliases.keys) { "Incomplete bindings for ${contract.id}" }
    return this + required.map { command ->
        val target = single { it.command.name == aliases.getValue(command.name) }
        Registration(command, target.group, invoke = target.interfaceHandler ?: target.invoke)
    }
}
