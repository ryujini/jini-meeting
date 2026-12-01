package com.jini.meeting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionMathTest {

    @Test
    fun normalizeStripsV() {
        assertEquals("1.0.2", VersionMath.normalize("v1.0.2"))
        assertEquals("1.0.2", VersionMath.normalize(" V1.0.2 "))
        assertNull(VersionMath.normalize("  "))
        assertNull(VersionMath.normalize(null))
    }

    @Test
    fun numbersAreParsed() {
        assertEquals(listOf(1, 2, 3), VersionMath.numbers("v1.2.3"))
        assertEquals(listOf(2), VersionMath.numbers("2"))
        assertEquals(listOf(1, 0, 0), VersionMath.numbers("1.0.0-beta+7"))
        assertNull(VersionMath.numbers("release"))
    }

    @Test
    fun newerPatchIsDetected() {
        assertTrue(VersionMath.isNewer("v1.0.1", "1.0.0"))
        assertFalse(VersionMath.isNewer("v1.0.0", "1.0.0"))
        assertFalse(VersionMath.isNewer("v1.0.0", "1.0.1"))
    }

    @Test
    fun versionsCompareByNumberNotByString() {
        assertTrue(VersionMath.isNewer("1.10.0", "1.9.9"))
        assertTrue(VersionMath.isNewer("1.2", "1.1.9"))
        assertFalse(VersionMath.isNewer("1.9.9", "1.10.0"))
    }

    @Test
    fun missingPartsCountAsZero() {
        assertFalse(VersionMath.isNewer("1.0", "1.0.0"))
        assertTrue(VersionMath.isNewer("1.0.1", "1.0"))
    }

    @Test
    fun preReleaseIsOlderThanRelease() {
        assertTrue(VersionMath.isNewer("1.0.0", "1.0.0-beta"))
        assertFalse(VersionMath.isNewer("1.0.0-beta", "1.0.0"))
        assertTrue(VersionMath.isPreRelease("1.0.0-rc1"))
        assertFalse(VersionMath.isPreRelease("1.0.0"))
    }

    @Test
    fun garbageNeverClaimsAnUpdate() {
        assertFalse(VersionMath.isNewer(null, "1.0.0"))
        assertFalse(VersionMath.isNewer("", "1.0.0"))
        assertFalse(VersionMath.isNewer("latest", "1.0.0"))
    }
}
