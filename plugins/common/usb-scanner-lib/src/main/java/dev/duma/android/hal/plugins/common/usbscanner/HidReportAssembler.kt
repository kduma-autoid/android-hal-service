package dev.duma.android.hal.plugins.common.usbscanner

import java.io.ByteArrayOutputStream

/** A HID report, or a message assembled from them, broke the framing; the boundary of the next is restored. */
class FramingException(message: String) : Exception(message)

/**
 * Joins messages a scanner sends in 64-byte HID reports: `[reportId, length, up to 56 bytes, …, more]`, where
 * the last byte is 1 while the message continues. [isStandalone] tells a payload that is a whole message by
 * itself and never continues another; it ends whatever was being assembled.
 */
class HidReportAssembler(
    private val reportId: Int,
    private val maxMessageSize: Int = 16 * 1024,
    private val fragmentDeadlineMs: Long = 1_000,
    private val isStandalone: (payload: ByteArray) -> Boolean = { false },
) {
    /** [epoch] of the message's first report. */
    data class CompletedMessage(val bytes: ByteArray, val epoch: Long)

    private val message = ByteArrayOutputStream()
    private var startedAtMs: Long? = null
    private var startedEpoch: Long? = null
    private var discarding = false

    /** The whole message once [report] ends it, otherwise null; throws [FramingException]. */
    @Synchronized
    fun accept(report: ByteArray, nowMs: Long): ByteArray? =
        acceptTagged(report, nowMs, 0)?.bytes

    @Synchronized
    fun acceptTagged(report: ByteArray, nowMs: Long, epoch: Long): CompletedMessage? {
        if (startedAtMs != null || discarding) {
            standalone(report)?.let { payload ->
                reset()
                return CompletedMessage(payload, epoch)
            }
        }
        val started = startedAtMs
        if (started != null && nowMs - started > fragmentDeadlineMs) {
            fail("HID fragment deadline exceeded", report)
        }
        if (report.size != REPORT_SIZE) {
            rejectShortReport(report.size)
        }
        if ((report[0].toInt() and 0xFF) != reportId) {
            fail("Unexpected HID report id", report)
        }
        val length = report[1].toInt() and 0xFF
        if (length > CHUNK_SIZE) {
            fail("Invalid HID fragment length $length", report)
        }
        val more = report[REPORT_SIZE - 1].toInt() and 0xFF
        if (more !in 0..1) {
            fail("Invalid HID continuation marker $more", report, boundaryKnown = false)
        }
        if (discarding) {
            if (more == 0) discarding = false
            return null
        }
        if (more == 1 && length == 0) {
            fail("Empty continuing HID fragment", report)
        }
        if (more == 0 && length == 0 && message.size() == 0) {
            fail("Empty HID message", report)
        }
        if (startedAtMs == null) {
            startedAtMs = nowMs
            startedEpoch = epoch
        }
        if (message.size() + length > maxMessageSize) {
            fail("HID message exceeds $maxMessageSize bytes", report)
        }
        message.write(report, 2, length)
        if (more == 1) return null

        val completed = message.toByteArray()
        val completedEpoch = checkNotNull(startedEpoch)
        reset()
        return CompletedMessage(completed, completedEpoch)
    }

    /** [report]'s payload if it is a single-report message that [isStandalone] accepts. */
    private fun standalone(report: ByteArray): ByteArray? {
        if (report.size != REPORT_SIZE || (report[0].toInt() and 0xFF) != reportId) return null
        val length = report[1].toInt() and 0xFF
        if (length !in 1..CHUNK_SIZE || report[REPORT_SIZE - 1].toInt() != 0) return null
        val payload = report.copyOfRange(2, 2 + length)
        return payload.takeIf(isStandalone)
    }

    /** A positive short USB read has consumed an unknown part of the current HID message. */
    @Synchronized
    fun rejectShortReport(actualSize: Int): Nothing {
        resetPartial()
        discarding = true
        throw FramingException("Expected 64-byte HID report, got $actualSize")
    }

    @Synchronized
    fun reset() {
        resetPartial()
        discarding = false
    }

    private fun resetPartial() {
        message.reset()
        startedAtMs = null
        startedEpoch = null
    }

    private fun fail(
        reason: String,
        report: ByteArray,
        boundaryKnown: Boolean = true,
    ): Nothing {
        resetPartial()
        val more = report.getOrNull(REPORT_SIZE - 1)?.toInt()?.and(0xFF)
        discarding = !boundaryKnown || more != 0
        throw FramingException(reason)
    }

    companion object {
        const val REPORT_SIZE = 64
        const val CHUNK_SIZE = 56

        /** [message] split into reports with [reportId]. */
        fun encode(message: ByteArray, reportId: Int): List<ByteArray> {
            require(message.isNotEmpty()) { "HID message must not be empty" }
            val reports = ArrayList<ByteArray>()
            var offset = 0
            while (offset < message.size) {
                val count = minOf(CHUNK_SIZE, message.size - offset)
                val report = ByteArray(REPORT_SIZE)
                report[0] = reportId.toByte()
                report[1] = count.toByte()
                message.copyInto(report, destinationOffset = 2, startIndex = offset, endIndex = offset + count)
                offset += count
                report[REPORT_SIZE - 1] = if (offset < message.size) 1 else 0
                reports += report
            }
            return reports
        }
    }
}
