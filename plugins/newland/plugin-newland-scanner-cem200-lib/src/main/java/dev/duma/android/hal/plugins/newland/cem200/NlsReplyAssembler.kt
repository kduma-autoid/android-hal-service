package dev.duma.android.hal.plugins.newland.cem200

/**
 * Sorts the messages of input report 02 into replies and barcodes. A reply comes as three messages, each its own
 * HID message: [NlsProtocol.REPLY_PREFIX], the body, and [NlsProtocol.REPLY_END]. Barcodes use the same report and can
 * look like any of them (a code may start with `#`), so a message is part of a reply only while a command waits for
 * one; a barcode decoded meanwhile arrives between replies, never inside one (FLEX 3).
 */
internal class NlsReplyAssembler {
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
            State.IDLE ->
                if (message.contentEquals(NlsProtocol.REPLY_PREFIX)) {
                    state = State.AWAIT_BODY
                    Result.Partial
                } else Result.Barcode(message)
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

    /** Forgets a reply in progress, after a timeout or a new connection. */
    @Synchronized
    fun reset() {
        state = State.IDLE
        body = null
    }
}
