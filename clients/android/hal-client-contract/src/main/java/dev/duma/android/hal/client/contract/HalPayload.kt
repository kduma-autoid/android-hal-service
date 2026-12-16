package dev.duma.android.hal.client.contract

import android.os.BadParcelableException
import android.os.Build
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Parcelable
import java.io.Closeable
import java.io.IOException

/**
 * A UTF-8 JSON text (or null) that can cross Binder regardless of size.
 *
 * Parcel layout: `int format (=1)`, `int kind` (0 null, 1 inline, 2 stream);
 * inline: `byteArray`; stream: `long length` + `ParcelFileDescriptor`.
 *
 * Small texts (<= [HalProtocol.INLINE_LIMIT_BYTES] encoded bytes) travel inline in the transaction.
 * Larger ones are streamed through a pipe: [of] creates the pipe, hands the write end to a bounded daemon
 * writer ([PayloadStreams]) and keeps the read end, which is what gets parcelled. The writer enforces a
 * write timeout and closes its end when done; on timeout/failure it uses `closeWithError` (reliable pipe,
 * API 26+) so the reader sees an error, not a silent truncation. On API 24-25 only a plain pipe exists;
 * truncation is then still detected because the reader insists on exactly `length` bytes.
 *
 * ## Descriptor ownership and lifetime
 * - The **sender** creates the payload and must close it (`use {}`) after the binder call returns. The
 *   call duplicates the descriptor into the transaction, so closing the sender's copy is safe even for
 *   `oneway` calls (the kernel already holds its own reference). Not closing leaks an FD until GC.
 * - The **receiver** owns what it unparcelled and must either [readUtf8] (which always closes the
 *   descriptor) or [close] it. Unread payloads (e.g. a cancelled request) must still be closed, otherwise
 *   the writer on the other side stays blocked until its timeout.
 * - [writeToParcel] does NOT close the descriptor unless `PARCELABLE_WRITE_RETURN_VALUE` is set: a
 *   payload is routinely parcelled more than once (retry, fan-out of one event to several sessions) and
 *   the sender's [close] is the single deterministic release point. With the return-value flag the
 *   framework convention is "ownership moves into the parcel", so we close and mark ourselves closed.
 * - A streamed payload can be read once; a second [readUtf8] throws [IllegalStateException]. Inline and
 *   null payloads are plain values and may be read repeatedly.
 */
