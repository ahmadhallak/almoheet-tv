package com.almoheet.tv

import com.almoheet.tv.data.SecurityUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityUtilsTest {
    @Test
    fun encryptedStorageValue_roundTrips() {
        val source = "TV-ABCD-1234|subscription-token"
        val encrypted = SecurityUtils.encryptForStorage(source)

        assertTrue(encrypted.startsWith("sec:") || encrypted == source)
        assertEquals(source, SecurityUtils.decryptFromStorage(encrypted))
    }

    @Test
    fun legacyPlaintextStorageValue_remainsReadable() {
        assertEquals("legacy-value", SecurityUtils.decryptFromStorage("legacy-value"))
    }
}
