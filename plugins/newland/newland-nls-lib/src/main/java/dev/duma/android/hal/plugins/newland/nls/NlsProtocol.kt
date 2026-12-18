package dev.duma.android.hal.plugins.newland.nls

/**
 * Newland's text command protocol, as the CEM200 speaks it over HID (docs/spec/newland-cem200-protocol.md §4).
 *
 * A command is `~ 01 "0000" # TAG SUB value [, SUB value] [; TAG SUB value] ; 03`. Every setting is a three-letter tag and
 * a three-character subtag, such as `E13` `CHK`. The scanner echoes the command with a status byte before each `,` and `;`,
 * and a query's echo carries the value in place of the `*`. Only `#` is ever sent: it lasts until the scanner loses power;
 * `@` would write its flash.
 */
object NlsProtocol {
    val COMMAND_PREFIX = byteArrayOf(0x7E, 0x01, 0x30, 0x30, 0x30, 0x30)
    val REPLY_PREFIX = byteArrayOf(0x02, 0x01, 0x30, 0x30, 0x30, 0x30)
    val REPLY_END = byteArrayOf(0x03)
    private const val TEMPORARY: Byte = 0x23 // '#'
    private const val STORED: Byte = 0x40 // '@'

    /** Longest command one output report carries (report 04: id, length, 62 bytes). */
    const val MAX_COMMAND_SIZE = 62

    enum class Status(val byte: Byte) {
        ACK(0x06), NAK(0x15), ENQ(0x05);

        companion object {
            fun of(byte: Byte): Status? = entries.firstOrNull { it.byte == byte }
        }
    }

    /** A setting: tag such as `E13` and subtag such as `CHK`, both three upper-case letters or digits. */
    data class Key(val tag: String, val sub: String) {
        init {
            require(tag.matches(CODE) && sub.matches(CODE)) { "Invalid setting $tag$sub" }
        }

        override fun toString() = tag + sub

        companion object {
            private val CODE = Regex("[A-Z0-9]{3}")

            /** `E13CHK` as tag `E13` and subtag `CHK`. */
            fun of(name: String): Key {
                require(name.length == 6) { "Invalid setting $name" }
                return Key(name.substring(0, 3), name.substring(3))
            }
        }
    }

    enum class QueryKind(val char: Char) { CURRENT('*'), FACTORY('&'), RANGE('^') }

    sealed interface Command {
        /** The settings' current values, factory values or ranges. */
        data class Query(val keys: List<Key>, val kind: QueryKind = QueryKind.CURRENT) : Command

        /**
         * The values kept in flash, which the scanner returns to at power-up, whatever `#` changed since (NS021: `@KEY*`).
         * Never a write: the only `@` command HAL sends.
         */
        data class StoredQuery(val keys: List<Key>) : Command

        /** Temporary values; whether a value may be written is checked by the caller's table, not here. */
        data class Write(val values: Map<Key, Int>) : Command

        /** Every setting of each tag (`SCN*`): the reply lists them all, which the subtag-by-subtag query cannot. */
        data class TagQuery(val tags: List<String>, val kind: QueryKind = QueryKind.CURRENT) : Command

        /** Product information: model, firmware, decoder, hardware, serial, date. */
        object ProductInfo : Command

        /** A beep of [frequencyHz] (20–20000) for [durationMs] (1–10000) at [volume] (1–20). */
        data class Beep(val frequencyHz: Int, val durationMs: Int, val volume: Int) : Command {
            init {
                require(frequencyHz in 20..20_000 && durationMs in 1..10_000 && volume in 1..20) { "Beep out of range" }
            }
        }
    }

