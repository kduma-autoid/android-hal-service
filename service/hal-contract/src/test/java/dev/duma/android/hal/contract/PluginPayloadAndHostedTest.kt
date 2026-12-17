package dev.duma.android.hal.contract

import android.content.Context
import android.os.Looper
import dev.duma.android.hal.client.contract.HalPayload
import dev.duma.android.hal.client.contract.HalProtocol
import dev.duma.android.hal.client.contract.HalResponse
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowBinder
import kotlin.test.assertFailsWith
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class EchoPlugin : HalPlugin {
    override val pluginId = "echo"
    override val version = 1
    var initialized = 0
    var disposed = 0
    var callback: HalPluginEventCallback? = null
    val executed = CopyOnWriteArrayList<Pair<String, Int>>()
    override fun isSupported() = true
    override fun getCapabilities() = emptyList<String>()
    override fun getDescriptor() = PluginDescriptor(pluginId, "Echo", version, capabilities = emptyList(), groups = emptyList())
    override fun initialize(pluginContext: PluginContext) { initialized++ }
    override fun dispose() { disposed++ }
    override fun setEventCallback(callback: HalPluginEventCallback?) { this.callback = callback }
    override suspend fun execute(method: String, params: String): CommandResult {
        executed += method to params.length
        return when (method) {
            "big" -> CommandResult.Success("x".repeat(params.toInt()), "echo")
            "fail" -> CommandResult.forbidden("no")
            else -> CommandResult.Success(params)
        }
    }
}

/** A bundle of a given age, answering through a plain Stub (what an old or new APK looks like to the adapter). */
private class FakeBundle(private val contract: Int?, private val v3: Boolean) : IHardwarePlugin.Stub() {
    val legacyCalls = CopyOnWriteArrayList<String>()
    val payloadCalls = CopyOnWriteArrayList<String>()
    override fun getPluginId() = "p"
    override fun getVersion() = 1
    override fun isSupported() = true
    override fun getCapabilities() = emptyList<String>()
    override fun execute(method: String, jsonParams: String): CommandResult {
        legacyCalls += method
        return CommandResult.Success("legacy:$jsonParams")
    }
    override fun getDescriptorPayload() = dev.duma.android.hal.client.contract.HalPayload.of(getDescriptorJson())

    override fun getDescriptorJson() = ""
    override fun registerEventCallback(callback: IPluginEventCallback) {}
    override fun unregisterEventCallback(callback: IPluginEventCallback) {}
    override fun initialize(context: IPluginContext) {}
    override fun getSettingsJson(): String? = null
    override fun onSettingChanged(key: String, value: Boolean) {}
    override fun getKeyboardFilterRulesJson(): String? = null
    override fun getMetadataJson(): String? = null
    override fun getContractVersion(): Int = contract ?: throw UnsupportedOperationException("no such transaction")
    override fun releaseForHandover(timeoutMs: Long): Int = HandoverCode.UNKNOWN
    override fun executePayload(method: String, params: HalPayload?): HalResponse {
        check(v3) { "old bundle must never receive executePayload" }
        payloadCalls += method
        val text = params!!.readUtf8()
        return if (method == "fail") HalResponse.failure("denied", "nope", CommandResult.ErrorType.FORBIDDEN.name)
        else HalResponse.success("v3:" + text, "prov")
    }
}

private fun <T : android.os.Parcelable> roundTrip(value: T, creator: android.os.Parcelable.Creator<T>, flags: Int): T {
    val parcel = android.os.Parcel.obtain()
    try {
        value.writeToParcel(parcel, flags)
        parcel.setDataPosition(0)
        return creator.createFromParcel(parcel)
    } finally {
        parcel.recycle()
    }
}

/**
 * What the Binder driver does to a call: params and the response are marshalled through a Parcel, so a
 * streamed payload crosses as a duplicated descriptor (a bare in-process call would hand the same object over).
 */
private const val WRITER_SETTLE_MS = 300L

