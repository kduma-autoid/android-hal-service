package dev.duma.android.hal.plugins.sunmi.nfc

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NfcAntennaSnapshotEngineTest {
    @Test
    fun `initial callback including null or empty establishes ready empty state`() {
        val engine = NfcAntennaSnapshotEngine()
        assertEquals(NfcState.INITIALIZING, engine.snapshot().state)
        assertFalse(engine.isReady())

        engine.markReady(emptyList())

        assertEquals(NfcState.READY, engine.snapshot().state)
        assertTrue(engine.isReady())
        assertEquals(emptyList(), engine.snapshot().modules)
    }

    @Test
    fun `sdk type gives the module type and only the host gets the location`() {
        val engine = configuredEngine()
        engine.markReady(
            listOf(
                CachedNfcModule("HOST", 0, true, 50),
                CachedNfcModule("LEGACY", 1, false, 50),
                CachedNfcModule("READER", 2, false, -1),
                CachedNfcModule("SCREEN", 3, false, 50),
                CachedNfcModule("ODD", 9, false, 50)
            )
        )

        val modules = engine.snapshot().modules
        assertEquals(
            listOf(NfcModuleType.HOST, NfcModuleType.EXT, NfcModuleType.ACCESSORY, NfcModuleType.SUB_SCREEN, NfcModuleType.UNKNOWN),
            modules.map { it.type }
        )
        assertEquals(PixelRect(1200, 470, 200, 200), modules[0].location?.rect)
        assertNull(modules[0].locationUnavailableReason)
        modules.drop(1).forEach {
            assertNull(it.location)
            assertEquals(LocationUnavailableReason.NOT_BUILT_IN, it.locationUnavailableReason)
        }
        assertEquals("HOST", engine.hostSn())
        assertTrue(engine.hasModule("READER"))
        assertFalse(engine.hasModule("OTHER"))
    }

    @Test
    fun `watermark is shared and missing on modules reporting -1`() {
        val engine = configuredEngine()
        engine.markReady(listOf(CachedNfcModule("READER", 2, true, -1), CachedNfcModule("HOST", 0, false, 60)))

        val snapshot = engine.snapshot()
        assertEquals(60, snapshot.watermarkAlpha)
        assertEquals(listOf(false, true), snapshot.modules.map { it.hasWatermark })

        engine.markReady(listOf(CachedNfcModule("READER", 2, true, -1)))
        assertNull(engine.snapshot().watermarkAlpha)
    }

    @Test
    fun `controller comes from settings and does not change module types`() {
        val engine = configuredEngine(controller = NfcController.EXTERNAL)
        engine.markReady(listOf(CachedNfcModule("HOST", 0, true, 0)))

        val snapshot = engine.snapshot()
        assertEquals(NfcController.EXTERNAL, snapshot.controller)
        assertEquals(NfcModuleType.HOST, snapshot.modules.single().type)
    }

    @Test
    fun `settings and display failures produce exact location reasons for the host`() {
        val engine = configuredEngine()
        engine.markReady(listOf(CachedNfcModule("HOST", 0, true, 0)))

        engine.updateEnvironment(SettingsSnapshot.UNREADABLE, DisplaySnapshot.Unavailable)
        assertEquals(
            LocationUnavailableReason.SETTINGS_UNREADABLE,
            engine.snapshot().modules.single().locationUnavailableReason
        )

        engine.updateEnvironment(
            SettingsSnapshot(true, "[]", NfcController.UNKNOWN),
            DisplaySnapshot.Unavailable
        )
        assertEquals(
            LocationUnavailableReason.MISSING_LOCATION,
            engine.snapshot().modules.single().locationUnavailableReason
        )
    }

    @Test
    fun `markReady copies caller module list`() {
        val engine = configuredEngine()
        val source = mutableListOf(CachedNfcModule("ONE", 0, false, 0))
        engine.markReady(source)
        source += CachedNfcModule("TWO", 0, false, 0)

        assertEquals(listOf("ONE"), engine.snapshot().modules.map { it.sn })
    }

    @Test
    fun `snapshot json uses camelCase wire names`() {
        val engine = configuredEngine()
        engine.markReady(listOf(CachedNfcModule("READER", 2, true, -1)))

        val json = org.json.JSONObject(engine.snapshot().toJson())
        assertEquals("ready", json.getString("state"))
        val module = json.getJSONArray("modules").getJSONObject(0)
        assertEquals("accessory", module.getString("type"))
        assertEquals("notBuiltIn", module.getString("locationUnavailableReason"))
    }

    private fun configuredEngine(
        controller: NfcController = NfcController.BUILTIN
    ) = NfcAntennaSnapshotEngine().apply {
        updateEnvironment(
            SettingsSnapshot(true, LOCATION, controller),
            DisplaySnapshot.Available(DisplayMetricsSnapshot(0, 1920, 1080, 1920, 1080, 0))
        )
    }

    private companion object {
        const val LOCATION =
            """[{"posX":"1200","posY":"470","width":"200","height":"200"}]"""
    }
}
