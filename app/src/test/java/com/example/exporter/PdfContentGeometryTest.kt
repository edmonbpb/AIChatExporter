package com.example.exporter

import com.example.domain.exporter.pdfContentColumn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfContentGeometryTest {

    @Test
    fun a4ComputerUsesPrintableWidthWithin780pxCeiling() {
        val column = pdfContentColumn(pageWidth = 595f, margin = 36f, maxContentWidthPx = 780f)
        assertEquals(36f, column.left, 0.01f)
        assertEquals(523f, column.width, 0.01f)
        assertEquals(559f, column.right, 0.01f)
    }

    @Test
    fun wideComputerPageCapsAt780pxConvertedToPointsAndCenters() {
        val column = pdfContentColumn(pageWidth = 1000f, margin = 36f, maxContentWidthPx = 780f)
        val expectedWidth = 780f * 72f / 96f // 585pt
        val expectedLeft = (1000f - expectedWidth) / 2f
        assertEquals(expectedWidth, column.width, 0.01f)
        assertEquals(expectedLeft, column.left, 0.01f)
        assertEquals(expectedLeft + expectedWidth, column.right, 0.01f)
        assertEquals(column.left, 1000f - column.right, 0.01f)
    }

    @Test
    fun phonePageUsesFullPrintableWidthWhenCeilingIsNull() {
        val pageWidth = 390f
        val margin = minOf(36f, pageWidth * 0.045f)
        val column = pdfContentColumn(pageWidth = pageWidth, margin = margin, maxContentWidthPx = null)
        assertEquals(margin, column.left, 0.01f)
        assertEquals(pageWidth - 2f * margin, column.width, 0.01f)
        assertEquals(pageWidth - margin, column.right, 0.01f)
    }

    @Test
    fun tinyPageWidthClampsPrintableWidthToAtLeastOnePoint() {
        val column = pdfContentColumn(pageWidth = 20f, margin = 36f, maxContentWidthPx = 780f)
        assertEquals(1f, column.width, 0.01f)
        assertTrue(column.right > column.left)
        assertEquals(column.left + 1f, column.right, 0.01f)
    }
}
