package dev.duma.android.hal.client.aidl

/**
 * Delay before reconnect attempt number [attempt] (0-based: 0 is the first retry after a lost connection).
 * Injectable so tests can use a tiny or recorded schedule; production uses [exponential].
 */
fun interface ReconnectSchedule {
    fun delayMs(attempt: Int): Long

    companion object {
        /**
         * `initialMs`, `2*initialMs`, `4*initialMs`, ... capped at [maxMs]. Deterministic on purpose (no jitter):
         * the number of clients behind one HAL Service is small and a predictable schedule is testable.
         */
        @JvmStatic
        @JvmOverloads
        fun exponential(maxMs: Long, initialMs: Long = 500): ReconnectSchedule = ReconnectSchedule { attempt ->
            var d = initialMs.coerceAtLeast(1)
            var i = 0
            while (i < attempt && d < maxMs) {
                d = d.coerceAtMost(Long.MAX_VALUE / 2) * 2
                i++
            }
            d.coerceAtMost(maxMs.coerceAtLeast(1))
        }
    }
}
