package dev.duma.android.hal.plugins.sunmi.scanner.ss2222.driver

import dev.duma.android.hal.plugins.common.usbscanner.HidReportAssembler

internal object HidReportCodec {
    const val REPORT_ID = 0x01
    const val REPORT_SIZE = HidReportAssembler.REPORT_SIZE

    fun encode(message: ByteArray): List<ByteArray> = HidReportAssembler.encode(message, REPORT_ID)
}

/**
 * A whole SSI packet from the scanner in one report ends whatever was being assembled: on opening the scanner,
 * the first fragment of a code it had begun to send before can be left over, without the rest. Joined to that,
 * or rejected for its age, the reply to the first command was lost and connecting failed (FLEX 3).
 */
internal fun HidMessageAssembler(
    maxMessageSize: Int = 16 * 1024,
    fragmentDeadlineMs: Long = 1_000,
) = HidReportAssembler(HidReportCodec.REPORT_ID, maxMessageSize, fragmentDeadlineMs) {
    SsiCodec.decodeOrNull(it)?.source == SsiCodec.SOURCE_SCANNER
}
