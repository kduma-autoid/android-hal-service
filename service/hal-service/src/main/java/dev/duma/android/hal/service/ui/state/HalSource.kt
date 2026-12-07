package dev.duma.android.hal.service.ui.state

/**
 * Where the repository gets its facts and how it drives the service. The Android implementation reads
 * the static state of `HalService`; tests inject a fake.
 */
interface HalSource {
    /** Reads the current state. May block briefly (Room), so the repository calls it off the main thread. */
    suspend fun read(): HalSnapshot

    /** Asks Android to start the service. Returns immediately; readiness shows up in [read]. */
    fun start()

    /** Stops the service and records that the user did it. */
    fun stop()
}
