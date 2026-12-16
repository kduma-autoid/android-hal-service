package dev.duma.android.hal.client.contract

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PayloadStreamsTest {

    /** Stream whose read blocks until close(), like a pipe with a silent writer. */
    private class BlockingInput : InputStream() {
        val closed = CountDownLatch(1)
        val readCalls = java.util.concurrent.atomic.AtomicInteger()
        override fun read(): Int = read(ByteArray(1), 0, 1)
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            readCalls.incrementAndGet()
            closed.await()
            throw IOException("closed")
        }
        override fun close() = closed.countDown()
    }

    @Test
    fun `round trips more than one MiB through java pipes`() {
        val text = buildString { while (length < 1_500_000) append("zażółć gęślą jaźń ") }
        val bytes = text.toByteArray()
        val reader = PipedInputStream(8 * 1024)
        val writer = PipedOutputStream(reader)
        PayloadStreams.writeAsync(bytes, writer, 10_000)
        val result = PayloadStreams.readUtf8(reader, bytes.size.toLong(), 32L * 1024 * 1024, 10_000)
        assertEquals(text, result)
    }

    @Test
    fun `reads exactly the declared length`() {
        val input = ByteArrayInputStream("abcdefghij".toByteArray())
        assertEquals("abcde", PayloadStreams.readUtf8(input, 5, 100, 1000))
        assertEquals(5, input.available())
    }

    @Test
    fun `rejects too large declared length without reading`() {
        val input = BlockingInput()
        val e = assertFailsWith<PayloadTooLargeException> { PayloadStreams.readUtf8(input, 101, 100, 1000) }
        assertEquals(101, e.declaredLength)
        assertEquals(0, input.readCalls.get())
    }

    @Test
    fun `rejects negative length`() {
        assertFailsWith<IOException> { PayloadStreams.readUtf8(ByteArrayInputStream(ByteArray(0)), -1, 100, 1000) }
    }

    @Test
    fun `times out when the writer never writes and closes the stream`() {
        val input = BlockingInput()
        val started = System.nanoTime()
        assertFailsWith<PayloadTimeoutException> { PayloadStreams.readUtf8(input, 10, 100, 200) }
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 5_000)
        assertEquals(0, input.closed.count) // abort closed it
    }

    @Test
    fun `short stream fails`() {
        val e = assertFailsWith<IOException> {
            PayloadStreams.readUtf8(ByteArrayInputStream("abc".toByteArray()), 10, 100, 1000)
        }
        assertTrue(e !is PayloadTimeoutException)
    }

    @Test
    fun `invalid utf8 fails`() {
        assertFailsWith<IOException> {
            PayloadStreams.readUtf8(ByteArrayInputStream(byteArrayOf(0xC3.toByte())), 1, 100, 1000)
        }
    }

    @Test
    fun `writer aborts a blocked write on timeout`() {
        val blocked = CountDownLatch(1)
        val aborted = CountDownLatch(1)
        val cause = AtomicReference<Throwable>()
        val out = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) {
                blocked.countDown()
                aborted.await()
                throw IOException("broken")
            }
        }
        PayloadStreams.writeAsync(ByteArray(1000), out, 200, abort = { cause.set(it); aborted.countDown() })
        assertTrue(aborted.await(5, TimeUnit.SECONDS))
        assertTrue(cause.get() is PayloadTimeoutException)
    }

    @Test
    fun `writer closes normally on success and does not abort`() {
        val closed = CountDownLatch(1)
        val aborted = AtomicBoolean(false)
        val sink = ByteArrayOutputStream()
        val out = object : OutputStream() {
            override fun write(b: Int) = sink.write(b)
            override fun write(b: ByteArray, off: Int, len: Int) = sink.write(b, off, len)
            override fun close() = closed.countDown()
        }
        PayloadStreams.writeAsync(ByteArray(200_000) { 1 }, out, 5_000, abort = { aborted.set(true) })
        assertTrue(closed.await(5, TimeUnit.SECONDS))
        assertEquals(200_000, sink.size())
        assertTrue(!aborted.get())
    }

    @Test
    fun `writer failure triggers abort`() {
        val cause = AtomicReference<Throwable>()
        val aborted = CountDownLatch(1)
        val out = object : OutputStream() {
            override fun write(b: Int) = throw IOException("boom")
        }
        PayloadStreams.writeAsync(ByteArray(10), out, 5_000, abort = { cause.set(it); aborted.countDown() })
        assertTrue(aborted.await(5, TimeUnit.SECONDS))
        assertEquals("boom", cause.get().message)
    }
}
