package dev.duma.android.hal.service.ui.access

import dev.duma.android.hal.service.auth.AccessDecision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AccessViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val backend = FakeAccessBackend()
    private val running = MutableStateFlow(true)
    private var time = NOW
    private var changed = 0

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.vm(): AccessViewModel {
        val vm = AccessViewModel(backend, running, onChanged = { changed++ }, clock = { time }, tickMillis = 30_000, io = dispatcher)
        vm.tokens.onEach { }.launchIn(backgroundScope)
        vm.requests.onEach { }.launchIn(backgroundScope)
        return vm
    }

    @Test fun `tokens load from the database newest first, and follow it`() = runTest(dispatcher) {
        backend.tokenFlow.value = listOf(tokenEntity(1), tokenEntity(2))
        val vm = vm()
        assertEquals(TokensUiState.Loading, vm.tokens.value)
        runCurrent()
        assertEquals(listOf(1L, 2L), (vm.tokens.value as TokensUiState.Ready).items.map { it.id })
        backend.tokenFlow.value = backend.tokenFlow.value + tokenEntity(3, grantedAt = NOW + 5)
        runCurrent()
        assertEquals(3L, (vm.tokens.value as TokensUiState.Ready).items.first().id)
    }

    @Test fun `a stopped service shows the stopped state, not the tokens`() = runTest(dispatcher) {
        backend.tokenFlow.value = listOf(tokenEntity(1))
        running.value = false
        val vm = vm()
        runCurrent()
        assertEquals(TokensUiState.ServiceStopped, vm.tokens.value)
        running.value = true
        runCurrent()
        assertTrue(vm.tokens.value is TokensUiState.Ready)
    }

    @Test fun `tokens that expire while the screen is open disappear on the next tick`() = runTest(dispatcher) {
        backend.tokenFlow.value = listOf(tokenEntity(1, expiresAt = NOW + 10_000))
        val vm = vm()
        runCurrent()
        assertEquals(1, (vm.tokens.value as TokensUiState.Ready).items.size)
        time += 60_000
        advanceTimeBy(31_000)
        assertTrue((vm.tokens.value as TokensUiState.Ready).items.isEmpty())
    }

    @Test fun `revoking asks first and only a confirmation revokes`() = runTest(dispatcher) {
        backend.tokenFlow.value = listOf(tokenEntity(1, clientId = "pos-frontend"), tokenEntity(2))
        val vm = vm()
        runCurrent()
        vm.requestRevoke(1)
        runCurrent()
        assertEquals(1L, vm.pendingRevoke.value)
        assertTrue(backend.revoked.isEmpty())

        vm.dismissRevoke()
        runCurrent()
        assertNull(vm.pendingRevoke.value)
        assertTrue(backend.revoked.isEmpty())

        vm.requestRevoke(1)
        vm.confirmRevoke()
        runCurrent()
        assertEquals(listOf(1L), backend.revoked)
        assertNull(vm.pendingRevoke.value)
        assertEquals(listOf(2L), (vm.tokens.value as TokensUiState.Ready).items.map { it.id })
        assertEquals(1, changed)
    }

    @Test fun `revoke result is reported once, failure too`() = runTest(dispatcher) {
        backend.tokenFlow.value = listOf(tokenEntity(1, clientId = "pos-frontend"))
        val vm = vm()
        val messages = mutableListOf<AccessMessage>()
        vm.messages.onEach { messages += it }.launchIn(backgroundScope)
        runCurrent()
        vm.requestRevoke(1); vm.confirmRevoke(); runCurrent()
        assertEquals(listOf<AccessMessage>(AccessMessage.Revoked(1, "pos-frontend")), messages)

        backend.tokenFlow.value = listOf(tokenEntity(5, clientId = "other"))
        backend.revokeFails = true
        runCurrent()
        vm.requestRevoke(5); vm.confirmRevoke(); runCurrent()
        assertEquals(AccessMessage.RevokeFailed("other"), messages.last())
        assertEquals(1, (vm.tokens.value as TokensUiState.Ready).items.size)
    }

    @Test fun `requests follow the log`() = runTest(dispatcher) {
        backend.requestFlow.value = listOf(requestEntity(1, decision = AccessDecision.TimedOut))
        val vm = vm()
        assertFalse(vm.requests.value.loaded)
        runCurrent()
        assertEquals(1, vm.requests.value.items.size)
        backend.requestFlow.value = listOf(requestEntity(2), requestEntity(1))
        runCurrent()
        assertEquals(2, vm.requests.value.items.size)
    }

    @Test fun `super permissions and the device key are written through and re-read`() = runTest(dispatcher) {
        val vm = vm()
        runCurrent()
        assertFalse(vm.signIn.value.superAllowed)
        vm.setSuperAllowed(true)
        vm.setDeviceKeyEnabled(true)
        runCurrent()
        assertTrue(vm.signIn.value.superAllowed)
        assertTrue(vm.signIn.value.deviceKeyEnabled)
        assertEquals(listOf("super=true", "key=true"), backend.calls)
    }

    @Test fun `the key is held in state only while it is shown`() = runTest(dispatcher) {
        backend.facts = SignInFacts(false, true)
        val vm = vm()
        runCurrent()
        assertNull(vm.signIn.value.deviceKey)
        vm.showKey(); runCurrent()
        assertEquals("SECRET-KEY", vm.signIn.value.deviceKey)
        assertTrue(vm.signIn.value.keyShown)
        vm.hideKey(); runCurrent()
        assertNull(vm.signIn.value.deviceKey)
        assertFalse(vm.signIn.value.keyShown)
        assertEquals("SECRET-KEY", vm.deviceKeyForCopy())
    }

    @Test fun `turning the device key off masks it again`() = runTest(dispatcher) {
        backend.facts = SignInFacts(false, true)
        val vm = vm()
        vm.showKey(); runCurrent()
        vm.setDeviceKeyEnabled(false); runCurrent()
        assertFalse(vm.signIn.value.keyShown)
        assertNull(vm.signIn.value.deviceKey)
        vm.setDeviceKeyEnabled(true); runCurrent()
        assertFalse(vm.signIn.value.keyShown)
    }
}
