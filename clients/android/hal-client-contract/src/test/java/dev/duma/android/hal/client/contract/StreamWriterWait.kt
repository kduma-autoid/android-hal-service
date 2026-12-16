package dev.duma.android.hal.client.contract

/**
 * Robolectric's createPipe()/createReliablePipe() are backed by temp files, not real pipes: a reader that gets
 * ahead of the async `hal-payload-writer` thread sees EOF instead of blocking (a device pipe blocks). To keep
 * tests deterministic, wait until the payload writer threads have finished. Product code stays unchanged.
 */
fun awaitStreamWriters() {
    Thread.sleep(30) // let a just-started writer thread become visible
    val deadline = System.nanoTime() + 5_000_000_000L
    while (System.nanoTime() < deadline) {
        val busy = Thread.getAllStackTraces().keys.any {
            it.name.startsWith("hal-payload-writer") && it.state == Thread.State.RUNNABLE
        }
        if (!busy) return
        Thread.sleep(10)
    }
}
