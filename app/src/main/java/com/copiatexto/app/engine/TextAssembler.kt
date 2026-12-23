package com.copiatexto.app.engine

import com.copiatexto.app.model.OverlapProposal
import com.copiatexto.app.model.TextFormatMode

/**
 * Pure Kotlin text formatter and multi-page overlap detector.
 *
 * Design guarantees from the plan:
 * - Single-line mode replaces line breaks with spaces and preserves hyphens, slashes,
 *   inch symbols, accents, decimal separators, units (60 W), prices (S/ 129.90), and
 *   model codes (BK-8220VO/NG).
 * - Preserve-paragraphs mode keeps paragraph structure and bullet points.
 * - Multi-page overlap proposals match exact full lines (after whitespace normalization)
 *   between the end of page N and the start of page N+1. NEVER deletes text without confirmation.
 * - Zero autocorrection of model codes, prices, or units.
 */
object TextAssembler {

    private val whitespaceRegex = Regex("\\s+")
    private val multipleSpacesRegex = Regex("[ \\t]+")

    /**
     * Formats [rawText] according to [mode] without mutating codes, prices, or punctuation.
     */
    fun format(rawText: String, mode: TextFormatMode): String {
        if (rawText.isBlank()) return ""
        return when (mode) {
            TextFormatMode.SINGLE_LINE -> formatSingleLine(rawText)
            TextFormatMode.PRESERVE_PARAGRAPHS -> formatPreserveParagraphs(rawText)
        }
    }

    /**
     * Replaces line breaks with single spaces while preserving every special character
     * (`-`, `/`, `"`, tildes, decimals, currency symbols).
     */
    fun formatSingleLine(rawText: String): String {
        return rawText
            .replace("\r\n", " ")
            .replace('\n', ' ')
            .replace('\r', ' ')
            .replace(multipleSpacesRegex, " ")
            .trim()
    }

    /**
     * Preserves paragraph breaks, bullet markers, and line indentation structure.
     */
    fun formatPreserveParagraphs(rawText: String): String {
        val normalizedNewlines = rawText.replace("\r\n", "\n").replace('\r', '\n')
        return normalizedNewlines
            .split("\n")
            .map { line -> line.trimEnd() }
            .joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    /**
     * Normalizes internal whitespace purely for line-equality comparison during overlap detection.
     * The original text is never modified by this helper.
     */
    fun normalizeForComparison(line: String): String {
        return line.trim().replace(whitespaceRegex, " ")
    }

    /**
     * Detects exact full-line overlaps between the end of page N and the beginning of page N+1.
     * Returns proposals that must be explicitly confirmed by the user before deduplication.
     */
    fun detectOverlaps(
        pageTexts: List<String>,
        maxOverlapLines: Int = 8
    ): List<OverlapProposal> {
        if (pageTexts.size < 2) return emptyList()
        val proposals = mutableListOf<OverlapProposal>()

        for (i in 0 until pageTexts.lastIndex) {
            val linesA = pageTexts[i]
                .replace("\r\n", "\n")
                .split("\n")
                .filter { it.isNotBlank() }
            val linesB = pageTexts[i + 1]
                .replace("\r\n", "\n")
                .split("\n")
                .filter { it.isNotBlank() }

            if (linesA.isEmpty() || linesB.isEmpty()) continue

            val normA = linesA.map(::normalizeForComparison)
            val normB = linesB.map(::normalizeForComparison)

            val maxCandidate = minOf(maxOverlapLines, normA.size, normB.size)
            var bestK = 0

            for (k in maxCandidate downTo 1) {
                val tailA = normA.subList(normA.size - k, normA.size)
                val headB = normB.subList(0, k)
                if (tailA == headB) {
                    bestK = k
                    break
                }
            }

            if (bestK > 0) {
                proposals.add(
                    OverlapProposal(
                        pageAIndex = i,
                        pageBIndex = i + 1,
                        matchedLines = linesB.subList(0, bestK),
                        accepted = false
                    )
                )
            }
        }

        return proposals
    }

    /**
     * Joins [pageTexts] in order, removing leading overlapped lines from page B **only**
     * for proposals where [OverlapProposal.accepted] is true.
     */
    fun mergePages(
        pageTexts: List<String>,
        proposals: List<OverlapProposal>,
        mode: TextFormatMode = TextFormatMode.PRESERVE_PARAGRAPHS
    ): String {
        if (pageTexts.isEmpty()) return ""
        val acceptedByPageB = proposals
            .filter { it.accepted }
            .associateBy { it.pageBIndex }

        val mergedChunks = mutableListOf<String>()
        for ((index, rawPageText) in pageTexts.withIndex()) {
            if (rawPageText.isBlank()) continue
            val proposal = acceptedByPageB[index]
            val processedPage = if (proposal != null && proposal.matchedLines.isNotEmpty()) {
                dropLeadingLines(rawPageText, proposal.matchedLines.size)
            } else {
                rawPageText
            }
            if (processedPage.isNotBlank()) {
                mergedChunks.add(processedPage.trim())
            }
        }

        val combined = mergedChunks.joinToString("\n\n")
        return format(combined, mode)
    }

    private fun dropLeadingLines(text: String, countToDrop: Int): String {
        val lines = text.replace("\r\n", "\n").split("\n")
        var dropped = 0
        var startIndex = 0
        while (startIndex < lines.size && dropped < countToDrop) {
            if (lines[startIndex].isNotBlank()) {
                dropped++
            }
            startIndex++
        }
        return if (startIndex >= lines.size) "" else lines.subList(startIndex, lines.size).joinToString("\n")
    }
}
