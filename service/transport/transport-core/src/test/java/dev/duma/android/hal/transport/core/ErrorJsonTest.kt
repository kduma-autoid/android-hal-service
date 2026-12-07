package dev.duma.android.hal.transport.core

import dev.duma.android.hal.contract.CommandResult
import org.junit.Assert.assertEquals
import org.junit.Test

class ErrorJsonTest {
    @Test fun `plain strings are written as they are`() {
        assertEquals("""{"error":"camera_in_use","message":"Another app took the camera"}""",
            CommandResult.Failure("camera_in_use", "Another app took the camera").toErrorJson())
    }

    @Test fun `quotes, backslashes and control characters are escaped`() {
        assertEquals("""{"error":"x","message":"needs the \"overlay\" permission\\ C:\\a\n\t\u0001"}""",
            errorJson("x", "needs the \"overlay\" permission\\ C:\\a\n\t\u0001"))
    }
}
