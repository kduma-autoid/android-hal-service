package dev.duma.android.hal.client.embedded

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * The delegated calls currently in progress in this coroutine, outermost first. A plugin running as part
 * of a chain that calls back into the host through its [dev.duma.android.hal.contract.PluginContext]
 * inherits the element automatically (it is a coroutine context element), so the host can reject
 * `A.x -> B.y -> A.x` and runaway recursion. Work a plugin launches in its own scope starts a fresh chain.
 */
internal class CallChain(val frames: List<Frame>) : AbstractCoroutineContextElement(Key) {
    data class Frame(val pluginId: String, val method: String)

    companion object Key : CoroutineContext.Key<CallChain> {
        const val MAX_DEPTH = 8
    }

    /** Null when [frame] may be entered, otherwise why not. */
    fun violation(frame: Frame): String? = when {
        frames.size >= MAX_DEPTH -> "Call depth limit ($MAX_DEPTH) exceeded: ${render(frame)}"
        frame in frames -> "Call cycle detected: ${render(frame)}"
        else -> null
    }

    private fun render(next: Frame) =
        (frames + next).joinToString(" -> ") { "${it.pluginId}:${it.method}" }
}
