package dev.duma.android.hal.client

import dev.duma.android.hal.client.core.HalException
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.routing.CatalogConflict

/**
 * How a [HalClient] is composed (plan section 8).
 *
 * The local runtime (`HalRuntimeRegistry.localRuntime`) is read once, when the client is built; a runtime
 * installed later is not used by an existing client (install the host in `Application.onCreate`).
 *
 * - [AUTO]: hybrid routing when an embedded plugin runtime is installed in this process
 *   (`HalEmbeddedPlugins.install`), plain HAL Service access otherwise.
 * - [REMOTE_ONLY]: everything goes through HAL Service; an installed local runtime is ignored.
 * - [LOCAL_ONLY]: everything runs in-process; HAL Service is never bound. Requires an installed local runtime.
 */
enum class HalMode { AUTO, REMOTE_ONLY, LOCAL_ONLY }

/** Handle of one asynchronous (Java-style) operation. */
interface Cancellable {
    /**
     * Abandons the operation. Neither callback is invoked afterwards (in particular the resulting
     * `HalCancelledException` is *not* delivered to `onError`). Remote commands already sent are cancelled on a
     * best-effort basis: a command may still have executed. Idempotent; a no-op once the operation completed.
     */
    fun cancel()

    /** True once a result or error was delivered, or after [cancel]. */
    val isDone: Boolean
}

/** A registered listener. [close] is idempotent and, once it returned, no further callback is delivered. */
interface Subscription : AutoCloseable {
    override fun close()

    val isClosed: Boolean
}

/** Marks API meant for the HAL bridge modules only; it may change without notice. */
@RequiresOptIn(message = "Internal HAL SDK API; not part of the stable public API.", level = RequiresOptIn.Level.ERROR)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY, AnnotationTarget.CLASS)
annotation class InternalHalApi

/**
 * What [HalClient.catalog] answered: the catalog body and, when HAL Service was asked but could not be used
 * (not installed, unauthorized, unreachable, timed out), why. [remoteFailure] is null when HAL answered or
 * was deliberately not asked.
 */
@InternalHalApi
class CatalogOutcome(val result: HalResult, val remoteFailure: HalException?)

/** Whether an operation needs a HAL token (see [HalClient.authRequirement]). */
enum class AuthRequirement {
    /** Runs entirely in this process. */
    NONE,

    /** An event pattern with a local leg (no token) and a remote leg (token needed). */
    PARTIAL,

    /** Served by HAL Service only. */
    REQUIRED,
}

/** What [HalClient.authRequirement] looks at. */
enum class AuthTarget { METHOD, EVENT }

/**
 * An interface whose contract differs between HAL and an embedded plugin, so it is not advertised in the
 * merged catalog ([reason]: `contract_version_mismatch` or `contract_method_set_mismatch`).
 */
data class HalCatalogConflict(
    val interfaceId: String,
    val remoteVersion: Int?,
    val localVersion: Int?,
    val reason: String,
) {
    val message: String
        get() = "Interface '$interfaceId': HAL contract v$remoteVersion and local contract v$localVersion are incompatible ($reason)"

    internal companion object {
        fun of(c: CatalogConflict) = HalCatalogConflict(c.interfaceId, c.remoteVersion, c.localVersion, c.reason)
    }
}