    /**
     * [command] as one or more commands that each fit an output report. Settings of one tag are joined with `,`, of
     * another with `;`. Values are decimal integers; no text from a client ever becomes part of a command.
     */
    fun encode(command: Command): List<ByteArray> {
        val tokens: List<Pair<Key?, String>> = when (command) {
            is Command.ProductInfo -> listOf(null to "QRYSYS")
            is Command.Beep -> listOf(null to "BEEPON${command.frequencyHz}F${command.durationMs}T${command.volume}V")
            is Command.TagQuery -> {
                require(command.tags.isNotEmpty()) { "Nothing to query" }
                command.tags.map { tag ->
                    require(tag.matches(Regex("[A-Z0-9]{3}"))) { "Invalid tag $tag" }
                    null to "$tag${command.kind.char}"
                }
            }
            is Command.Query -> {
                require(command.keys.isNotEmpty()) { "Nothing to query" }
                command.keys.map { it to "${it.sub}${command.kind.char}" }
            }
            is Command.StoredQuery -> {
                require(command.keys.isNotEmpty()) { "Nothing to query" }
                command.keys.map { it to "${it.sub}${QueryKind.CURRENT.char}" }
            }
            is Command.Write -> {
                require(command.values.isNotEmpty()) { "Nothing to write" }
                command.values.map { (key, value) ->
                    require(value >= 0) { "Negative value for $key" }
                    key to "${key.sub}$value"
                }
            }
        }
        val mode = if (command is Command.StoredQuery) STORED else TEMPORARY
        val frames = ArrayList<ByteArray>()
        val body = StringBuilder()
        var lastTag: String? = null
        fun flush() {
            if (body.isNotEmpty()) frames += frame(mode, body.toString())
            body.clear()
            lastTag = null
        }
        for ((key, token) in tokens) {
            val piece = when {
                key == null -> if (body.isEmpty()) token else ";$token"
                key.tag == lastTag -> ",$token"
                body.isEmpty() -> key.tag + token
                else -> ";${key.tag}$token"
            }
            if (body.isNotEmpty() && size(body.length + piece.length) > MAX_COMMAND_SIZE) {
                flush()
                body.append(if (key == null) token else key.tag + token)
            } else {
                body.append(piece)
            }
            lastTag = key?.tag
        }
        flush()
        frames.forEach { check(it.size <= MAX_COMMAND_SIZE) { "Command does not fit an output report" } }
        return frames
    }

    private fun size(bodyLength: Int) = COMMAND_PREFIX.size + 1 + bodyLength + 2

    private fun frame(mode: Byte, body: String): ByteArray =
        COMMAND_PREFIX + mode + body.toByteArray(Charsets.US_ASCII) + byteArrayOf(0x3B, 0x03)

    /** One setting in a reply: [value] is what follows the subtag (a query's answer, or the value written). */
    data class Entry(val tag: String, val sub: String, val value: String, val status: Status) {
        val key: Key? get() = runCatching { Key(tag, sub) }.getOrNull()
    }

    data class Reply(val entries: List<Entry>) {
        val ok: Boolean get() = entries.isNotEmpty() && entries.all { it.status == Status.ACK }

        /** The answer for [key], if the reply has it. */
        operator fun get(key: Key): Entry? = entries.firstOrNull { it.tag == key.tag && it.sub == key.sub }
    }

    /**
     * The reply's body, the message between [REPLY_PREFIX] and [REPLY_END]: `#E13CHK2<ACK>,AD20<ACK>;EA8EXP0<ACK>;`. Null if
     * it is not one, such as a barcode that arrived in its place.
     */
    fun parseBody(body: ByteArray): Reply? {
        if (body.size < 3 || (body[0] != TEMPORARY && body[0] != STORED) || body.last() != 0x3B.toByte()) return null
        val entries = ArrayList<Entry>()
        var tag: String? = null
        var start = 1
        var i = 1
        while (i < body.size) {
            val status = Status.of(body[i])
            val punct = body.getOrNull(i + 1)
            if (status != null && (punct == 0x2C.toByte() || punct == 0x3B.toByte())) {
                val text = String(body, start, i - start, Charsets.ISO_8859_1)
                val entryTag: String
                val rest: String
                if (tag == null) {
                    if (text.length < 3) return null
                    entryTag = text.substring(0, 3)
                    rest = text.substring(3)
                } else {
                    entryTag = tag
                    rest = text
                }
                entries += Entry(entryTag, rest.take(3), rest.drop(3), status)
                tag = if (punct == 0x2C.toByte()) entryTag else null
                i += 2
                start = i
            } else {
                i++
            }
        }
        return if (start == body.size && entries.isNotEmpty()) Reply(entries) else null
    }
}
