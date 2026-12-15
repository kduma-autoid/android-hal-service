package dev.duma.android.hal.service.e2e

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.client.HalClient
import dev.duma.android.hal.client.HalMode
import dev.duma.android.hal.client.core.ConnectionState
import dev.duma.android.hal.client.core.HalEvent
import dev.duma.android.hal.client.core.HalResult
import dev.duma.android.hal.client.embedded.HalEmbeddedPlugins
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Before
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowBinder
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Plumbing the scenario tests share: the world, a POS `HalClient` (the real SDK in Hybrid/AUTO mode over the real
 * embedded host), event collection and the small JSON readers.
 */
abstract class E2EBase {
    protected val app: Application = ApplicationProvider.getApplicationContext()
    internal lateinit var world: E2EWorld
    private val closeables = ArrayList<AutoCloseable>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before
    fun setUpWorld() {
        E2EWorld.resetEmbeddedSingletons()
        // ServiceConnection callbacks on the binding thread: the SDK binds from its own threads.
        shadowOf(app).setBindServiceCallsOnServiceConnectedDirectly(true)
        world = E2EWorld(app)
        if (System.getenv("HAL_E2E_LOG") != null) org.robolectric.shadows.ShadowLog.stream = System.out
    }

    @After
    fun tearDownWorld() {
        for (c in closeables.reversed()) runCatching { c.close() }
        closeables.clear()
        scope.cancel()
        world.tearDown()
        ShadowBinder.reset()
    }

    protected fun <T : AutoCloseable> T.autoClose(): T = also { closeables += it }

    /** The POS app's own client: the SDK in AUTO mode over the embedded host installed by [E2EWorld.installPos]. */
    internal fun posClient(clientId: String = "pos-app"): HalClient =
        HalClient.builder(world.pos).clientId(clientId).requestedPermissions("demo").mode(HalMode.AUTO)
            .commandTimeout(15_000).tokenRequestTimeout(15_000).build().autoClose()

    /** Events a client sees on [pattern], collected in the background. Waits until the subscription is attached. */
    protected fun HalClient.collect(pattern: String): CopyOnWriteArrayList<HalEvent> {
        val seen = CopyOnWriteArrayList<HalEvent>()
        val job: Job = scope.launch { events(pattern).collect { seen += it } }
        closeables += AutoCloseable { job.cancel() }
        Pump.until("subscription to '$pattern' attached") { subscriptionStates.value.containsKey(pattern) }
        return seen
    }

    /** Opens the client's session as [uid] (the identity HAL records) and waits until it is connected and authorized. */
    protected fun HalClient.connectAs(uid: Int, vararg permissions: String) {
        // One connect at a time: the session opened now belongs to [uid] (see UidAwareService).
        world.connectingUid = uid
        try {
            Pump.await("connect") { connect() }
            Pump.until("connected") { connectionState.value == ConnectionState.CONNECTED }
        } finally {
            world.connectingUid = E2EWorld.POS_UID
        }
        Pump.await("token") { requestToken(permissions.toList().ifEmpty { listOf("demo") }) }
    }

    protected fun HalClient.run(method: String, params: String? = null): HalResult =
        Pump.await("execute $method") { execute(method, params) }

    protected fun json(text: String?): JsonObject = Json.parseToJsonElement(text ?: error("no body")).jsonObject

    protected fun HalResult.result(): String = json(body)["result"]!!.jsonPrimitive.content

    /** `system.describe` entry of [pluginId] as HAL reports it. */
    protected fun describedPlugin(describeBody: String?, pluginId: String): JsonObject =
        json(describeBody)["plugins"]!!.jsonArray.map { it.jsonObject }.firstOrNull { it["pluginId"]?.jsonPrimitive?.content == pluginId }
            ?: throw AssertionError("'$pluginId' is not in the catalog: $describeBody")

    protected fun hostOwnershipReleased(pluginId: String): Boolean = HalEmbeddedPlugins.host!!.isOwnershipReleased(pluginId)
}
