package dev.duma.android.hal.contract

/**
 * Code a plugin-returned pre-dispatch error is remapped to by [asPluginResult]. It is the existing generic code for a
 * failure that originates in a plugin (HTTP 500), not a new one.
 */
const val PLUGIN_ERROR_CODE = "plugin_error"

/**
 * Normalizes a result that crossed from a plugin to a caller.
 *
 * `unauthorized` (code) and `ErrorType.UNAUTHORIZED` (type) are reserved for HAL's own pre-dispatch token check: a
 * client treats them as "the command was rejected before it was handed to a plugin" and may renew its token and
 * run the command once more. A plugin that has already executed and then returns one of them would therefore get a
 * command with a physical effect run twice, and would make clients discard a perfectly valid token. So a plugin's
 * `unauthorized` is turned into a plain `plugin_error` / [CommandResult.ErrorType.INTERNAL] failure that keeps the
 * original message. The embedded host also reserves `ownership_released` for a command it never started:
 * the engine can safely send only such a command to the new provider. A plugin may even propagate that
 * error from a nested call after performing work of its own, so normalize it at every plugin boundary.
 *
 * Apply it to every result that comes out of a plugin, and only to those. HAL's own rejections (token checks in the
 * command handler and the transports) must keep the genuine `unauthorized`.
 */
fun CommandResult.asPluginResult(): CommandResult {
    if (this !is CommandResult.Failure) return this
    val reserved = when {
        code == "ownership_released" -> code
        code == "unauthorized" || type == CommandResult.ErrorType.UNAUTHORIZED -> "unauthorized"
        else -> return this
    }
    return CommandResult.Failure(PLUGIN_ERROR_CODE, "plugin returned '$reserved': $message", CommandResult.ErrorType.INTERNAL)
}
