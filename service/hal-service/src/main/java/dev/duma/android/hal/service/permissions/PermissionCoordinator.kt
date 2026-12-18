package dev.duma.android.hal.service.permissions

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.SYSTEM_ALERT_WINDOW
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.contract.PluginPermissionActivity
import dev.duma.android.hal.contract.UnavailableReason
import dev.duma.android.hal.routing.CandidateState
import dev.duma.android.hal.routing.PluginSource
import dev.duma.android.hal.service.plugin.PluginRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class Prompt(val attempt: String, val target: Target, val intent: PendingIntent?)

/**
 * One coordinator per running service. All mutations are serialized on Main (including Binder reports).
 * No plugin calls under registry locks. Only the focused HAL activity can advance the queue.
 */
internal class PermissionCoordinator(
    private val app: Context,
    private val registry: PluginRegistry,
    private val main: CoroutineDispatcher = Dispatchers.Main,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val onSetupReady: () -> Unit = {},
    private val publish: (List<PermissionRow>, Map<String, UnavailableReason>) -> Unit,
) {
    private val scope = CoroutineScope(SupervisorJob() + main)
    private val inventory = PermissionInventory(app)
    private val queue = PermissionQueue()
    private val owners = mutableMapOf<String, PermissionOwner>()
    private val reasons = mutableMapOf<String, UnavailableReason>()
    private val targets = linkedMapOf<String, Target>()
    private val usbOwners = mutableMapOf<String, MutableSet<PermissionOwner>>()
    private val timedOutUsb = mutableMapOf<String, String>()
    private var refreshJob: Job? = null
    private var timeout: Job? = null
    private var dispatch: Job? = null
    private var setupKeys: MutableSet<String>? = null
    private var preparing: PermissionQueue.Request? = null
    private var usbSettling = false
    @Volatile private var dispatchingUsb: PermissionQueue.Request? = null
    private var submittedUsb: PermissionQueue.Request? = null
    private var usbRecovery: Job? = null
    private var screen: ((Prompt) -> Unit)? = null

    private val firstInventory = CompletableDeferred<Unit>()
    private var discoveryFinished = false
    private var settling: Job? = null

    init {
        // A provisional settings coordinator has no initialized registry. Replacing it
        // cancels this job, so it cannot unlock the real service's onboarding screen.
        scope.launch {
            firstInventory.await()
            withTimeoutOrNull(DISCOVERY_TIMEOUT_MS) {
                // A bind can fail without registering a plugin or publishing another row.
                while (refreshJob?.isActive == true || settling?.isActive == true ||
                    registry.discoveringPermissions() || awaitingFirstDevice()
                ) delay(100)
            }
            discoveryFinished = true
            onSetupReady()
            advance()
        }
    }

    // With pre-granted runtime permissions the initial queue can be empty before USB reports.
    private fun awaitingFirstDevice() = setupKeys?.isEmpty() == true && targets.values.none {
        it.device != null || (!it.settings && it.row.state == PermissionState.Missing)
    }

    private fun discoveryChanged() {
        if (discoveryFinished) return
        settling?.cancel()
        settling = scope.launch { delay(USB_QUIET_MS) }
    }

    fun register(id: String, generation: Long, plugin: HalPlugin, pkg: String) {
        scope.launch {
            if (!registry.isContextCurrent(id, plugin, generation)) return@launch
            drop(id)
            discoveryChanged()
            owners[id] = PermissionOwner(id, generation, plugin, pkg,
                registry.getPluginInfo(id)?.source == PluginSource.APP_EMBEDDED)
            refresh()
        }
    }

    fun remove(id: String) {
        scope.launch { drop(id); refresh() }
    }

    private fun drop(id: String) {
        val old = owners.remove(id) ?: return
        old.removed.complete(Unit)
        reasons.remove(id)
        targets.values.toList().filter { it.owner === old || id in it.row.pluginIds }.forEach { target ->
            if (target.device != null) {
                detach(target.key, old)
                return@forEach
            }
            // Android grants belong to an APK. A co-user disappearing must not
            // cancel another plugin's dialog or its waiting first-use calls.
            val users = target.row.pluginIds - id
            val replacement = users.firstNotNullOfOrNull { owners[it]?.takeIf { user -> user.pkg == old.pkg } }
            if (replacement == null) {
                discard(target.key)
            } else {
                targets[target.key] = target.copy(
                    owner = if (target.owner === old) replacement else target.owner,
                    row = target.row.copy(pluginIds = users),
                )
            }
        }
        render()
    }

    private fun discard(key: String) {
        targets.remove(key)
        finish(key, PermissionState.NotApplicable)
    }

    fun reason(id: String, generation: Long, reason: UnavailableReason) {
        scope.launch {
            if (owners[id]?.generation == generation) {
                reasons[id] = reason
                render()
            }
        }
    }

    fun focus(launcher: ((Prompt) -> Unit)?) {
        screen = launcher
        if (launcher == null) {
            // Time spent behind a system window never counts as quiet foreground time.
            cancelDispatch()
            usbRecovery?.cancel()
        } else {
            watchSubmittedUsb()
            refresh()
            usbOwners.forEach { (key, sources) ->
                val device = targets[key]?.device ?: return@forEach
                sources.forEach { reconcile(it, device) }
            }
            advance()
        }
    }

    /** Rebuild on registration, package change or return from settings, never on every Compose read. */
    fun refresh() {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            val snapshot = owners.values.toList()
            // Collapse the burst of registrations during initial discovery into a single scan.
            delay(50)
            val rows = withContext(io) { inventory.read(snapshot) }
            usbOwners.forEach { (key, sources) ->
                val old = targets.getValue(key)
                updateUsb(key, old.device!!, sources, old.row.state)
            }
            val keys = rows.mapTo(mutableSetOf()) { it.key }
            targets.values.filter { it.device == null && it.key != "keyboard" && it.key !in keys }.forEach { discard(it.key) }
            for (target in rows) {
                val old = targets[target.key]
                val actual = target.row.state
                val previous = old?.row?.state
                val state = if (actual == PermissionState.Missing && old?.owner === target.owner &&
                    previous != null && previous in remembered) previous else actual
                targets[target.key] = target.copy(row = target.row.copy(state = state))
                if (state == PermissionState.Granted && queue.active?.key != target.key) finish(target.key, state)
            }
            render()
            firstInventory.complete(Unit)
            advance()
        }
    }

    /** A physical grant belongs to a package and attachment. Other plugins in that APK reuse it. */
    fun usb(id: String, generation: Long, device: String, state: PermissionState, attempt: String) {
        scope.launch {
            val source = owners[id]?.takeIf { it.generation == generation && it.current(registry) } ?: return@launch
            if (device.isBlank()) return@launch
            val key = "usb:${source.pkg}:$device"
            if (state == PermissionState.NotApplicable) {
                detach(key, source)
            } else {
                val previous = targets[key]
                if (attempt.isNotEmpty()) {
                    val active = queue.active
                    val current = active?.id == attempt && active.key == key && previous?.owner === source
                    // A verified grant may still arrive for this attachment after its timeout.
                    val lateGrant = state == PermissionState.Granted && timedOutUsb[key] == attempt
                    if (!current && !lateGrant) return@launch
                }
                if (state !in setOf(PermissionState.Granted, PermissionState.Denied, PermissionState.Missing)) return@launch
                val sources = usbOwners.getOrPut(key) { linkedSetOf() }
                sources.add(source)
                val actual = if (state == PermissionState.Missing && previous?.row?.state in remembered)
                    previous!!.row.state else state
                if (previous == null || (previous.row.state != actual && actual == PermissionState.Granted)) {
                    settleUsb()
                }
                updateUsb(key, device, sources, actual)
                // Discovery only populates the list. A missing grant never starts a dialog.
                if (state != PermissionState.Missing) finish(key, actual)
                if (state == PermissionState.Granted && previous?.row?.state != state) {
                    sources.filter { it !== source }.forEach { reconcile(it, device) }
                }
            }
            render()
            advance()
        }
    }

    private fun updateUsb(key: String, device: String, sources: Set<PermissionOwner>, state: PermissionState) {
        val owner = sources.first()
        // Descriptor reads happen on IO during inventory refresh.
        val names = sources.map { it.displayName }
        val row = PermissionRow(key, owner.pkg, owner.appLabel, "usb", names.first(),
            sources.map { it.id }.toSet(), names, "usb", true, state, false)
        targets[key] = Target(row, owner, device)
    }

    private fun detach(key: String, source: PermissionOwner) {
        val sources = usbOwners[key] ?: return
        if (!sources.remove(source)) return
        val old = targets.getValue(key)
        if (sources.isEmpty()) {
            settleUsb()
            usbOwners.remove(key)
            discard(key)
        } else {
            if (old.owner === source) finish(key, PermissionState.NotApplicable)
            updateUsb(key, old.device!!, sources, old.row.state)
        }
    }

    private fun reconcile(owner: PermissionOwner, device: String) {
        scope.launch(io) {
            if (owner.current(registry)) runCatching { owner.plugin.refreshUsbPermission(device) }
        }
    }

    suspend fun ensure(id: String, generation: Long, permission: String): PermissionState = withContext(main) {
        // A focus change can replace an in-flight inventory read.
        while (refreshJob?.isActive == true) refreshJob?.join()
        val owner = owners[id]?.takeIf { it.generation == generation && it.current(registry) }
            ?: return@withContext PermissionState.Restricted
        val key = if (owner.pkg == app.packageName && permission == POST_NOTIFICATIONS)
            POST_NOTIFICATIONS else runtimeKey(owner.pkg, permission)
        val target = targets[key]?.takeIf { id in it.row.pluginIds } ?: return@withContext PermissionState.NotApplicable
        if (target.settings) return@withContext PermissionState.SettingsRequired
        // Unknown is reserved for legacy hosts. Never let an IPC/read failure opt out of serialization.
        if (target.row.state == PermissionState.Unknown) return@withContext PermissionState.Restricted
        if (target.row.state != PermissionState.Missing) return@withContext target.row.state
        if (screen == null && queue.active == null && queue.state(key) == null) return@withContext PermissionState.Missing
        val request = queue.enqueue(key, explicit = false)
        request.waiters++
        render()
        advance()
        try {
            select {
                owner.removed.onAwait { PermissionState.Restricted }
                request.result.onAwait { it }
            }
        } finally {
            request.waiters--
            if (request.waiters == 0 && !request.explicit && !request.result.isCompleted &&
                queue.state(key) == PermissionState.Queued
            ) skip(key)
        }
    }

    /** Only the first focused onboarding screen starts a pass. Ordinary discovery stays passive. */
    fun beginSetup() {
        if (setupKeys != null) return
        setupKeys = mutableSetOf()
        cancelDispatch()
        advance()
    }

    // Inventory and USB reports arrive independently. Include late arrivals until the pass
    // drains, but never re-add a skipped, cancelled or already answered permission.
    private fun enqueueSetupDialogs(seen: MutableSet<String>) {
        targets.values.asSequence()
            .filter { !it.settings && it.row.state == PermissionState.Missing }
            .sortedByDescending { it.device != null }
            .forEach { if (seen.add(it.key)) queue.enqueue(it.key) }
    }

    fun request(key: String) {
        if (key == "keyboard" || key == SYSTEM_ALERT_WINDOW || key == POST_NOTIFICATIONS && key !in targets) {
            val row = PermissionRow(key, app.packageName, app.packageName, key, key, emptySet(), emptyList(),
                "", false, PermissionState.Missing, true)
            targets.putIfAbsent(key, Target(row))
        }
        val target = targets[key] ?: return
        if (target.row.actionable || key == SYSTEM_ALERT_WINDOW || key == "keyboard") {
            setupKeys?.add(key)
            queue.enqueue(key)
        }
        render()
        advance()
    }

    fun skip(key: String) {
        if (queue.state(key) == PermissionState.Queued) finish(key, PermissionState.Missing)
        render()
    }

    fun stop() {
        setupKeys = null
        cancelDispatch()
        // An intent still being prepared by a bundle must not open after leaving onboarding.
        preparing?.takeIf { it === queue.active }?.let { finish(it.key, PermissionState.Missing) }
        queue.stop()
        render()
    }

    private fun render() {
        publish(targets.values.map { it.row.copy(state = queue.state(it.key) ?: it.row.state) }, reasons.toMap())
    }

    private fun ready(target: Target): Boolean {
        val owner = target.owner ?: return true
        if (!owner.current(registry)) return false
        val slot = registry.getPluginSlot(owner.id)?.slot ?: return false
        return slot.candidates.none { it.state == CandidateState.INSPECTING || it.state == CandidateState.ACTIVATING }
    }

    private fun cancelDispatch() {
        dispatchingUsb = null
        dispatch?.cancel()
        dispatch = null
    }

    // A scanner switching USB modes (e.g. SS2222 HID to DATA) can trigger Android's
    // own attach chooser after a successful grant. Restart the gap on each bus change.
    private fun settleUsb() {
        discoveryChanged()
        usbSettling = true
        cancelDispatch()
    }

    // UsbManager accepts requests even when SystemUI never shows the dialog, or when
    // an attach chooser buries it. While a dialog has focus only the hard deadline runs.
    private fun watchSubmittedUsb() {
        usbRecovery?.cancel()
        val request = submittedUsb ?: return
        if (screen == null) return
        usbRecovery = scope.launch {
            delay(USB_QUIET_MS)
            checkUnanswered(request)
        }
    }

    private suspend fun checkUnanswered(request: PermissionQueue.Request) {
        if (queue.active !== request) return
        val target = targets[request.key] ?: return
        val device = target.device ?: return
        reconcile(target.owner!!, device)
        delay(500) // Allow the owner's grant report to reach the main dispatcher.
        result(request.id, PermissionState.TimedOut)
    }

    private fun advance() {
        if (screen == null || queue.active != null || dispatch?.isActive == true) return
        dispatch = scope.launch {
            delay(if (usbSettling || setupKeys != null) USB_QUIET_MS else 350)
            usbSettling = false
            dispatch = null
            if (screen == null) return@launch
            setupKeys?.let { seen ->
                // The initial inventory may be missing an entire APK, including its USB devices.
                // Both the inventory read and the end of discovery schedule the next turn.
                if (refreshJob?.isActive == true || (!discoveryFinished && registry.discoveringPermissions())) return@launch
                enqueueSetupDialogs(seen)
            }
            val request = queue.begin { key -> targets[key]?.let(::ready) == true }
            if (request == null) {
                if (targets.keys.any { queue.state(it) == PermissionState.Queued }) {
                    render()
                    advance()
                } else if (discoveryFinished) {
                    setupKeys = null
                }
                return@launch
            }
            val target = targets.getValue(request.key)
            render()
            preparing = request
            try {
                if (target.device != null) launchUsb(request, target, target.device)
                else launchActivity(request, target)
            } catch (_: Exception) {
                if (isActive) result(request.id, PermissionState.Restricted)
            } finally {
                if (preparing === request) preparing = null
            }
        }
    }

    private suspend fun launchUsb(request: PermissionQueue.Request, target: Target, device: String) {
        val owner = target.owner!!
        timeout = scope.launch {
            delay(60_000)
            checkUnanswered(request)
        }
        dispatchingUsb = request
        val accepted = withContext(io) {
            // The IO dispatcher may have been busy while HAL lost focus or the device changed.
            val current = owner.current(registry)
            if (dispatchingUsb !== request) null else current && owner.plugin.requestUsbPermission(device, request.id)
        }
        if (queue.active !== request) return
        dispatchingUsb = null
        when (accepted) {
            null -> defer(request)
            false -> result(request.id, PermissionState.Restricted)
            true -> {
                timedOutUsb.remove(request.key)
                submittedUsb = request
                watchSubmittedUsb()
            }
        }
    }

    private fun defer(request: PermissionQueue.Request) {
        timeout?.cancel()
        queue.defer(request)
        render()
        advance()
    }

    private suspend fun launchActivity(request: PermissionQueue.Request, target: Target) {
        val row = target.row
        val settings = target.settings
        if (!settings && app.grant(row.owner, row.permission) == PermissionState.Granted) {
            result(request.id, PermissionState.Granted)
            return
        }
        val intent = when {
            settings -> null
            row.owner == app.packageName -> PluginPermissionActivity.prepare(app, row.permission, request.id)
            else -> withContext(io) {
                target.owner?.remote?.preparePermission(row.permission, request.id)
            }
        }
        if (queue.active !== request) return
        if (targets[request.key]?.owner !== target.owner) {
            // The provider changed while it was preparing this one-shot intent.
            defer(request)
            return
        }
        if (!settings && (intent == null || intent.creatorPackage != row.owner ||
            (Build.VERSION.SDK_INT >= 31 && (!intent.isActivity || !intent.isImmutable)))
        ) {
            result(request.id, PermissionState.SettingsRequired)
            return
        }
        val launch = screen
        if (launch == null || !ready(target)) {
            // Lost focus during a Binder call. Keep the turn for the next visible window.
            defer(request)
            return
        }
        launch(Prompt(request.id, target, intent))
    }

    fun result(attempt: String, outcome: PermissionState) {
        val key = queue.active?.takeIf { it.id == attempt }?.key ?: return
        val target = targets[key] ?: return
        val actual = when {
            target.device != null || target.row.settingsOnly -> outcome
            app.grant(target.row.owner, target.row.permission) == PermissionState.Granted -> PermissionState.Granted
            target.settings && outcome == PermissionState.Missing -> PermissionState.SettingsRequired
            outcome == PermissionState.Granted || outcome == PermissionState.Unknown -> PermissionState.Missing
            else -> outcome
        }
        finish(key, actual)
        targets[key] = target.copy(row = target.row.copy(state = actual))
        render()
        advance()
    }

    private fun finish(key: String, state: PermissionState) {
        // Skipping a queued retry does not invalidate an earlier, still-live system dialog.
        if (state != PermissionState.Missing) timedOutUsb.remove(key)
        queue.active?.takeIf { it.key == key }?.let {
            dispatchingUsb = null
            submittedUsb = null
            usbRecovery?.cancel()
            if (state == PermissionState.TimedOut && targets[key]?.device != null) {
                timedOutUsb[key] = it.id
                setupKeys = null
                // No decision: release waiting rows for manual retry instead of launching
                // another request against a potentially still-live SystemUI task.
                queue.stop()
            }
            timeout?.cancel()
        }
        queue.finish(key, state)
    }

    fun close() {
        cancelDispatch()
        scope.cancel()
        queue.stop(includeActive = true)
        screen = null
    }

    private companion object {
        // The registry allows 10 s for a binding, followed by one USB quiet period.
        const val DISCOVERY_TIMEOUT_MS = 12_000L
        const val USB_QUIET_MS = 2_000L
        val remembered = setOf(PermissionState.Denied, PermissionState.SettingsRequired, PermissionState.Restricted, PermissionState.TimedOut)
    }
}