class HalPayload private constructor(
    private val kind: Int,
    private val inline: ByteArray?,
    private val length: Long,
    private var fd: ParcelFileDescriptor?
) : Parcelable, Closeable {

    private var consumed = false // stream only; guarded by this

    /** True for the null payload. */
    val isEmpty: Boolean get() = kind == KIND_NULL

    /** True if the content travels (or traveled) through a descriptor. */
    val isStreamed: Boolean get() = kind == KIND_STREAM

    /** Size of the UTF-8 encoded content in bytes (declared length for streams). */
    val byteLength: Long
        get() = when (kind) {
            KIND_INLINE -> inline!!.size.toLong()
            KIND_STREAM -> length
            else -> 0L
        }

    /**
     * Reads the content. Streamed payloads: rejects a declared length above [maxBytes] with
     * [PayloadTooLargeException] without reading, reads exactly the declared number of bytes (a short
     * stream is an [IOException]), gives up with [PayloadTimeoutException] after [timeoutMs] by closing
     * the descriptor, and always closes the descriptor. Single-use for streams.
     */
    @Throws(IOException::class)
    fun readUtf8(
        maxBytes: Long = HalProtocol.DEFAULT_MAX_PAYLOAD_BYTES,
        timeoutMs: Long = HalProtocol.DEFAULT_STREAM_TIMEOUT_MS
    ): String? {
        when (kind) {
            KIND_NULL -> return null
            KIND_INLINE -> {
                if (inline!!.size > maxBytes) throw PayloadTooLargeException(inline.size.toLong(), maxBytes)
                return String(inline, Charsets.UTF_8)
            }
        }
        val descriptor: ParcelFileDescriptor
        synchronized(this) {
            check(!consumed) { "HalPayload stream was already read or closed" }
            consumed = true
            descriptor = fd!!
            fd = null
        }
        val input = ParcelFileDescriptor.AutoCloseInputStream(descriptor)
        try {
            return PayloadStreams.readUtf8(input, length, maxBytes, timeoutMs, abort = { closeQuietly(descriptor) })
        } finally {
            closeQuietly(descriptor)
        }
    }

    /** Releases an unread descriptor. Idempotent; a closed streamed payload can no longer be read. */
    override fun close() {
        val descriptor = synchronized(this) {
            consumed = true
            fd.also { fd = null }
        }
        if (descriptor != null) closeQuietly(descriptor)
    }

    override fun describeContents(): Int =
        if (kind == KIND_STREAM) Parcelable.CONTENTS_FILE_DESCRIPTOR else 0

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(FORMAT)
        dest.writeInt(kind)
        when (kind) {
            KIND_INLINE -> dest.writeByteArray(inline)
            KIND_STREAM -> {
                val descriptor = synchronized(this) {
                    check(!consumed) { "HalPayload stream was already read or closed" }
                    fd!!
                }
                dest.writeLong(length)
                // ParcelFileDescriptor.writeToParcel dups the fd and closes the original only when
                // PARCELABLE_WRITE_RETURN_VALUE is set, which is exactly the policy documented above.
                descriptor.writeToParcel(dest, flags)
                if (flags and Parcelable.PARCELABLE_WRITE_RETURN_VALUE != 0) {
                    synchronized(this) { consumed = true; fd = null }
                }
            }
        }
    }

    override fun toString(): String = when (kind) {
        KIND_NULL -> "HalPayload(null)"
        KIND_INLINE -> "HalPayload(inline, ${inline!!.size} bytes)"
        else -> "HalPayload(stream, $length bytes)"
    }

    companion object {
        private const val FORMAT = 1
        private const val KIND_NULL = 0
        private const val KIND_INLINE = 1
        private const val KIND_STREAM = 2

        /** The null payload. Stateless, so sharing and closing it is harmless. */
        @JvmField
        val EMPTY: HalPayload = HalPayload(KIND_NULL, null, 0, null)

        /**
         * Wraps [json]. Texts above [HalProtocol.INLINE_LIMIT_BYTES] are streamed; the write end is
         * serviced asynchronously and aborted after [writeTimeoutMs] if nobody reads.
         *
         * @throws IOException if the pipe cannot be created or the writer pool is saturated.
         */
        @JvmStatic
        @JvmOverloads
        @Throws(IOException::class)
        fun of(json: String?, writeTimeoutMs: Long = HalProtocol.DEFAULT_STREAM_TIMEOUT_MS): HalPayload {
            if (json == null) return EMPTY
            val bytes = json.toByteArray(Charsets.UTF_8)
            if (bytes.size <= HalProtocol.INLINE_LIMIT_BYTES) return HalPayload(KIND_INLINE, bytes, 0, null)

            val pipe = createPipe()
            val readEnd = pipe[0]
            val writeEnd = pipe[1]
            try {
                PayloadStreams.writeAsync(
                    bytes,
                    ParcelFileDescriptor.AutoCloseOutputStream(writeEnd),
                    writeTimeoutMs,
                    abort = { cause -> abortWriter(writeEnd, cause) }
                )
            } catch (t: Throwable) {
                closeQuietly(readEnd)
                throw IOException("Cannot start payload writer", t)
            }
            return HalPayload(KIND_STREAM, null, bytes.size.toLong(), readEnd)
        }

        private fun createPipe(): Array<ParcelFileDescriptor> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ParcelFileDescriptor.createReliablePipe()
            else ParcelFileDescriptor.createPipe()

        private fun abortWriter(writeEnd: ParcelFileDescriptor, cause: Throwable) {
            try {
                writeEnd.closeWithError(cause.message ?: cause.javaClass.simpleName)
            } catch (_: Exception) {
                // already closed
            }
        }

        private fun closeQuietly(fd: ParcelFileDescriptor) {
            try {
                fd.close()
            } catch (_: Exception) {
                // reliable-pipe close may report the peer's error; nothing useful to do with it here
            }
        }

        @JvmField
        val CREATOR: Parcelable.Creator<HalPayload> = object : Parcelable.Creator<HalPayload> {
            override fun createFromParcel(source: Parcel): HalPayload {
                val format = source.readInt()
                if (format != FORMAT) throw BadParcelableException("Unsupported HalPayload format $format")
                return when (val kind = source.readInt()) {
                    KIND_NULL -> EMPTY
                    KIND_INLINE -> HalPayload(KIND_INLINE, source.createByteArray() ?: ByteArray(0), 0, null)
                    KIND_STREAM -> {
                        val length = source.readLong()
                        val descriptor = ParcelFileDescriptor.CREATOR.createFromParcel(source)
                        HalPayload(KIND_STREAM, null, length, descriptor)
                    }
                    else -> throw BadParcelableException("Unknown HalPayload kind $kind")
                }
            }

            override fun newArray(size: Int): Array<HalPayload?> = arrayOfNulls(size)
        }
    }
}
