package dev.duma.android.hal.service.permissions

import dev.duma.android.hal.contract.PermissionState
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred

/** Single-threaded FIFO. A duplicate joins the existing attempt, including its outcome. */
internal class PermissionQueue {
    class Request(val key: String, var explicit: Boolean) {
        val id = UUID.randomUUID().toString()
        val result = CompletableDeferred<PermissionState>()
        var waiters = 0
    }

    private val queue = linkedMapOf<String, Request>()
    var active: Request? = null
        private set

    fun enqueue(key: String, explicit: Boolean = true): Request =
        queue.getOrPut(key) { Request(key, explicit) }.also { if (explicit) it.explicit = true }

    fun state(key: String): PermissionState? = when {
        key == active?.key -> PermissionState.Pending
        key in queue -> PermissionState.Queued
        else -> null
    }

    fun begin(ready: (String) -> Boolean): Request? {
        if (active != null) return null
        return queue.values.firstOrNull { ready(it.key) }?.also { active = it }
    }

    fun defer(request: Request) {
        if (active === request) active = null
    }

    fun finish(key: String, result: PermissionState) {
        val request = queue[key] ?: return
        queue.remove(key)
        if (active === request) active = null
        request.result.complete(result)
    }

    fun stop(includeActive: Boolean = false) {
        queue.keys.toList().forEach { if (includeActive || active?.key != it) finish(it, PermissionState.Missing) }
    }
}
