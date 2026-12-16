package dev.duma.android.hal.contract

/** Result codes of `IHardwarePlugin.releaseForHandover`. */
object HandoverCode {
    /** An older binder does not know the transaction and answers with the empty reply. */
    const val UNKNOWN = 0
    const val RELEASED = 1
    const val TIMED_OUT = 2
    const val FAILED = 3
    const val RECLAIMED = 4
}

/** What a [ConfirmedRelease.releaseForHandover] call found out. */
enum class HandoverResult {
    /** The provider confirmed that the plugin is disposed and the device is free. */
    RELEASED,

    /** The provider answered, but did not finish releasing within the time it was given. */
    TIMED_OUT,

    /** The provider could not confirm disposal. */
    FAILED,

    /** Local ownership resumed while the release was pending. */
    RECLAIMED,

    /** The provider process is gone. */
    GONE,

    /** Unknown response. Only contracts below v3 may rely on unbinding alone. */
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

/** A provider could not complete a requested release. */
class HandoverException(val reclaimed: Boolean = false, cause: Throwable? = null) :
    IllegalStateException(if (reclaimed) "Ownership was reclaimed" else "Device release failed", cause)
