package dev.duma.android.hal.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import dev.duma.android.hal.client.core.AuthState;
import dev.duma.android.hal.client.core.ConnectionState;
import dev.duma.android.hal.client.core.HalDisposedException;
import dev.duma.android.hal.client.core.HalEvent;
import dev.duma.android.hal.client.core.HalException;
import dev.duma.android.hal.client.core.HalResult;
import dev.duma.android.hal.client.core.HalUnauthorizedException;
import dev.duma.android.hal.client.core.TokenInfo;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Exercises the Java-facing API exactly as a Java app would use it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {34})
public class HalClientJavaTest {
    private TestExecutor executor;
    private FakeConnection connection;
    private HalClient client;

    @Before
    public void setUp() {
        executor = new TestExecutor();
        connection = new FakeConnection();
        client = FakesKt.newTestClient(connection, executor);
    }

    @After
    public void tearDown() {
        client.close();
        executor.shutdown();
    }

    private static void await(CountDownLatch latch) throws InterruptedException {
        assertTrue("timed out", latch.await(10, TimeUnit.SECONDS));
    }

    @Test
    public void executeAsyncDeliversResultOnCallbackExecutor() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<HalResult> result = new AtomicReference<>();
        AtomicReference<String> thread = new AtomicReference<>();
        client.executeAsync(
                "printer.print",
                "{\"a\":1}",
                r -> {
                    thread.set(Thread.currentThread().getName());
                    result.set(r);
                    latch.countDown();
                },
                e -> latch.countDown());
        await(latch);
        assertEquals("prov", result.get().getProvider());
        assertEquals(TestExecutor.THREAD, thread.get());
    }

    @Test
    public void connectAndTokenFlow() throws Exception {
        HalClient c = FakesKt.newTestClient(connection, executor, HalMode.REMOTE_ONLY, null, b -> {
            b.serviceKey("key");
            return kotlin.Unit.INSTANCE;
        });
        try {
            CountDownLatch connected = new CountDownLatch(1);
            c.connectAsync(connected::countDown, e -> { });
            await(connected);
            CountDownLatch latch = new CountDownLatch(1);
            AtomicReference<TokenInfo> token = new AtomicReference<>();
            c.requestTokenAsync(t -> { token.set(t); latch.countDown(); }, e -> latch.countDown());
            await(latch);
            assertEquals("tok", token.get().getToken());
            CountDownLatch withPerms = new CountDownLatch(1);
            c.requestTokenAsync(java.util.Arrays.asList("scanner"), t -> withPerms.countDown(), e -> { });
            await(withPerms);
            CountDownLatch auth = new CountDownLatch(1);
            c.authenticateAsync("tok", auth::countDown, e -> { });
            await(auth);
        } finally {
            c.close();
        }
    }

    @Test
    public void errorsAreHalExceptions() throws Exception {
        HalClient c = FakesKt.newTestClient(connection, executor, HalMode.REMOTE_ONLY, null);
        try {
            CountDownLatch latch = new CountDownLatch(1);
            AtomicReference<HalException> error = new AtomicReference<>();
            c.executeAsync("printer.print", null, r -> latch.countDown(), e -> { error.set(e); latch.countDown(); });
            await(latch);
            assertTrue(error.get() instanceof HalUnauthorizedException);
            assertEquals("unauthorized", error.get().getCode());
        } finally {
            c.close();
        }
    }

    @Test
    public void nonHalFailuresAreWrapped() throws Exception {
        connection.getSession().failExecutes(new IllegalStateException("boom"));
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<HalException> error = new AtomicReference<>();
        client.executeAsync("x.y", r -> latch.countDown(), e -> { error.set(e); latch.countDown(); });
        await(latch);
        assertEquals("internal_error", error.get().getCode());
        assertTrue(error.get().getCause() instanceof IllegalStateException);
    }

    @Test
    public void cancelSuppressesCallbacks() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        connection.getSession().hangExecutes(started);
        List<String> calls = new CopyOnWriteArrayList<>();
        Cancellable op = client.executeAsync("slow.op", null, r -> calls.add("ok"), e -> calls.add("err"));
        await(started);
        assertFalse(op.isDone());
        op.cancel();
        op.cancel();
        assertTrue(op.isDone());
        executor.drain();
        Thread.sleep(100);
        executor.drain();
        assertTrue("no callback after cancel: " + calls, calls.isEmpty());
    }

    @Test
    public void subscriptionDeliversEventsAndCloseIsIdempotent() throws Exception {
        CountDownLatch got = new CountDownLatch(1);
        List<HalEvent> events = new CopyOnWriteArrayList<>();
        Subscription sub = client.on("scanner.onScan", e -> { events.add(e); got.countDown(); }, e -> { });
        while (!connection.getSession().getSubscribed().contains("scanner.onScan")) {
            Thread.sleep(10);
        }
        connection.getEventFlow().tryEmit(new HalEvent("scanner.onScan", "{\"code\":\"1\"}", "scanner"));
        await(got);
        assertEquals("scanner", events.get(0).getSource());
        assertFalse(sub.isClosed());
        sub.close();
        sub.close();
        assertTrue(sub.isClosed());
        connection.getEventFlow().tryEmit(new HalEvent("scanner.onScan", "{}", "scanner"));
        executor.drain();
        Thread.sleep(100);
        executor.drain();
        assertEquals(1, events.size());
    }

    @Test
    public void stateListenersGetCurrentValueAndChanges() throws Exception {
        List<ConnectionState> states = new CopyOnWriteArrayList<>();
        List<AuthState> auths = new CopyOnWriteArrayList<>();
        Subscription s1 = client.addConnectionStateListener(states::add);
        Subscription s2 = client.addAuthStateListener(auths::add);
        CountDownLatch done = new CountDownLatch(1);
        client.connectAsync(done::countDown, e -> { });
        await(done);
        long end = System.currentTimeMillis() + 10_000;
        while (!states.contains(ConnectionState.CONNECTED) && System.currentTimeMillis() < end) {
            Thread.sleep(10);
        }
        assertEquals(ConnectionState.DISCONNECTED, states.get(0));
        assertTrue(states.contains(ConnectionState.CONNECTED));
        assertFalse(auths.isEmpty());
        s1.close();
        s2.close();
        client.addProviderChangeListener(c -> { }).close();
    }

    @Test
    public void closeFailsInFlightOperationsWithDisposed() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        connection.getSession().hangExecutes(started);
        CountDownLatch failed = new CountDownLatch(1);
        AtomicReference<HalException> error = new AtomicReference<>();
        client.executeAsync("slow.op", null, r -> { }, e -> { error.set(e); failed.countDown(); });
        await(started);
        Subscription sub = client.on("a.b", e -> { }, e -> { });
        client.close();
        client.close();
        await(failed);
        assertTrue(error.get() instanceof HalDisposedException);
        assertTrue(sub.isClosed());
    }

    @Test
    public void closedClientReportsDisposedToCallbacks() throws Exception {
        client.close();
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<HalException> error = new AtomicReference<>();
        Cancellable op = client.executeAsync("a.b", null, r -> { }, e -> { error.set(e); latch.countDown(); });
        await(latch);
        assertTrue(error.get() instanceof HalDisposedException);
        assertTrue(op.isDone());
        assertNotNull(client.getConnectionState());
        assertNull(null);
    }

    @Test
    public void describeAsync() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<HalResult> r = new AtomicReference<>();
        client.getDescribeAsync(x -> { r.set(x); latch.countDown(); }, e -> latch.countDown());
        await(latch);
        assertEquals(FakesKt.EMPTY_DESCRIBE, r.get().getBody());
        CountDownLatch st = new CountDownLatch(1);
        client.getStatusAsync(x -> st.countDown(), e -> st.countDown());
        await(st);
    }
}
