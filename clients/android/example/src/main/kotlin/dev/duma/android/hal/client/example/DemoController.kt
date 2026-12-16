package dev.duma.android.hal.client.example

import dev.duma.android.hal.client.HalClient
import dev.duma.android.hal.client.core.AuthState
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalException
import dev.duma.android.hal.client.core.SubscriptionState
import dev.duma.android.hal.client.core.TokenInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LogKind { MODE, CONNECTION, AUTH, PROVIDER_CHANGE, SUBSCRIPTION, CATALOG }

data class LogEntry(val at: Long, val kind: LogKind, val text: String)

data class EventEntry(val seq: Long, val at: Long, val name: String, val data: String, val source: String?)

data class MonitorState(
    val pattern: String = "demo.*",
    val running: Boolean = false,
    val events: List<EventEntry> = emptyList(),
    val error: String? = null,
)

sealed interface ConsoleOutcome {
    data object Running : ConsoleOutcome

    /** The input was refused before anything was sent (blank method, params that are not JSON). */
    data class Rejected(val message: String) : ConsoleOutcome

    data class Success(
        val request: String,
        val body: String?,
        val provider: String?,
        val sourceId: String?,
        val executedLocally: Boolean,
    ) : ConsoleOutcome

    data class Failure(val request: String, val code: String, val message: String) : ConsoleOutcome
}

data class DemoUiState(
    val mode: DemoMode,
    val availableModes: Set<DemoMode> = DemoMode.entries.toSet(),
    /** Why no client exists (e.g. Standalone in a build that embeds no plugins). */
    val clientError: String? = null,
    val connection: ConnectionState? = null,
    val auth: AuthState? = null,
    val token: TokenInfo? = null,
    val tokenBusy: Boolean = false,
    val tokenError: String? = null,
    val catalog: CatalogView? = null,
    val catalogBusy: Boolean = false,
    val catalogError: String? = null,
    val console: ConsoleOutcome? = null,
    val monitor: MonitorState = MonitorState(),
    val subscriptions: Map<String, SubscriptionState> = emptyMap(),
    val log: List<LogEntry> = emptyList(),
)

/**
 * The example's whole non-UI logic: owns exactly one [HalClient] (built by [clientFactory] for the selected
 * [DemoMode]), publishes everything the screen shows as one [state], and closes the client when the mode changes.
 *
 * Results of operations that were started on a client are dropped once that client is gone (a mode switch
 * mid-request must not paint the old mode's answer into the new mode's screen). Call all methods from the thread
 * of [scope] (the main thread in the app).
 */
