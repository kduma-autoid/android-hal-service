package dev.duma.android.hal.client.example

import dev.duma.android.hal.client.HalMode

/**
 * The three ways an app can use HAL (plan section 17), mapped to the SDK's [HalMode]:
 *
 * - [REMOTE]: everything goes through HAL Service (needs it installed and a token).
 * - [STANDALONE]: only the plugins embedded in this app, in-process; HAL is never contacted.
 * - [HYBRID]: embedded plugins plus HAL Service, with the SDK choosing per call (offline falls back to local).
 */
enum class DemoMode(val halMode: HalMode) {
    REMOTE(HalMode.REMOTE_ONLY),
    STANDALONE(HalMode.LOCAL_ONLY),
    HYBRID(HalMode.AUTO),
}
