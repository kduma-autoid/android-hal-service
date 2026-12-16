package dev.duma.android.hal.contract

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class PluginResultsTest {

    @Test
    fun `only the host can signal that ownership changed before dispatch`() {
        val result = CommandResult.Failure("ownership_released", "nested call", CommandResult.ErrorType.UNAVAILABLE).asPluginResult()
        assertEquals(CommandResult.Failure("plugin_error", "plugin returned 'ownership_released': nested call", CommandResult.ErrorType.INTERNAL), result)
        assertSame(result, result.asPluginResult())
    }

    @Test
    fun `an unauthorized code becomes plugin_error and keeps the message`() {
        val r = CommandResult.unauthorized("token expired").asPluginResult()
        assertEquals(
            CommandResult.Failure("plugin_error", "plugin returned 'unauthorized': token expired", CommandResult.ErrorType.INTERNAL),
            r,
        )
    }

    @Test
    fun `the UNAUTHORIZED type alone is enough, whatever the code`() {
        val r = CommandResult.Failure("custom", "m", CommandResult.ErrorType.UNAUTHORIZED).asPluginResult()
        assertEquals(CommandResult.Failure("plugin_error", "plugin returned 'unauthorized': m", CommandResult.ErrorType.INTERNAL), r)
    }

    @Test
    fun `an unauthorized code under another type is remapped too`() {
        val r = CommandResult.Failure("unauthorized", "m", CommandResult.ErrorType.FORBIDDEN).asPluginResult() as CommandResult.Failure
        assertEquals("plugin_error", r.code)
        assertEquals(CommandResult.ErrorType.INTERNAL, r.type)
    }

    @Test
    fun `success and every other failure are returned as they are`() {
        val ok = CommandResult.Success("{}", "p")
        assertSame(ok, ok.asPluginResult())
        for (f in listOf(
            CommandResult.forbidden("f"), CommandResult.timeout("t"), CommandResult.badRequest("b"),
            CommandResult.notFound("n"), CommandResult.internalError("i"), CommandResult.unavailable("u"),
            CommandResult.Failure("plugin_error", "already", CommandResult.ErrorType.INTERNAL),
        )) {
            assertSame(f, f.asPluginResult())
        }
    }

    @Test
    fun `remapping twice does not stack the prefix`() {
        val once = CommandResult.unauthorized("x").asPluginResult()
        assertSame(once, once.asPluginResult())
    }
}