private class ParcelingBinder(private val target: IHardwarePlugin) : IHardwarePlugin by target {
    override fun executePayload(method: String, params: HalPayload?): HalResponse {
        // Robolectric's pipe is not a blocking pipe: a reader that starts before the writer thread wrote
        // sees EOF. Real Binder pipes block, so give the writer a moment instead of weakening the product code.
        Thread.sleep(WRITER_SETTLE_MS)
        val sent = params?.let { p -> p.use { roundTrip(it, HalPayload.CREATOR, 0) } }
        Thread.sleep(WRITER_SETTLE_MS)
        val reply = target.executePayload(method, sent)
        Thread.sleep(WRITER_SETTLE_MS)
        // Same pattern as HalPayloadTest: marshal with flags 0 and close the server's copy afterwards
        // (Robolectric's descriptor dup does not survive PARCELABLE_WRITE_RETURN_VALUE reliably).
        return reply.use { roundTrip(it, HalResponse.CREATOR, 0) }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PluginPayloadAndHostedTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    // --- executePayload on the wrapper -------------------------------------------------------------

    @Test
    fun `executePayload small params and result stay inline`() {
        val plugin = EchoPlugin()
        val wrapper = PluginServiceWrapper(plugin)
        wrapper.executePayload("echo", HalPayload.of("{\"a\":1}")).use { response ->
            assertTrue(response.ok)
            assertFalse(response.result!!.isStreamed)
            assertEquals("{\"a\":1}", response.result!!.readUtf8())
        }
    }

    @Test
    fun `executePayload reads large streamed params and returns a streamed result`() {
        val plugin = EchoPlugin()
        val wrapper = ParcelingBinder(PluginServiceWrapper(plugin))
        val params = "\"" + "p".repeat(300_000) + "\""
        val payload = HalPayload.of(params)
        assertTrue(payload.isStreamed)
        wrapper.executePayload("echo", payload).use { response ->
            assertTrue(response.ok)
            assertTrue(response.result!!.isStreamed)
            assertEquals(params, response.result!!.readUtf8())
        }
        assertEquals("echo" to params.length, plugin.executed.single())

        wrapper.executePayload("big", HalPayload.of("200000")).use { response ->
            assertTrue(response.result!!.isStreamed)
            assertEquals(200_000, response.result!!.readUtf8()!!.length)
            assertEquals("echo", response.provider)
        }
    }

    @Test
    fun `executePayload maps failures and null params`() {
        val wrapper = PluginServiceWrapper(EchoPlugin())
        val failed = wrapper.executePayload("fail", null)
        assertFalse(failed.ok)
        assertEquals("forbidden", failed.errorCode)
        assertEquals(CommandResult.ErrorType.FORBIDDEN.name, failed.errorType)
        wrapper.executePayload("echo", null).use { assertEquals("{}", it.result!!.readUtf8()) }
    }

    @Test
    fun `executePayload answers protocol_error for an unreadable payload instead of throwing`() {
        val wrapper = PluginServiceWrapper(EchoPlugin())
        val payload = HalPayload.of("y".repeat(HalProtocol.INLINE_LIMIT_BYTES + 10))
        payload.close() // a closed stream cannot be read
        val response = wrapper.executePayload("echo", payload)
        assertFalse(response.ok)
        assertEquals(HalProtocol.ERROR_PROTOCOL, response.errorCode)
    }

    // --- adapter against bundles of different ages ----------------------------------------------------

    @Test
    fun `adapter uses execute for contract 0 and 2 and executePayload for 3`() = runBlocking {
        for ((contract, v3) in listOf<Pair<Int?, Boolean>>(null to false, 0 to false, 2 to false, 3 to true)) {
            val bundle = FakeBundle(contract, v3)
            val adapter = AidlPluginAdapter(bundle)
            val result = adapter.execute("m", "{\"k\":1}")
            val body = assertIs<CommandResult.Success>(result).body
            if (v3) {
                assertEquals("v3:{\"k\":1}", body, "contract $contract")
                assertEquals(listOf("m"), bundle.payloadCalls)
                assertTrue(bundle.legacyCalls.isEmpty())
            } else {
                assertEquals("legacy:{\"k\":1}", body, "contract $contract")
                assertTrue(bundle.payloadCalls.isEmpty())
            }
        }
    }

    @Test
    fun `adapter maps a failed v3 response back to a CommandResult failure`() = runBlocking {
        val result = AidlPluginAdapter(FakeBundle(3, true)).execute("fail", "{}")
        val failure = assertIs<CommandResult.Failure>(result)
        assertEquals("denied", failure.code)
        assertEquals(CommandResult.ErrorType.FORBIDDEN, failure.type)
    }

    @Test
    fun `adapter sends large params to a v3 bundle and reads a large result end to end`() = runBlocking {
        val plugin = EchoPlugin()
        val adapter = AidlPluginAdapter(ParcelingBinder(PluginServiceWrapper(plugin)))
        val params = "\"" + "q".repeat(500_000) + "\""
        val result = adapter.execute("echo", params)
        assertEquals(params, assertIs<CommandResult.Success>(result).body)
        val big = adapter.execute("big", "400000")
        assertEquals(400_000, assertIs<CommandResult.Success>(big).body!!.length)
        assertEquals("echo", big.let { (it as CommandResult.Success).provider })
    }

    // --- hosted mode -------------------------------------------------------------------------------------

    private class FakeHosted(override val plugin: HalPlugin) : PluginInstanceProvider {
        var events: HalPluginEventCallback? = null
        var remote: PluginContext? = null
        var initializes = 0
        var releases = 0
        var closes = 0
        val settings = CopyOnWriteArrayList<Pair<String, Boolean>>()
        override fun open(events: HalPluginEventCallback) { this.events = events }
        override fun initialize(remoteContext: PluginContext) { initializes++; remote = remoteContext }
        override suspend fun execute(method: String, params: String): CommandResult = CommandResult.Success("hosted:$method")
        override fun onSettingChanged(key: String, value: Boolean) { settings += key to value }
        override fun release() { releases++ }
        override fun close() { closes++ }
    }

    private class NoopContext : IPluginContext.Stub() {
        override fun execute(method: String, jsonParams: String) = CommandResult.Success(null)
        override fun getAvailableCapabilities() = emptyList<String>()
        override fun hasCapability(capability: String) = false
        override fun setPluginAvailable(available: Boolean) {}
        override fun getSetting(key: String): String? = null
        override fun onInitialized(success: Boolean, error: String?) {}
    }

    @Test
    fun `hosted wrapper does not touch the instance until HAL initializes it`() {
        val plugin = EchoPlugin()
        val hosted = FakeHosted(plugin)
        val wrapper = PluginServiceWrapper(hosted, context)
        // Registry inspection: metadata getters only.
        assertEquals("echo", wrapper.pluginId)
        assertEquals(1, wrapper.version)
        assertTrue(wrapper.isSupported)
        assertNotNull(wrapper.descriptorPayload.use { it.readUtf8() })
        kotlin.test.assertFailsWith<UnsupportedOperationException> { wrapper.descriptorJson }
        assertNotNull(wrapper.metadataJson)
        assertEquals(PluginContract.CONTRACT_VERSION, wrapper.contractVersion)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, hosted.initializes)
        assertEquals(0, plugin.initialized)
        assertNull(hosted.remote)

        wrapper.initialize(NoopContext())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, hosted.initializes)
        assertEquals(0, plugin.initialized) // initializing is the provider's job, never the wrapper's
        assertEquals("hosted:m", assertIs<CommandResult.Success>(wrapper.execute("m", "{}")).body)
    }

    @Test
    fun `hosted events reach HAL callbacks and release only detaches`() {
        val hosted = FakeHosted(EchoPlugin())
        val wrapper = PluginServiceWrapper(hosted, context)
        val got = CopyOnWriteArrayList<String>()
        wrapper.registerEventCallback(object : IPluginEventCallback.Stub() {
            override fun onEvent(eventName: String, jsonData: String) { got += "$eventName=$jsonData" }
            override fun onError(deviceType: String, code: Int, message: String) { got += "err:$deviceType:$code" }
        })
        hosted.events!!.onEvent("e", "{}")
        hosted.events!!.onError("scale", 3, "x")
        assertEquals(listOf("e={}", "err:scale:3"), got)

        wrapper.onSettingChanged("s", true)
        assertEquals(listOf("s" to true), hosted.settings)

        wrapper.release()
        assertEquals(1, hosted.releases)
        assertEquals(0, hosted.closes)
        // Still usable after a release: a later bind initializes again.
        wrapper.initialize(NoopContext())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, hosted.initializes)

        wrapper.dispose()
        assertEquals(1, hosted.closes)
        wrapper.dispose()
        assertEquals(1, hosted.closes)
        wrapper.initialize(NoopContext())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, hosted.initializes)
    }

    // --- owned mode keeps today's behaviour ----------------------------------------------------------------

    @Test
    fun `owned wrapper initializes and disposes the plugin and forwards its events`() {
        val plugin = EchoPlugin()
        val wrapper = PluginServiceWrapper(plugin, context)
        assertNotNull(plugin.callback)
        wrapper.initialize(NoopContext())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, plugin.initialized)
        wrapper.release()
        assertEquals(0, plugin.disposed)
        wrapper.dispose()
        assertEquals(1, plugin.disposed)
        assertNull(plugin.callback)
    }

    // --- caller policy ---------------------------------------------------------------------------------------

    @Test
    fun `caller policy lets allowed and own uids through and rejects others`() {
        val own = android.os.Process.myUid()
        val wrapper = PluginServiceWrapper(EchoPlugin(), context)
        var halUid = 10_123
        wrapper.callerPolicy = PackageCallerPolicy(listOf("hal.pkg"), { if (it == "hal.pkg") halUid else null })
        try {
            assertEquals("echo", wrapper.pluginId) // own uid (no transaction)
            ShadowBinder.setCallingUid(10_123)
            assertEquals("echo", wrapper.pluginId) // allowed package
            ShadowBinder.setCallingUid(10_999)
            assertFailsWith<SecurityException> { wrapper.pluginId }
            assertFailsWith<SecurityException> { wrapper.execute("m", "{}") }
            assertFailsWith<SecurityException> { wrapper.initialize(NoopContext()) }
            val payload = HalPayload.of("y".repeat(HalProtocol.INLINE_LIMIT_BYTES + 5))
            assertFailsWith<SecurityException> { wrapper.executePayload("m", payload) }
            assertFailsWith<IllegalStateException> { payload.readUtf8() } // closed by the rejection
            ShadowBinder.setCallingUid(own)
            assertEquals("echo", wrapper.pluginId)
        } finally {
            ShadowBinder.reset()
        }
    }

    @Test
    fun `caller policy follows a reinstalled package to its new uid`() {
        var now = 0L
        var uid = 10_001
        val policy = PackageCallerPolicy(listOf("hal.pkg"), { uid }, refreshIntervalMs = 1_000, clock = { now }, ownUid = 1)
        assertTrue(policy.isAllowed(10_001))
        uid = 10_002 // reinstalled
        assertFalse(policy.isAllowed(10_002)) // throttled: no re-resolve within the interval
        now += 1_500
        assertTrue(policy.isAllowed(10_002))
        assertFalse(policy.isAllowed(10_001))
    }

    @Test
    fun `no caller policy keeps the standalone behaviour`() {
        val wrapper = PluginServiceWrapper(EchoPlugin(), context)
        try {
            ShadowBinder.setCallingUid(12_345)
            assertEquals("echo", wrapper.pluginId)
        } finally {
            ShadowBinder.reset()
        }
    }

    @Test
    fun `a failed getContractVersion is retried instead of pinning the bundle to the legacy contract`() {
        val binder = io.mockk.mockk<IHardwarePlugin>()
        io.mockk.every { binder.contractVersion } throws android.os.DeadObjectException() andThen 3
        val adapter = AidlPluginAdapter(binder)
        assertEquals(0, adapter.contractVersion) // this call only
        assertEquals(3, adapter.contractVersion) // retried
        assertEquals(3, adapter.contractVersion) // answer cached
        io.mockk.verify(exactly = 2) { binder.contractVersion }
    }

    @Test
    fun `a legacy answer of 0 is cached`() {
        val binder = io.mockk.mockk<IHardwarePlugin>()
        io.mockk.every { binder.contractVersion } returns 0
        val adapter = AidlPluginAdapter(binder)
        assertEquals(0, adapter.contractVersion)
        assertEquals(0, adapter.contractVersion)
        io.mockk.verify(exactly = 1) { binder.contractVersion }
    }

    @Test
    fun `a stranger's rejection does not delay a reinstalled package with a new uid`() {
        var now = 0L
        var uid = 10_001
        val policy = PackageCallerPolicy(listOf("hal.pkg"), { uid }, refreshIntervalMs = 2_000, clock = { now }, ownUid = 1)
        assertTrue(policy.isAllowed(10_001))
        assertFalse(policy.isAllowed(99_999)) // stranger
        uid = 10_002 // reinstalled
        now += 100
        assertTrue(policy.isAllowed(10_002), "the new uid is a different key: not throttled by the stranger")
        assertFalse(policy.isAllowed(10_001), "old uid dropped by the refresh")
    }

    @Test
    fun `an uninstalled package's uid stops being allowed`() {
        var now = 0L
        var present = true
        val policy = PackageCallerPolicy(listOf("hal.pkg"), { if (present) 10_001 else null }, refreshIntervalMs = 2_000, clock = { now }, ownUid = 1, ttlMs = 10_000)
        assertTrue(policy.isAllowed(10_001))
        present = false
        now += 5_000
        assertTrue(policy.isAllowed(10_001), "within the TTL the cache answers")
        now += 6_000
        assertFalse(policy.isAllowed(10_001), "after the TTL the uid is re-verified and dropped")
    }

    @Test
    fun rejectsPreV4DescriptorsBeforeReadingPayload() {
        kotlin.test.assertFailsWith<IllegalArgumentException> {
            AidlPluginAdapter(FakeBundle(3, true)).getDescriptor()
        }
    }
}
