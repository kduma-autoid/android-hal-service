package dev.duma.android.hal.plugins.newland.nls

/** The command channel of an open Newland scanner; faked in tests. */
interface NlsLink {
    /** One command in output report 04. */
    suspend fun send(command: ByteArray)

    suspend fun close()
}
