@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.duma.android.hal.client.core

import kotlinx.coroutines.test.TestScope

fun TestScope.newEngine(
    conn: FakeRemoteConnection?,
    config: HalClientConfig = HalClientConfig(clientId = "app"),
    local: LocalPluginRuntime? = null,
    router: CommandRouter = RemoteOnlyRouter,
): HalEngine = HalEngine(config, conn, local, router, backgroundScope, clock = { testScheduler.currentTime })

/** A key provider that counts its invocations. */
class CountingKey(private val prefix: String = "key") : ServiceKeyProvider {
    var calls = 0
    override fun serviceKey(): String = "$prefix-${++calls}"
}

suspend fun awaitNever(): Nothing {
    kotlinx.coroutines.awaitCancellation()
}