class DemoController(
    private val scope: CoroutineScope,
    private val clientFactory: (DemoMode) -> HalClient,
    private val hasLocalRuntime: () -> Boolean,
    initialMode: DemoMode,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(DemoUiState(mode = initialMode))
    val state: StateFlow<DemoUiState> = _state.asStateFlow()

    @Volatile
    private var client: HalClient? = null
    private val observers = mutableListOf<Job>()
    @Volatile
    private var monitorJob: Job? = null
    @Volatile
    private var catalogJob: Job? = null
    private var seq = 0L

    /** The client of the current mode, if one could be built (exposed for tests and the hand-over to the Java screen). */
    val currentClient: HalClient? get() = client

    /** Builds the first client. Call once. */
    fun start() = selectMode(_state.value.mode)

    /** Closes the current client and builds one for [mode]. */
    fun selectMode(mode: DemoMode) {
        stopMonitor()
        teardownClient()
        _state.update {
            it.copy(
                mode = mode,
                availableModes = availableModes(),
                clientError = null,
                connection = null,
                auth = null,
                token = null,
                tokenBusy = false,
                tokenError = null,
                catalog = null,
                catalogBusy = false,
                catalogError = null,
                console = null,
                subscriptions = emptyMap(),
                monitor = it.monitor.copy(events = emptyList(), error = null),
            )
        }
        log(LogKind.MODE, "Mode: ${mode.name}")
        if (mode == DemoMode.STANDALONE && !hasLocalRuntime()) {
            fail("This build embeds no plugins, so Standalone is not possible")
            return
        }
        val created = try {
            clientFactory(mode)
        } catch (e: Exception) {
            fail(e.message ?: e.javaClass.simpleName)
            return
        }
        client = created
        observe(created)
        refreshCatalog()
    }

    fun requestToken() {
        val c = client ?: return
        _state.update { it.copy(tokenBusy = true, tokenError = null) }
        scope.launch {
            val result = runCatchingHal { c.requestToken() }
            if (client !== c) return@launch
            result.onSuccess { token ->
                _state.update { it.copy(token = token, tokenBusy = false) }
                refreshCatalog()
            }.onFailure { e ->
                _state.update { it.copy(tokenBusy = false, tokenError = describe(e)) }
            }
        }
    }

    fun refreshCatalog() {
        val c = client ?: return
        catalogJob?.cancel()
        _state.update { it.copy(catalogBusy = true, catalogError = null) }
        catalogJob = scope.launch {
            val result = runCatchingHal { c.getDescribe() }
            if (client !== c) return@launch
            result.onSuccess { r ->
                val catalog = CatalogParser.parse(r.body)
                val previous = _state.value.catalog
                if (catalog != null && previous != null) CatalogDiff.describe(previous, catalog).forEach { log(LogKind.CATALOG, it) }
                _state.update {
                    it.copy(
                        catalog = catalog,
                        catalogBusy = false,
                        catalogError = if (catalog == null) "Unreadable catalog: ${r.body.orEmpty().take(120)}" else null,
                    )
                }
            }.onFailure { e ->
                _state.update { it.copy(catalogBusy = false, catalogError = describe(e)) }
            }
        }
    }

    /**
     * Runs [commandText] (`method` or `method@provider`) with [paramsText] (blank, or JSON) and publishes the outcome
     * in [DemoUiState.console]. Invalid input is reported as [ConsoleOutcome.Rejected] without calling the client.
     */
    fun execute(commandText: String, paramsText: String) {
        val c = client ?: run {
            _state.update { it.copy(console = ConsoleOutcome.Rejected(it.clientError ?: "No client")) }
            return
        }
        val spec: CommandSpec
        val params: String?
        try {
            spec = CommandSpec.parse(commandText)
            params = CommandSpec.parseParams(paramsText)
        } catch (e: IllegalArgumentException) {
            _state.update { it.copy(console = ConsoleOutcome.Rejected(e.message ?: "Invalid input")) }
            return
        }
        _state.update { it.copy(console = ConsoleOutcome.Running) }
        scope.launch {
            val result = runCatchingHal { c.execute(spec.raw, params) }
            if (client !== c) return@launch
            val outcome = result.fold(
                onSuccess = { ConsoleOutcome.Success(spec.raw, it.body, it.provider, it.sourceId, it.executedLocally) },
                onFailure = { e ->
                    ConsoleOutcome.Failure(spec.raw, (e as? HalException)?.code ?: "error", e.message ?: e.javaClass.simpleName)
                },
            )
            _state.update { it.copy(console = outcome) }
        }
    }

    /** Provider selection: runs [method] pinned to [providerId] (`method@providerId`). */
    fun executeOnProvider(method: String, providerId: String, paramsText: String) =
        execute(CommandSpec.pinned(method, providerId), paramsText)

    fun startMonitor(pattern: String) {
        val trimmed = pattern.trim()
        stopMonitor()
        val c = client
        if (c == null || trimmed.isEmpty()) {
            _state.update { it.copy(monitor = it.monitor.copy(pattern = pattern, error = if (c == null) "No client" else "Pattern is empty")) }
            return
        }
        _state.update { it.copy(monitor = it.monitor.copy(pattern = trimmed, running = true, error = null)) }
        monitorJob = scope.launch {
            try {
                c.events(trimmed).collect { e ->
                    if (client !== c) return@collect
                    val entry = EventEntry(++seq, now(), e.name, e.data, e.source)
                    _state.update { it.copy(monitor = it.monitor.copy(events = (listOf(entry) + it.monitor.events).take(MAX_EVENTS))) }
                }
                if (client === c) _state.update { it.copy(monitor = it.monitor.copy(running = false)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (client === c) _state.update { it.copy(monitor = it.monitor.copy(running = false, error = describe(e))) }
            }
        }
    }

    fun stopMonitor() {
        monitorJob?.cancel()
        monitorJob = null
        _state.update { if (it.monitor.running) it.copy(monitor = it.monitor.copy(running = false)) else it }
    }

    fun clearEvents() = _state.update { it.copy(monitor = it.monitor.copy(events = emptyList())) }

    fun clearLog() = _state.update { it.copy(log = emptyList()) }

    /** Releases the client and every coroutine; the controller is unusable afterwards. */
    fun close() {
        stopMonitor()
        teardownClient()
    }

    // ------------------------------------------------------------------------------------------------------------

    private fun availableModes(): Set<DemoMode> =
        if (hasLocalRuntime()) DemoMode.entries.toSet() else DemoMode.entries.toSet() - DemoMode.STANDALONE

    private fun fail(message: String) {
        _state.update { it.copy(clientError = message) }
    }

    private fun teardownClient() {
        observers.forEach { it.cancel() }
        observers.clear()
        catalogJob?.cancel()
        catalogJob = null
        val old = client
        client = null
        if (old != null) runCatching { old.close() }
    }

    /** Mirrors the client's state flows into [state] and the change log. */
    private fun observe(c: HalClient) {
        observers += scope.launch {
            c.connectionState.collect { s ->
                val before = _state.value.connection
                _state.update { it.copy(connection = s) }
                if (before != null && before != s) log(LogKind.CONNECTION, "Connection: $before -> $s")
            }
        }
        observers += scope.launch {
            c.authState.collect { s ->
                val before = _state.value.auth
                _state.update { it.copy(auth = s) }
                if (before != null && before != s) log(LogKind.AUTH, "Authorization: $before -> $s")
            }
        }
        observers += scope.launch {
            c.subscriptionStates.collect { states ->
                val before = _state.value.subscriptions
                _state.update { it.copy(subscriptions = states) }
                subscriptionChanges(before, states).forEach { log(LogKind.SUBSCRIPTION, it) }
            }
        }
        observers += scope.launch {
            try {
                c.providerChanges.collect { change ->
                    log(LogKind.PROVIDER_CHANGE, "Provider selection may have changed (${change.reason})")
                    refreshCatalog()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: HalException) {
                // The client was closed under us (mode switch); nothing left to observe.
            }
        }
    }

    private fun log(kind: LogKind, text: String) {
        val entry = LogEntry(now(), kind, text)
        _state.update { it.copy(log = (listOf(entry) + it.log).take(MAX_LOG)) }
    }

    private suspend fun <T> runCatchingHal(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun describe(e: Throwable): String = (e as? HalException)?.let { "${it.code}: ${it.message}" } ?: (e.message ?: e.javaClass.simpleName)

    companion object {
        const val MAX_EVENTS = 200
        const val MAX_LOG = 200

        /** Lines for every event pattern whose availability changed (new, changed or gone). */
        fun subscriptionChanges(before: Map<String, SubscriptionState>, after: Map<String, SubscriptionState>): List<String> = buildList {
            for ((pattern, state) in after) {
                val old = before[pattern]
                if (old != state) add("Events '$pattern': ${old?.let { label(it) } ?: "new"} -> ${label(state)}")
            }
            for (pattern in before.keys - after.keys) add("Events '$pattern': ended")
        }

        fun label(s: SubscriptionState): String = buildString {
            append(s.status.name)
            s.remoteLeg?.let { append(" (remote ${it.name})") }
            if (s.deniedNames.isNotEmpty()) append(" denied=").append(s.deniedNames)
        }
    }
}
