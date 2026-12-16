package dev.duma.android.hal.client.contract

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** The declared length of a streamed payload exceeds the receiver's limit. Nothing was read. */
class PayloadTooLargeException(val declaredLength: Long, val maxBytes: Long) :
    IOException("Payload of $declaredLength bytes exceeds the limit of $maxBytes bytes")

/** A streamed payload could not be written or read within its timeout. */
class PayloadTimeoutException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Stream codec behind [HalPayload]. Works on plain [InputStream]/[OutputStream] so the logic is
 * testable without Binder; [HalPayload] plugs `ParcelFileDescriptor` streams and abort actions in.
 *
 * Threading: writers run on a small bounded pool of daemon threads (never blocks the caller, never
 * keeps the process alive); timeouts are enforced by one daemon watchdog thread. A timeout never relies
 * on interrupting a thread: it runs the caller-provided `abort` action, which must close the underlying
 * stream/descriptor (closing is what unblocks a stuck pipe read/write).
 */
internal object PayloadStreams {
    private const val CHUNK = 64 * 1024
    private const val MAX_WRITERS = 8
    private const val MAX_QUEUED_WRITERS = 64

    private val threadCounter = AtomicInteger()

    private fun daemonFactory(prefix: String) = ThreadFactory { r ->
        Thread(r, "$prefix-${threadCounter.incrementAndGet()}").apply { isDaemon = true }
    }

    private val writers: ThreadPoolExecutor = ThreadPoolExecutor(
        MAX_WRITERS, MAX_WRITERS, 30, TimeUnit.SECONDS,
        LinkedBlockingQueue(MAX_QUEUED_WRITERS), daemonFactory("hal-payload-writer")
    ).apply { allowCoreThreadTimeOut(true) }

    private val watchdog: ScheduledThreadPoolExecutor =
        ScheduledThreadPoolExecutor(1, daemonFactory("hal-payload-watchdog")).apply {
            removeOnCancelPolicy = true
        }

    /**
     * Writes [bytes] to [out] on a writer thread and closes [out] when done. The timeout is wall-clock
     * from this call (queueing included). On timeout or failure [abort] is called instead of a normal
     * close (for a reliable pipe: `closeWithError`), so the reader sees an error rather than a clean EOF.
     *
     * @throws java.util.concurrent.RejectedExecutionException if the writer pool is saturated
     *   ([abort] has been invoked already).
     */
    fun writeAsync(
        bytes: ByteArray,
        out: OutputStream,
        timeoutMs: Long,
        abort: (Throwable) -> Unit = { runCatching { out.close() } }
    ) {
        val done = AtomicBoolean(false)
        val timer = watchdog.schedule({
            if (done.compareAndSet(false, true)) {
                abort(PayloadTimeoutException("Payload write timed out after $timeoutMs ms"))
            }
        }, timeoutMs, TimeUnit.MILLISECONDS)

        try {
            writers.execute {
                var failure: Throwable? = null
                try {
                    var offset = 0
                    while (offset < bytes.size && !done.get()) {
                        val n = minOf(CHUNK, bytes.size - offset)
                        out.write(bytes, offset, n)
                        offset += n
                    }
                    out.flush()
                } catch (t: Throwable) {
                    failure = t
                }
                val won = done.compareAndSet(false, true)
                timer.cancel(false)
                if (won) {
                    if (failure == null) runCatching { out.close() } else abort(failure)
                }
            }
        } catch (t: Throwable) {
            done.set(true)
            timer.cancel(false)
            abort(t)
            throw t
        }
    }

    /**
     * Reads exactly [length] bytes from [input] and decodes them as strict UTF-8.
     *
     * [length] is validated against [maxBytes] before the first read. The read happens on the calling
     * thread; after [timeoutMs] [abort] is invoked (it must close [input]) to unblock it. The caller
     * remains responsible for closing [input] afterwards.
     */
    fun readUtf8(
        input: InputStream,
        length: Long,
        maxBytes: Long,
        timeoutMs: Long,
        abort: () -> Unit = { runCatching { input.close() } }
    ): String {
        if (length < 0) throw IOException("Invalid payload length: $length")
        if (length > maxBytes) throw PayloadTooLargeException(length, maxBytes)
        if (length > Int.MAX_VALUE - 8) throw PayloadTooLargeException(length, Int.MAX_VALUE - 8L)
        if (length == 0L) return ""

        val finished = AtomicBoolean(false)
        val timedOut = AtomicBoolean(false)
        val timer = watchdog.schedule({
            if (finished.compareAndSet(false, true)) {
                timedOut.set(true)
                abort()
            }
        }, timeoutMs, TimeUnit.MILLISECONDS)

        val bytes = try {
            // Grow incrementally: a lying sender must not make us allocate the full declared size up front.
            val sink = ByteArrayOutputStream(minOf(length, CHUNK.toLong()).toInt())
            val buf = ByteArray(CHUNK)
            var remaining = length
            while (remaining > 0) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (n < 0) throw IOException("Payload stream ended after ${length - remaining} of $length bytes")
                sink.write(buf, 0, n)
                remaining -= n
            }
            if (!finished.compareAndSet(false, true)) {
                throw PayloadTimeoutException("Payload read timed out after $timeoutMs ms")
            }
            sink.toByteArray()
        } catch (e: PayloadTimeoutException) {
            throw e
        } catch (e: IOException) {
            if (timedOut.get()) throw PayloadTimeoutException("Payload read timed out after $timeoutMs ms", e)
            throw e
        } finally {
            timer.cancel(false)
        }

        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            throw IOException("Payload is not valid UTF-8", e)
        }
    }
}
