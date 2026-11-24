package com.example.domain.exporter

internal data class PdfContentColumn(
    val left: Float,
    val width: Float,
    val right: Float
)

internal fun pdfContentColumn(
    pageWidth: Float,
    margin: Float,
    maxContentWidthPx: Float? = 780f
): PdfContentColumn {
    val printableWidth = (pageWidth - 2f * margin).coerceAtLeast(1f)
    val ceiling = maxContentWidthPx?.let { it * 72f / 96f } ?: Float.MAX_VALUE
    val width = minOf(ceiling, printableWidth)
    val left = (pageWidth - width) / 2f
    val right = left + width
    return PdfContentColumn(left = left, width = width, right = right)
}
