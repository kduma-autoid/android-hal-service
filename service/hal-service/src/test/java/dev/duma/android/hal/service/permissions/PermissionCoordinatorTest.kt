package dev.duma.android.hal.service.permissions

import android.Manifest.permission.CAMERA
import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.SYSTEM_ALERT_WINDOW
import android.app.Application
import android.content.pm.PackageInfo
import android.content.pm.PermissionInfo
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.duma.android.hal.contract.AidlPluginAdapter
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.EventBus
import dev.duma.android.hal.contract.HalPlugin
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.InterfaceBinding
import dev.duma.android.hal.contract.PermissionRequirement
import dev.duma.android.hal.contract.PermissionState
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginServiceWrapper
import dev.duma.android.hal.service.plugin.PluginRegistry
import dev.duma.android.hal.service.ui.onboarding.OnboardingPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PermissionCoordinatorTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val registry = PluginRegistry()
    private val clock = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(clock)
    private var rows = emptyList<PermissionRow>()
    private var onPending: () -> Unit = {}
    private var setupReady = false
    private val coordinator = PermissionCoordinator(
        app, registry, dispatcher, StandardTestDispatcher(clock), onSetupReady = { setupReady = true },
    ) { snapshot, _ ->
        rows = snapshot
        if (snapshot.any { it.state == PermissionState.Pending }) onPending()
    }
    private val prompts = mutableListOf<Prompt>()
    private val launches = mutableListOf<Pair<String, String>>()

    private inner class Device(override val pluginId: String) : HalPlugin {
        lateinit var context: PluginContext
        var onRefresh = {}
        override val version = 1
        override fun isSupported() = true
        override fun getCapabilities() = listOf(pluginId)
        override fun getDescriptor() = PluginDescriptor(
            pluginId = pluginId, name = pluginId, version = version, capabilities = getCapabilities(),
            groups = emptyList(), interfaces = listOf(InterfaceBinding("scanner")),
        )
        override fun initialize(pluginContext: PluginContext) { context = pluginContext }
        override fun setEventCallback(callback: HalPluginEventCallback?) = Unit
        override suspend fun execute(method: String, params: String) = CommandResult.Success("{}")
        override fun getPermissionRequirements() = listOf(PermissionRequirement(CAMERA, purpose = "camera_scan"))
        override fun requestUsbPermission(deviceKey: String, attempt: String): Boolean {
            launches += deviceKey to attempt
            return true
        }
        override fun refreshUsbPermission(deviceKey: String) { onRefresh() }
        fun usb(key: String, state: PermissionState, attempt: String = "") {
            assertTrue(context.reportUsbPermission(key, state, attempt))
        }
    }

    @Suppress("DEPRECATION")
    private fun load(vararg plugins: Device) {
        // The merged APK declares CAMERA. Supply the platform definition absent from Robolectric.
        shadowOf(app.packageManager).addPermissionInfo(PermissionInfo().apply {
            name = CAMERA
            nonLocalizedLabel = "Camera"
            protectionLevel = PermissionInfo.PROTECTION_DANGEROUS
        })
        shadowOf(app).denyPermissions(CAMERA)
        registry.permissions = coordinator
        plugins.forEach { registry.registerBuiltIn(it) }
        registry.initializeAll(app, EventBus())
        clock.advanceTimeBy(100)
    }

    private fun focus() { coordinator.focus { prompts += it } }
    private fun row(device: String) = rows.single { it.key.endsWith(":$device") }

    private fun select(vararg devices: String) {
        clock.runCurrent()
        devices.forEach { coordinator.request(row(it).key) }
    }

    @After fun close() = coordinator.close()

    @Test fun cameraIsSharedWithinAnApkAndAnSdkAppDoesNotExposeUnrelatedGrants() {
        load()
        fun owner(id: String, pkg: String) = PermissionOwner(id, 1, Device(id), pkg, embedded = true)
        val mic = android.Manifest.permission.RECORD_AUDIO
        val pm = shadowOf(app.packageManager)
        @Suppress("DEPRECATION")
        pm.addPermissionInfo(PermissionInfo().apply {
            name = mic
            protectionLevel = PermissionInfo.PROTECTION_DANGEROUS
        })
        val one = "test.bundle.one"
        val two = "test.bundle.two"
        for (pkg in listOf(one, two)) {
            pm.installPackage(PackageInfo().apply {
                packageName = pkg
                requestedPermissions = arrayOf(CAMERA, mic)
                requestedPermissionsFlags = intArrayOf(0, 0)
            })
        }
        val data = PermissionInventory(app).read(listOf(owner("a", one), owner("b", one), owner("c", two)))
            .filter { it.row.owner != app.packageName }
        assertEquals(setOf(runtimeKey(one, CAMERA), runtimeKey(two, CAMERA)), data.map { it.key }.toSet())
        assertEquals(setOf("a", "b"), data.single { it.row.owner == one }.row.pluginIds)
        assertEquals(setOf("c"), data.single { it.row.owner == two }.row.pluginIds)
    }

    @Test fun initiallyEmptySetupWaitsForTheFirstDriverReport() {
        val scanner = Device("late")
        load(scanner)
        shadowOf(app).grantPermissions(CAMERA, POST_NOTIFICATIONS)
        focus()
        coordinator.beginSetup()
        clock.advanceTimeBy(3_000)
        assertFalse(setupReady)
        assertTrue(prompts.isEmpty())
        scanner.usb("late", PermissionState.Missing)
        clock.advanceTimeBy(2_200)
        assertTrue(setupReady)
        assertEquals("late", launches.single().first)
        scanner.usb("late", PermissionState.Denied, launches.single().second)
        clock.advanceTimeBy(3_000)
        scanner.usb("new", PermissionState.Missing)
        clock.advanceTimeBy(4_000)
        assertEquals(1, launches.size)
    }

    @Test fun noDevicesEventuallyAllowsCompletionWithoutOpeningNewPromptsOnHotplug() {
        val scanner = Device("reader")
        load(scanner)
        shadowOf(app).grantPermissions(CAMERA, POST_NOTIFICATIONS)
        focus()
        coordinator.beginSetup()
        clock.advanceTimeBy(15_000)
        assertTrue(setupReady)
        scanner.usb("arrivedLater", PermissionState.Missing)
        clock.advanceTimeBy(5_000)
        assertTrue(launches.isEmpty())
    }

    @Test fun connectedBundleStillInitializingKeepsTheFirstPassOpen() {
        val driver = Device("slow")
        val wrapper = PluginServiceWrapper(driver, app)
        val adapter = AidlPluginAdapter(wrapper)
        try {
            assertTrue(registry.registerExternal(adapter, "test.bundle.slow"))
            load()
            focus()
            coordinator.beginSetup()
            // The standalone wrapper posted initialization to the Android main looper.
            clock.advanceTimeBy(4_000)
            assertFalse(setupReady)
            assertTrue(prompts.isEmpty())
            shadowOf(Looper.getMainLooper()).idle()
            driver.usb("slowDevice", PermissionState.Missing)
            clock.advanceTimeBy(2_200)
            assertTrue(setupReady)
            assertEquals("slowDevice", launches.single().first)
            assertTrue(prompts.isEmpty())
        } finally {
            adapter.dispose()
            wrapper.dispose()
        }
    }

    @Test fun startupWaitsForTheRegistryEvenAfterASettingsOnlyInventory() {
        focus()
        clock.advanceTimeBy(4_000)
        assertFalse(setupReady)
        load(Device("scanner"))
        assertFalse(setupReady)
        clock.advanceTimeBy(2_200)
        assertTrue(setupReady)
    }

    @Test fun firstFocusBeforeServiceStartTransfersThePassOnlyOnce() {
        Dispatchers.setMain(dispatcher)
        val launch: (Prompt) -> Unit = { prompts += it }
        val scanner = Device("reader")
        val active = PluginRegistry()
        try {
            DevicePermissions.focus(app, launch)
            DevicePermissions.beginSetup()
            assertFalse(DevicePermissions.setupReady.value)
            active.permissions = DevicePermissions.start(app, active, dispatcher)
            active.registerBuiltIn(scanner)
            active.initializeAll(app, EventBus())
            scanner.usb("one", PermissionState.Missing)
            clock.advanceTimeBy(2_200)
            assertTrue(DevicePermissions.setupReady.value)
            assertEquals("one", launches.single().first)
            DevicePermissions.blur(launch)
            DevicePermissions.close(app, active)
            assertFalse(DevicePermissions.setupReady.value)
            assertTrue(DevicePermissions.state.value.isEmpty())

            DevicePermissions.beginSetup()
            DevicePermissions.stop()
            active.permissions = DevicePermissions.start(app, active, dispatcher)
            DevicePermissions.focus(app, launch)
            active.initializeAll(app, EventBus())
            scanner.usb("two", PermissionState.Missing)
            clock.advanceTimeBy(15_000)
            assertEquals(1, launches.size)
            assertEquals(PermissionState.Missing, DevicePermissions.state.value.single { it.permission == "usb" }.state)
        } finally {
            DevicePermissions.stop()
            DevicePermissions.blur(launch)
            DevicePermissions.close(app, active)
            Dispatchers.resetMain()
        }
    }

    @Test fun firstFocusClaimsPromptsOnlyOnceEvenIfSetupIsNotFinished() {
        assertTrue(OnboardingPrefs.claimPrompts(app))
        assertFalse(OnboardingPrefs.isDone(app))
        assertFalse(OnboardingPrefs.claimPrompts(app))
        OnboardingPrefs.markDone(app)
        assertFalse(OnboardingPrefs.claimPrompts(app))
    }

    @Suppress("DEPRECATION")
    @Test fun firstSetupAsksForUsbAndRuntimeOnceWithoutOpeningSettings() {
        val a = Device("scanner")
        load(a)
        for (permission in listOf(POST_NOTIFICATIONS, SYSTEM_ALERT_WINDOW)) {
            shadowOf(app.packageManager).addPermissionInfo(PermissionInfo().apply {
                name = permission
                nonLocalizedLabel = permission
                protectionLevel = PermissionInfo.PROTECTION_DANGEROUS
            })
        }
        shadowOf(app).denyPermissions(POST_NOTIFICATIONS)
        focus()
        coordinator.beginSetup()
        clock.advanceTimeBy(800)
        a.usb("port", PermissionState.Missing)
        clock.advanceTimeBy(2_100)
        assertEquals("port", launches.single().first)
        assertTrue(prompts.isEmpty())
        assertEquals(PermissionState.Queued, row(CAMERA).state)
        assertEquals(PermissionState.Missing, rows.single { it.permission == SYSTEM_ALERT_WINDOW }.state)

        coordinator.focus(null)
        a.usb("port", PermissionState.Denied, launches.single().second)
        clock.advanceTimeBy(5_000)
        assertTrue(prompts.isEmpty())
        focus()
        repeat(2) {
            clock.advanceTimeBy(2_100)
            assertEquals(it + 1, prompts.size)
            val prompt = prompts.last()
            assertFalse(prompt.target.settings)
            coordinator.focus(null)
            coordinator.result(prompt.attempt, PermissionState.Missing) // dismissed
            focus()
        }
        assertEquals(setOf(POST_NOTIFICATIONS, CAMERA), prompts.map { it.target.row.permission }.toSet())
        clock.advanceTimeBy(5_000)
        a.usb("later", PermissionState.Missing)
        coordinator.focus(null)
        focus()
        clock.advanceTimeBy(5_000)
        assertEquals(1, launches.size)
        assertEquals(2, prompts.size)
        assertEquals(PermissionState.Missing, row("later").state)
    }

    @Test fun skippingOneFirstRunRequestStillAllowsLateDiscoveryDuringSetup() {
        val a = Device("reader")
        load(a)
        focus()
        coordinator.beginSetup()
        a.usb("one", PermissionState.Missing)
        clock.advanceTimeBy(2_100)
        coordinator.skip(row(CAMERA).key)
        a.usb("two", PermissionState.Missing)
        a.usb("one", PermissionState.Granted, launches.single().second)
        clock.advanceTimeBy(2_100)
        assertEquals(listOf("one", "two"), launches.map { it.first })
        a.usb("two", PermissionState.Denied, launches.last().second)
        clock.advanceTimeBy(5_000)
        assertTrue(prompts.none { it.target.row.permission == CAMERA })
        assertEquals(PermissionState.Missing, row(CAMERA).state)
    }

    @Test fun leavingOnboardingCancelsPendingSetupBeforeFirstDispatch() {
        val a = Device("reader")
        load(a)
        focus()
        coordinator.beginSetup()
        a.usb("one", PermissionState.Missing)
        clock.advanceTimeBy(1_000)
        coordinator.stop()
        coordinator.focus(null)
        focus()
        clock.advanceTimeBy(5_000)
        assertTrue(launches.isEmpty() && prompts.isEmpty())
        select("one")
        clock.advanceTimeBy(500)
        assertEquals("one", launches.single().first)
    }

    @Test fun interruptedOnboardingDoesNotRestartAfterUsbTimeout() {
        val a = Device("reader")
        load(a)
        focus()
        coordinator.beginSetup()
        a.usb("one", PermissionState.Missing)
        a.usb("two", PermissionState.Missing)
        clock.advanceTimeBy(6_000)
        assertEquals(PermissionState.TimedOut, row("one").state)
        assertEquals(PermissionState.Missing, row("two").state)
        a.usb("late", PermissionState.Missing)
        clock.advanceTimeBy(6_000)
        assertEquals(1, launches.size)
        assertTrue(prompts.isEmpty())
    }

    @Test fun discoveryAndReattachmentWaitForTheUserToSelectAnIndividualDevice() {
        val a = Device("reader")
        val b = Device("scale")
        load(a, b)
        focus()
        a.usb("one", PermissionState.Missing)
        b.usb("two", PermissionState.Missing)
        clock.advanceTimeBy(65_000)
        assertTrue(launches.isEmpty())
        assertEquals(PermissionState.Missing, row("one").state)
        assertEquals(PermissionState.Missing, row("two").state)

        select("two")
        clock.advanceTimeBy(500)
        assertEquals("two", launches.single().first)
        b.usb("two", PermissionState.Granted, launches.single().second)
        clock.advanceTimeBy(5_000)
        b.usb("two", PermissionState.NotApplicable)
        b.usb("two", PermissionState.Missing)
        coordinator.focus(null)
        focus()
        clock.advanceTimeBy(5_000)
        assertEquals(1, launches.size)
        assertEquals(PermissionState.Missing, row("two").state)
        assertEquals(PermissionState.Missing, row("one").state)
        assertTrue(prompts.isEmpty())
    }

    @Test fun fourSelectedDevicesAreSerializedAndDenialDoesNotBlockOrRepeat() {
        val devices = (1..4).map { Device("reader$it") }
        load(*devices.toTypedArray())
        devices.forEach { it.usb(it.pluginId, PermissionState.Missing) }
        clock.advanceTimeBy(2_100)
        assertTrue(launches.isEmpty())
        focus()
        select("reader1", "reader2", "reader3", "reader4")
        devices.forEachIndexed { index, d ->
            clock.advanceTimeBy(2_100)
            assertEquals(index + 1, launches.size)
            assertEquals(d.pluginId, launches.last().first)
            assertEquals(PermissionState.Pending, row(d.pluginId).state)
            val outcome = if (index == 1) PermissionState.Denied else PermissionState.Granted
            d.usb(d.pluginId, outcome, launches.last().second)
        }
        clock.advanceTimeBy(2_100)
        assertEquals(4, launches.size)
        assertTrue(row("reader2").problem)
        coordinator.request(row("reader2").key)
        clock.advanceTimeBy(2_100)
        assertEquals(5, launches.size)
        assertNotEquals(launches[1].second, launches.last().second)
        devices[1].usb("reader2", PermissionState.Granted, launches.last().second)
        clock.runCurrent()
        assertFalse(row("reader2").problem)
    }

    @Test fun duplicateUsbRequestAndCameraShareOneQueueAndFocusGate() {
        val a = Device("alpha")
        val b = Device("beta")
        load(a, b)
        a.usb("same", PermissionState.Missing)
        b.usb("same", PermissionState.Missing)
        select("same", "same")
        focus()
        clock.advanceTimeBy(2_100)
        assertEquals(setOf("alpha", "beta"), row("same").pluginIds)
        val camera = row(CAMERA)
        assertEquals(setOf("alpha", "beta"), camera.pluginIds)
        coordinator.request(camera.key)
        coordinator.request(camera.key)
        coordinator.focus(null)
        a.usb("same", PermissionState.Granted, launches.single().second)
        clock.advanceTimeBy(5_000)
        assertTrue(prompts.isEmpty())
        focus()
        clock.advanceTimeBy(2_100)
        val prompt = prompts.single()
        assertEquals(app.packageName, prompt.intent?.creatorPackage)
        coordinator.result("stale", PermissionState.Denied)
        assertEquals(PermissionState.Pending, row(CAMERA).state)
        coordinator.result(prompt.attempt, PermissionState.Denied)
        assertEquals(PermissionState.Denied, row(CAMERA).state)
        assertFalse(row(CAMERA).problem)
    }

    @Test fun modeSwitchAndAttachChooserRestartTheQuietPeriodBeforeNextDevice() {
        val scanner = Device("scanner")
        val card = Device("card")
        load(scanner, card)
        focus()
        scanner.usb("hid", PermissionState.Missing)
        card.usb("serial", PermissionState.Missing)
        select("hid", "serial")
        clock.advanceTimeBy(2_100)
        scanner.usb("hid", PermissionState.Granted, launches.single().second)
        clock.advanceTimeBy(800)
        scanner.usb("hid", PermissionState.NotApplicable)
        clock.advanceTimeBy(1_400)
        assertEquals(1, launches.size)
        coordinator.focus(null) // Android asks whether to always open the scanner in DATA mode.
        scanner.usb("data", PermissionState.Granted)
        clock.advanceTimeBy(5_000)
        focus()
        clock.advanceTimeBy(1_700)
        coordinator.focus(null)
        clock.advanceTimeBy(100)
        focus()
        clock.advanceTimeBy(500)
        assertEquals(1, launches.size)
        clock.advanceTimeBy(1_600)
        assertEquals(listOf("hid", "serial"), launches.map { it.first })
    }

    @Test fun losingFocusBeforeTheIoWorkerRunsDefersTheUsbCall() {
        val a = Device("reader")
        load(a)
        focus()
        onPending = {
            // Post the focus event ahead of the IO dispatch for this request.
            CoroutineScope(dispatcher).launch { coordinator.focus(null) }
        }
        a.usb("serial", PermissionState.Missing)
        select("serial")
        clock.advanceTimeBy(3_000)
        assertTrue(launches.isEmpty())
        assertEquals(PermissionState.Queued, row("serial").state)
        onPending = {}
        focus()
        clock.advanceTimeBy(2_100)
        assertEquals("serial", launches.single().first)
    }

    @Test fun hiddenDialogReleasesWaitingRowsAndRetryGetsANewAttempt() {
        val a = Device("reader")
        load(a)
        focus()
        a.usb("serial", PermissionState.Missing)
        a.usb("next", PermissionState.Missing)
        select("serial", "next")
        clock.advanceTimeBy(2_100)
        val old = launches.single().second
        coordinator.focus(null)
        clock.advanceTimeBy(15_000)
        assertEquals(PermissionState.Pending, row("serial").state)
        focus()
        clock.advanceTimeBy(2_200)
        coordinator.focus(null) // The system dialog regained focus during the grant check.
        clock.advanceTimeBy(1_000)
        assertEquals(PermissionState.Pending, row("serial").state)
        focus()
        clock.advanceTimeBy(3_000)
        assertEquals(PermissionState.TimedOut, row("serial").state)
        assertTrue(row("serial").actionable)
        assertEquals(PermissionState.Missing, row("next").state)
        a.usb("late-attach", PermissionState.Missing)
        clock.advanceTimeBy(65_000)
        assertEquals(PermissionState.Missing, row("late-attach").state)
        assertEquals(1, launches.size)
        select("serial")
        clock.advanceTimeBy(2_100)
        assertEquals("serial", launches.last().first)
        assertNotEquals(old, launches.last().second)
        a.usb("serial", PermissionState.Denied, old)
        clock.runCurrent()
        assertEquals(PermissionState.Pending, row("serial").state)
        a.usb("serial", PermissionState.Granted, launches.last().second)
        clock.advanceTimeBy(2_100)
        assertEquals(2, launches.size)
        assertEquals(PermissionState.Missing, row("next").state)
        assertEquals(PermissionState.Missing, row("late-attach").state)
        assertTrue(prompts.isEmpty())
    }

    @Test fun requestThatNeverTakesFocusCanBeRetriedDirectly() {
        val a = Device("reader")
        load(a)
        focus()
        a.usb("serial", PermissionState.Missing)
        select("serial")
        clock.advanceTimeBy(5_000)
        assertEquals(PermissionState.TimedOut, row("serial").state)
        coordinator.request(row("serial").key)
        clock.advanceTimeBy(500)
        assertEquals(2, launches.size)
        assertNotEquals(launches.first().second, launches.last().second)
    }

    @Test fun hardDeadlineWhileSystemHasFocusDoesNotStartAnotherDialogOnReturn() {
        val a = Device("reader")
        load(a)
        focus()
        a.usb("serial", PermissionState.Missing)
        a.usb("next", PermissionState.Missing)
        select("serial", "next")
        clock.advanceTimeBy(2_100)
        coordinator.focus(null)
        clock.advanceTimeBy(59_000)
        assertEquals(PermissionState.Pending, row("serial").state)
        clock.advanceTimeBy(2_000)
        assertEquals(PermissionState.TimedOut, row("serial").state)
        focus()
        clock.advanceTimeBy(3_000)
        coordinator.request(row("serial").key)
        coordinator.skip(row("serial").key)
        a.usb("serial", PermissionState.Granted, launches.single().second)
        clock.runCurrent()
        assertEquals(PermissionState.Granted, row("serial").state)
        assertEquals(PermissionState.Missing, row("next").state)
    }

    @Test fun timeoutAndLateResultCannotFinishAnotherAttachment() {
        val a = Device("scale")
        load(a)
        focus()
        a.usb("port", PermissionState.Missing)
        select("port")
        clock.advanceTimeBy(62_000)
        assertEquals(PermissionState.TimedOut, row("port").state)
        val old = launches.single().second
        a.usb("port", PermissionState.NotApplicable)
        a.usb("port", PermissionState.Missing)
        select("port")
        clock.advanceTimeBy(2_100)
        assertEquals(2, launches.size)
        a.usb("port", PermissionState.Denied, old)
        a.usb("port", PermissionState.Granted, old)
        clock.runCurrent()
        assertEquals(PermissionState.Pending, row("port").state)
        a.usb("port", PermissionState.NotApplicable)
        clock.runCurrent()
        assertTrue(rows.none { it.permission == "usb" })
    }

    @Test fun missingBroadcastIsReconciledWithoutAnotherPrompt() {
        val a = Device("scanner")
        load(a)
        focus()
        a.usb("port", PermissionState.Missing)
        select("port")
        clock.advanceTimeBy(2_100)
        a.onRefresh = { a.usb("port", PermissionState.Granted, launches.single().second) }
        clock.advanceTimeBy(61_000)
        assertEquals(PermissionState.Granted, row("port").state)
    }

    @Test fun longRuntimeAndSettingsVisitsKeepTheAttemptUntilAndroidReturns() {
        load(Device("camera"))
        focus()
        for (decision in listOf(PermissionState.Denied, PermissionState.SettingsRequired, PermissionState.Missing)) {
            coordinator.request(row(CAMERA).key)
            clock.advanceTimeBy(1_000)
            val request = prompts.last()
            assertEquals(decision == PermissionState.Missing, request.target.settings)
            coordinator.focus(null)
            clock.advanceTimeBy(120_000)
            assertEquals(PermissionState.Pending, row(CAMERA).state)
            coordinator.result(request.attempt, decision)
            focus()
            clock.advanceTimeBy(200)
            val expected = if (decision == PermissionState.Missing) PermissionState.SettingsRequired else decision
            assertEquals(expected, row(CAMERA).state)
        }
    }

    @Test fun sharedCameraSurvivesRemovalOfAnotherUserAndDetachesOnlyItsWaiter() {
        val a = Device("alpha")
        val b = Device("beta")
        load(a, b)
        focus()
        val first = CoroutineScope(dispatcher).async { a.context.ensureRuntimePermission(CAMERA) }
        val second = CoroutineScope(dispatcher).async { b.context.ensureRuntimePermission(CAMERA) }
        clock.advanceTimeBy(1_000)
        coordinator.remove(a.pluginId)
        clock.advanceTimeBy(100)
        assertEquals(PermissionState.Restricted, first.getCompleted())
        assertTrue(second.isActive)
        assertEquals(PermissionState.Pending, row(CAMERA).state)
        assertEquals(setOf("beta"), row(CAMERA).pluginIds)
        shadowOf(app).grantPermissions(CAMERA)
        coordinator.result(prompts.single().attempt, PermissionState.Granted)
        clock.runCurrent()
        assertEquals(PermissionState.Granted, second.getCompleted())
    }

    @Test fun returningWithoutGrantAfterPermanentDenialKeepsSettingsAction() {
        load(Device("scanner"))
        focus()
        coordinator.request(row(CAMERA).key)
        clock.advanceTimeBy(1_000)
        coordinator.result(prompts.single().attempt, PermissionState.SettingsRequired)
        coordinator.request(row(CAMERA).key)
        clock.advanceTimeBy(1_000)
        assertTrue(prompts.last().target.settings)
        coordinator.result(prompts.last().attempt, PermissionState.Missing)
        assertEquals(PermissionState.SettingsRequired, row(CAMERA).state)
        shadowOf(app).grantPermissions(CAMERA)
        coordinator.refresh()
        clock.advanceTimeBy(100)
        assertEquals(PermissionState.Granted, row(CAMERA).state)
    }

    @Test fun firstUseJoinsPendingDialogInsteadOfOpeningAnother() {
        val a = Device("alpha")
        val b = Device("beta")
        load(a, b)
        focus()
        val first = CoroutineScope(dispatcher).async { a.context.ensureRuntimePermission(CAMERA) }
        clock.advanceTimeBy(1_000)
        coordinator.focus(null)
        val second = CoroutineScope(dispatcher).async { b.context.ensureRuntimePermission(CAMERA) }
        clock.runCurrent()
        assertTrue(first.isActive && second.isActive)
        coordinator.result(prompts.single().attempt, PermissionState.Denied)
        clock.runCurrent()
        assertEquals(PermissionState.Denied, first.getCompleted())
        assertEquals(PermissionState.Denied, second.getCompleted())
    }

    @Test fun cancelledScanDoesNotLaunchLaterAfterUsb() {
        val a = Device("reader")
        load(a)
        focus()
        a.usb("port", PermissionState.Missing)
        select("port")
        clock.advanceTimeBy(2_100)
        val waiting = CoroutineScope(dispatcher).async { a.context.ensureRuntimePermission(CAMERA) }
        clock.advanceTimeBy(100)
        assertEquals(PermissionState.Queued, row(CAMERA).state)
        waiting.cancel()
        clock.runCurrent()
        a.usb("port", PermissionState.Denied, launches.single().second)
        clock.advanceTimeBy(2_000)
        assertTrue(prompts.isEmpty())
        assertEquals(PermissionState.Missing, row(CAMERA).state)
    }

    @Test fun reinitializationDropsOldAccessAndIgnoresStaleReports() {
        val a = Device("alpha")
        load(a)
        focus()
        a.usb("port", PermissionState.Missing)
        select("port")
        clock.advanceTimeBy(2_100)
        val old = a.context
        registry.initializeAll(app, EventBus())
        a.usb("new", PermissionState.Missing)
        select("new")
        old.reportUsbPermission("port", PermissionState.Denied, launches.single().second)
        clock.advanceTimeBy(2_100)
        assertEquals("new", launches.last().first)
        assertEquals(PermissionState.Pending, rows.single { it.permission == "usb" }.state)
    }

    @Test fun cancellationAndSkipDiscardOnlyWaitingRequests() {
        val a = Device("scanner")
        load(a)
        a.usb("first", PermissionState.Missing)
        a.usb("second", PermissionState.Missing)
        select("first", "second")
        coordinator.skip(row("first").key)
        focus()
        clock.advanceTimeBy(2_100)
        assertEquals("second", launches.single().first)
        select("first")
        coordinator.request(row(CAMERA).key)
        coordinator.stop()
        a.usb("second", PermissionState.Denied, launches.single().second)
        clock.advanceTimeBy(4_000)
        assertEquals(1, launches.size)
        assertTrue(prompts.isEmpty())
    }
}
