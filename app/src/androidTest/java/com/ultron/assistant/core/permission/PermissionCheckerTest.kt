package com.ultron.assistant.core.permission

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Test

class PermissionCheckerTest {

    private val checker = PermissionChecker(
        InstrumentationRegistry.getInstrumentation().targetContext
    )

    @Test
    fun unknownPermissionIdFailsClosed() {
        assertFalse(checker.isGrantedById("filesystem.wipe"))
    }

    @Test
    fun knownIdResolves() {
        // Result depends on the test device grant state; the point is that it
        // resolves the enum rather than failing closed on a valid id.
        val resolved = UltronPermission.byId("audio.record")
        assertFalse(resolved == null)
    }
}
