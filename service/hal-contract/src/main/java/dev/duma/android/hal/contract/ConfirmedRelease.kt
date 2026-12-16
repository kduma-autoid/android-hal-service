package dev.duma.android.hal.contract

/** Result codes of `IHardwarePlugin.releaseForHandover`. */
object HandoverCode {
    /** An older binder does not know the transaction and answers with the empty reply. */
    const val UNKNOWN = 0
    const val RELEASED = 1
    const val TIMED_OUT = 2
}

/** What a [ConfirmedRelease.releaseForHandover] call found out. */
enum class HandoverResult {
    /** The provider confirmed that the plugin is disposed and the device is free. */
    RELEASED,

    /** The provider answered, but did not finish releasing within the time it was given. */
    TIMED_OUT,

    /** The provider process is gone (or the call failed): nothing there holds the device any more. */
    GONE,

    /** The provider cannot confirm (contract < 3, or an answer the caller does not know): release is best effort. */
    UNSUPPORTED,
}

/**
 * A [HalPlugin] whose release can be confirmed across a process boundary (implemented by
 * [AidlPluginAdapter]). `dispose()` of such a plugin only detaches HAL's callback, so HAL asks for the
 * real release first (plan 5.4/8): the previous copy must have let go of the device before the next one
 * initializes.
 *
 * The call blocks for up to the timeout and is a Binder call: never from the main thread or under the
 * registry monitor.
 */
interface ConfirmedRelease {
    /**
     * Asks the provider to release the hardware and returns once it did, [timeoutMs] ran out, or the
     * provider is gone. Never throws: a dead provider counts as released ([HandoverResult.GONE]).
     */
    fun releaseForHandover(timeoutMs: Long): HandoverResult
}
