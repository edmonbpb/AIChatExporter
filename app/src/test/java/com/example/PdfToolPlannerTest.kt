package com.example

import com.example.domain.pdf.PdfToolPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfToolPlannerTest {

    @Test
    fun parsePageSelectionAcceptsListsAndRanges() {
        assertEquals(listOf(1, 3, 5, 6, 7), PdfToolPlanner.parsePageSelection("1,3,5-7", 8))
        assertEquals(listOf(1, 3, 4, 5), PdfToolPlanner.parsePageSelection("3-5,1,3", 5))
        assertEquals(listOf(8), PdfToolPlanner.parsePageSelection("8", 8))
    }

    @Test
    fun parsePageSelectionRejectsInvalidInput() {
        assertNull(PdfToolPlanner.parsePageSelection("", 8))
        assertNull(PdfToolPlanner.parsePageSelection("   ", 8))
        assertNull(PdfToolPlanner.parsePageSelection("1", 0))
        assertNull(PdfToolPlanner.parsePageSelection("0", 8))
        assertNull(PdfToolPlanner.parsePageSelection("1-9", 8))
        assertNull(PdfToolPlanner.parsePageSelection("5-3", 8))
        assertNull(PdfToolPlanner.parsePageSelection("a", 8))
        assertNull(PdfToolPlanner.parsePageSelection("1,,2", 8))
        assertNull(PdfToolPlanner.parsePageSelection("-1", 8))
        assertNull(PdfToolPlanner.parsePageSelection("1-", 8))
        assertNull(PdfToolPlanner.parsePageSelection("1-2-3", 8))
    }

    @Test
    fun rotateDegreesAcceptsOnlyQuarterTurns() {
        assertEquals(90, PdfToolPlanner.rotateDegreesOrNull("90"))
        assertEquals(180, PdfToolPlanner.rotateDegreesOrNull(" 180 "))
        assertEquals(270, PdfToolPlanner.rotateDegreesOrNull("270"))
        assertNull(PdfToolPlanner.rotateDegreesOrNull("0"))
        assertNull(PdfToolPlanner.rotateDegreesOrNull("45"))
        assertNull(PdfToolPlanner.rotateDegreesOrNull(""))
        assertNull(PdfToolPlanner.rotateDegreesOrNull("abc"))
    }

    @Test
    fun outputFileNameSanitizesBaseAndSuffix() {
        assertEquals("My_File_v2_merged.pdf", PdfToolPlanner.outputFileName("My File.v2.pdf", "merged"))
        assertEquals("document_merged.pdf", PdfToolPlanner.outputFileName("", "merged"))
        assertEquals("a_b_x.pdf", PdfToolPlanner.outputFileName("../a b", "x"))
        assertEquals("Report_output.pdf", PdfToolPlanner.outputFileName("Report", "  "))
    }

    @Test
    fun outputFileNameTruncatesLongBase() {
        val result = PdfToolPlanner.outputFileName("a".repeat(60), "x")
        val basePart = result.substringBefore("_")
        assertTrue("base part was ${basePart.length}", basePart.length <= 40)
    }
}
