package dev.duma.android.hal.service.service

/**
 * Runtime switch of the Android Intent command transport, shared by the classic DashboardActivity and the
 * new Connections screen. The flag lives in `IntentTransport.Companion` and is reached by reflection, as
 * the dashboard always did, so a build without that module simply has no switch ([isIntentEnabled] null).
 */
object TransportControls {
    private const val INTENT_CLASS = "dev.duma.android.hal.transport.intent.IntentTransport"
    const val INTENT_ID = "intent"

    private class Handle(val companion: Any, val getter: java.lang.reflect.Method, val setter: java.lang.reflect.Method)

    private fun handle(): Handle? = try {
        val companion = Class.forName(INTENT_CLASS).getDeclaredField("Companion").get(null)!!
        Handle(
            companion,
            companion.javaClass.getMethod("getIsTransportEnabled"),
            companion.javaClass.getMethod("setIsTransportEnabled", Boolean::class.java),
        )
    } catch (_: Exception) {
        null
    }

    /** Whether the Intent transport accepts commands; null when the transport module is not part of the build. */
    fun isIntentEnabled(): Boolean? = handle()?.let { it.getter.invoke(it.companion) as Boolean }

    /** Switches the Intent transport; throws when that is not possible. */
    fun setIntentEnabled(enabled: Boolean) {
        val h = handle() ?: error("Intent transport is not available")
        h.setter.invoke(h.companion, enabled)
    }
}
