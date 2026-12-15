package com.example.domain.pdf

/**
 * Pure JVM helpers for the on-device PDF tools screen: page range parsing, rotation validation,
 * and output file naming. No Android dependencies so the rules stay unit-testable on the JVM.
 */
internal object PdfToolPlanner {

    private const val MAX_TOKENS = 200
    private const val MAX_NAME_PART = 40

    /**
     * Parses a comma-separated page selection such as "1,3,5-7" against [pageCount].
     * Returns the sorted unique 1-based page numbers, or null when the selection is invalid.
     */
    fun parsePageSelection(input: String, pageCount: Int): List<Int>? {
        if (pageCount <= 0) return null
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null

        val tokens = trimmed.split(',')
        if (tokens.size > MAX_TOKENS) return null

        val pages = sortedSetOf<Int>()
        for (token in tokens) {
            if (token.isEmpty()) return null
            if (token.contains('-')) {
                val parts = token.split('-')
                if (parts.size != 2) return null
                val start = parts[0].toIntOrNull() ?: return null
                val end = parts[1].toIntOrNull() ?: return null
                if (start < 1 || end < start || end > pageCount) return null
                pages.addAll(start..end)
            } else {
                val page = token.toIntOrNull() ?: return null
                if (page !in 1..pageCount) return null
                pages.add(page)
            }
        }
        if (pages.isEmpty()) return null
        return pages.toList()
    }

    /** Returns the rotation in degrees when [input] is exactly 90, 180 or 270; otherwise null. */
    fun rotateDegreesOrNull(input: String): Int? {
        return when (input.trim()) {
            "90" -> 90
            "180" -> 180
            "270" -> 270
            else -> null
        }
    }

    /** Builds a safe "<base>_<suffix>.pdf" output file name from a display name and a suffix. */
    fun outputFileName(base: String, suffix: String): String {
        val trimmed = base.trim()
        // Keep only the final path segment so "../a b" does not lose its letters to an extension cut.
        val nameOnly = trimmed.substringAfterLast('/').substringAfterLast('\\')
        val stem = nameOnly.substringBeforeLast('.')
        val cleanBase = sanitize(stem).ifEmpty { "document" }
        val cleanSuffix = sanitize(suffix).ifEmpty { "output" }
        return "${cleanBase}_${cleanSuffix}.pdf"
    }

    private fun sanitize(value: String): String =
        value.replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_', '-').take(MAX_NAME_PART)
}
