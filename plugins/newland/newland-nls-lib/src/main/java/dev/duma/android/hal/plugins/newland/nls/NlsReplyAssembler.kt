package dev.duma.android.hal.plugins.newland.nls

/**
 * Sorts the messages of input report 02 into replies and barcodes. The CEM200 sends a reply as three messages, each its
 * own HID message: [NlsProtocol.REPLY_PREFIX], the body, and [NlsProtocol.REPLY_END]; the NS021 sends the three joined
 * in one (over continued reports when it is long). Barcodes use the same report and can
 * look like any of them (a code may start with `#`), so a message is part of a reply only while a command waits for
 * one; a barcode decoded meanwhile arrives between replies, never inside one (FLEX 3).
 */
class NlsReplyAssembler {
    sealed interface Result {
        data class Reply(val reply: NlsProtocol.Reply) : Result
        data class Barcode(val bytes: ByteArray) : Result
        /** Part of a reply; more is to come. */
        object Partial : Result
    }

    private enum class State { IDLE, AWAIT_BODY, AWAIT_END }

    private var state = State.IDLE
    private var body: NlsProtocol.Reply? = null

    val inReply: Boolean get() = state != State.IDLE

    /** [message] is one assembled HID message; [awaitingReply] says whether a command waits for its reply. */
    @Synchronized
    fun accept(message: ByteArray, awaitingReply: Boolean): Result {
        if (!awaitingReply && state == State.IDLE) return Result.Barcode(message)
        return when (state) {
            State.IDLE -> when {
                message.contentEquals(NlsProtocol.REPLY_PREFIX) -> {
                    state = State.AWAIT_BODY
                    Result.Partial
                }
                else -> whole(message)?.let { Result.Reply(it) } ?: Result.Barcode(message)
            }
            State.AWAIT_BODY -> {
                val reply = NlsProtocol.parseBody(message)
                if (reply != null) {
                    body = reply
                    state = State.AWAIT_END
                    Result.Partial
                } else Result.Barcode(message)
            }
            State.AWAIT_END ->
                if (message.contentEquals(NlsProtocol.REPLY_END)) {
                    val reply = checkNotNull(body)
                    reset()
                    Result.Reply(reply)
                } else Result.Barcode(message)
        }
    }

    /** A reply sent as one message: prefix, body and end together; null if [message] is not one. */
    private fun whole(message: ByteArray): NlsProtocol.Reply? {
        val prefix = NlsProtocol.REPLY_PREFIX
        val end = NlsProtocol.REPLY_END
        if (message.size <= prefix.size + end.size) return null
        if (!message.copyOfRange(0, prefix.size).contentEquals(prefix)) return null
        if (!message.copyOfRange(message.size - end.size, message.size).contentEquals(end)) return null
        return NlsProtocol.parseBody(message.copyOfRange(prefix.size, message.size - end.size))
    }

    /** Forgets a reply in progress, after a timeout or a new connection. */
    @Synchronized
    fun reset() {
        state = State.IDLE
        body = null
    }
}
