package com.example.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun isNewerVersionReturnsTrueForPatchBump() {
        assertTrue(UpdateChecker.isNewerVersion("1.0.10", "1.0.9"))
    }

    @Test
    fun isNewerVersionReturnsFalseForEqualVersions() {
        assertFalse(UpdateChecker.isNewerVersion("1.0.8", "1.0.8"))
    }

    @Test
    fun isNewerVersionIgnoresLeadingV() {
        assertTrue(UpdateChecker.isNewerVersion("v1.0.9", "1.0.8"))
        assertFalse(UpdateChecker.isNewerVersion("v1.0.8", "1.0.8"))
    }

    @Test
    fun isNewerVersionComparesNumericallyNotLexically() {
        assertFalse(UpdateChecker.isNewerVersion("1.0.9", "1.0.10"))
        assertTrue(UpdateChecker.isNewerVersion("1.0.10", "1.0.9"))
    }

    @Test
    fun isNewerVersionReturnsTrueForMajorBump() {
        assertTrue(UpdateChecker.isNewerVersion("2.0.0", "1.9.9"))
    }

    @Test
    fun isNewerVersionHandlesShorterVersions() {
        assertTrue(UpdateChecker.isNewerVersion("1.1", "1.0.9"))
        assertFalse(UpdateChecker.isNewerVersion("1.0", "1.0.0"))
    }

    @Test
    fun isNewerVersionIgnoresNonNumericParts() {
        assertTrue(UpdateChecker.isNewerVersion("1.0.9-beta", "1.0.8"))
        assertEquals(listOf(1, 0), UpdateChecker.normalizeVersion("1.0.x"))
    }

    @Test
    fun firstNewsLineReturnsFirstNonEmptyLine() {
        assertEquals(
            "v1.0.8",
            UpdateChecker.firstNewsLine("v1.0.8\n\n- أول سطر\n- ثاني سطر")
        )
        assertEquals("", UpdateChecker.firstNewsLine(null))
        assertEquals("", UpdateChecker.firstNewsLine("  \n  "))
    }
}
