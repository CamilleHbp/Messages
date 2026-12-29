package com.anindra.messages

import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class VersionNameTest {
    @Test fun publicVersionHasThreeNumericComponents() {
        assertTrue(BuildConfig.VERSION_NAME.matches(Regex("""[0-9]+\.[0-9]+\.[0-9]+""")))
    }

    @Test fun buildNumberEncodesPublicVersion() {
        val (major, minor, patch) = BuildConfig.VERSION_NAME.split('.').map { it.toLong() }
        assertTrue(minor in 0L..999L && patch in 0L..999L)
        assertEquals(major * 1_000_000L + minor * 1_000L + patch, BuildConfig.VERSION_CODE.toLong())
    }
}
