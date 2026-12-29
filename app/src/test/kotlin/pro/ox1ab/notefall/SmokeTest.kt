package pro.ox1ab.notefall

import org.junit.Assert.assertEquals
import org.junit.Test

/** Proves that the JVM test set-up compiles and runs. */
class SmokeTest {
    @Test
    fun applicationId() {
        assertEquals("pro.ox1ab.notefall", BuildConfig.APPLICATION_ID)
    }
}
