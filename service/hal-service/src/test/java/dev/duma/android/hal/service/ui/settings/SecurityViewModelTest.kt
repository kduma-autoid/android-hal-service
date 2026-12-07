package dev.duma.android.hal.service.ui.settings

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeSecurityBackend : SecurityBackend {
    var facts = SecurityFacts(superAllowed = false, deviceKeyEnabled = false)
    var key = "SECRET-KEY"
    val calls = mutableListOf<String>()

    override fun read() = facts
    override fun setSuperAllowed(allowed: Boolean) { calls += "super=$allowed"; facts = facts.copy(superAllowed = allowed) }
    override fun setDeviceKeyEnabled(enabled: Boolean) { calls += "key=$enabled"; facts = facts.copy(deviceKeyEnabled = enabled) }
    override fun deviceKey() = key
}

/** Settings -> Security behaviour, moved unchanged from Access -> Sign-in. */
@OptIn(ExperimentalCoroutinesApi::class)
class SecurityViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val backend = FakeSecurityBackend()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm() = SecurityViewModel(backend)

    @Test fun `super permissions and the device key are written through and re-read`() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        assertFalse(vm.state.value.superAllowed)
        vm.setSuperAllowed(true)
        vm.setDeviceKeyEnabled(true)
        runCurrent()
        assertTrue(vm.state.value.superAllowed)
        assertTrue(vm.state.value.deviceKeyEnabled)
        assertEquals(listOf("super=true", "key=true"), backend.calls)
    }

    @Test fun `the key is held in state only while it is shown`() = runTest(dispatcher) {
        backend.facts = SecurityFacts(false, true)
        val vm = vm()
        runCurrent()
        assertNull(vm.state.value.deviceKey)
        vm.showKey(); runCurrent()
        assertEquals("SECRET-KEY", vm.state.value.deviceKey)
        assertTrue(vm.state.value.keyShown)
        vm.hideKey(); runCurrent()
        assertNull(vm.state.value.deviceKey)
        assertFalse(vm.state.value.keyShown)
        assertEquals("SECRET-KEY", vm.deviceKeyForCopy())
    }

    @Test fun `turning the device key off masks it again`() = runTest(dispatcher) {
        backend.facts = SecurityFacts(false, true)
        val vm = vm()
        vm.showKey(); runCurrent()
        vm.setDeviceKeyEnabled(false); runCurrent()
        assertFalse(vm.state.value.keyShown)
        assertNull(vm.state.value.deviceKey)
        vm.setDeviceKeyEnabled(true); runCurrent()
        assertFalse(vm.state.value.keyShown)
    }

    @Test fun `refresh picks up a change made elsewhere`() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        backend.facts = SecurityFacts(superAllowed = true, deviceKeyEnabled = false)
        vm.refresh(); runCurrent()
        assertTrue(vm.state.value.superAllowed)
    }
}
