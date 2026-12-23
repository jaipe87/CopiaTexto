package com.copiatexto.app.engine

import com.copiatexto.app.model.HighlightSegment
import com.copiatexto.app.model.OcrBlock
import com.copiatexto.app.model.OcrLine
import com.copiatexto.app.model.OcrResult
import com.copiatexto.app.model.OcrWord
import com.copiatexto.app.model.PointF2D
import com.copiatexto.app.model.Rect2D
import com.copiatexto.app.model.ResolvedSelection
import com.copiatexto.app.model.SelectionRange
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin engine that maps touch points in original image coordinates to OCR words,
 * symbols, lines, and blocks.
 *
 * Key design rule from the plan:
 * - Never jump to another column or far-away text when the user touches empty space.
 * - Determine block first, then line within block, then word/symbol.
 * - Preserve exact character positions when symbol bounds are available.
 */
object TextSelectionEngine {

    /**
     * Finds the word directly under or very close to [point] in original image coordinates.
     * Returns null if there is no text reasonably close to avoid jumping across columns.
     */
    fun findWordAt(
        ocr: OcrResult,
        point: PointF2D,
        maxTolerancePx: Float = 28f
    ): OcrWord? {
        if (ocr.isEmpty) return null

        // 1. Exact polygon or bounding box hit on any word
        for (word in ocr.allWords) {
            if (isPointInWord(word, point, margin = 0f)) {
                return word
            }
        }

        // 2. Block-first search to prevent jumping into a neighboring column on receipts/tables
        val containingBlock = ocr.blocks.firstOrNull { block ->
            block.bounds.containsExpanded(point.x, point.y, maxTolerancePx, maxTolerancePx)
        }
        val candidateLines: List<OcrLine> = containingBlock?.lines ?: ocr.allLines

        // Find the closest line vertically within tolerance
        val closestLine = candidateLines
            .filter { line ->
                line.bounds.containsExpanded(point.x, point.y, maxTolerancePx, maxTolerancePx)
            }
            .minByOrNull { line -> distanceToRect(point, line.bounds) }
            ?: return null

        return closestLine.words
            .filter { word -> distanceToRect(point, word.bounds) <= maxTolerancePx }
            .minByOrNull { word -> distanceToRect(point, word.bounds) }
    }

    /**
     * Finds the best word for a dragging handle. Unlike [findWordAt], when a user is already
     * dragging inside a block, we prefer staying within the same block/column unless the finger
     * deliberately moves into another block.
     */
    fun findHandleTarget(
        ocr: OcrResult,
        point: PointF2D,
        preferredBlockIndex: Int?,
        maxColumnJumpTolerancePx: Float = 36f
    ): Pair<OcrWord, Int>? {
        if (ocr.isEmpty) return null

        // Exact hit always wins (user deliberately moved onto a word)
        val exactWord = ocr.allWords.firstOrNull { isPointInWord(it, point, margin = 4f) }
        if (exactWord != null) {
            val charIdx = findCharIndexInWord(exactWord, point)
            return exactWord to charIdx
        }

        // Prefer lines inside the anchor block to avoid dragging vertically into price columns
        val preferredBlock = preferredBlockIndex?.let { idx -> ocr.blocks.getOrNull(idx) }
        if (preferredBlock != null) {
            val blockLine = preferredBlock.lines
                .filter { abs(point.y - it.bounds.centerY) <= max(it.bounds.height * 1.4f, 40f) }
                .minByOrNull { abs(point.y - it.bounds.centerY) }

            if (blockLine != null && point.x >= preferredBlock.bounds.left - 80f &&
                point.x <= preferredBlock.bounds.right + 80f
            ) {
                val word = blockLine.words.minByOrNull { distanceToRectX(point.x, it.bounds) }
                if (word != null) {
                    val charIdx = findCharIndexInWord(word, point)
                    return word to charIdx
                }
            }
        }

        // Fallback to any word within tight tolerance
        val fallback = findWordAt(ocr, point, maxTolerancePx = maxColumnJumpTolerancePx)
            ?: return null
        return fallback to findCharIndexInWord(fallback, point)
    }

    /**
     * Resolves a character boundary index (0..word.text.length) for fine code selection
     * when symbol coordinates are available, falling back to whole-word bounds.
     */
    fun findCharIndexInWord(word: OcrWord, point: PointF2D): Int {
        if (word.symbols.isNotEmpty()) {
            for ((idx, sym) in word.symbols.withIndex()) {
                if (point.x <= sym.bounds.centerX) {
                    return idx
                }
            }
            return word.text.length
        }
        // Fallback: split at word center
        return if (point.x <= word.bounds.centerX) 0 else word.text.length
    }

    /**
     * Finds the block directly under [point] for "Ver texto -> Bloque" mode.
     */
    fun findBlockAt(ocr: OcrResult, point: PointF2D, margin: Float = 8f): OcrBlock? {
        return ocr.blocks.firstOrNull { block ->
            if (block.cornerPoints.size >= 4) {
                pointInPolygon(point, block.cornerPoints) ||
                    block.bounds.containsExpanded(point.x, point.y, margin, margin)
            } else {
                block.bounds.containsExpanded(point.x, point.y, margin, margin)
            }
        }
    }

    /**
     * Finds the line directly under [point] for "Ver texto -> Línea" mode.
     */
    fun findLineAt(ocr: OcrResult, point: PointF2D, margin: Float = 10f): OcrLine? {
        return ocr.allLines
            .filter { line -> line.bounds.containsExpanded(point.x, point.y, margin, margin) }
            .minByOrNull { line -> distanceToRect(point, line.bounds) }
    }

    /**
     * Finds all lines intersecting an arbitrary lasso rectangle for "Ver texto -> Área" mode.
     */
    fun findLinesInArea(ocr: OcrResult, area: Rect2D): List<OcrLine> {
        return ocr.allLines.filter { line -> line.bounds.intersects(area) }
    }

    /**
     * Finds all words whose center or significant area lies within [area].
     */
    fun findWordsInArea(ocr: OcrResult, area: Rect2D): List<OcrWord> {
        return ocr.allWords.filter { word ->
            area.contains(word.bounds.centerX, word.bounds.centerY) || word.bounds.intersects(area)
        }
    }

    /**
     * Resolves a [SelectionRange] into formatted text (preserving line breaks between OCR lines)
     * plus separate highlight segments per line run and exact anchor points for start/end handles.
     */
    fun resolveSelection(ocr: OcrResult, range: SelectionRange): ResolvedSelection {
        if (ocr.isEmpty) {
            return ResolvedSelection("", emptyList(), null, null, null)
        }
        val norm = range.normalized()
        val maxIdx = ocr.allWords.lastIndex
        val startIdx = norm.startWordIndex.coerceIn(0, maxIdx)
        val endIdx = norm.endWordIndex.coerceIn(startIdx, maxIdx)

        val selectedWords = ocr.allWords.subList(startIdx, endIdx + 1)
        if (selectedWords.isEmpty()) {
            return ResolvedSelection("", emptyList(), null, null, null)
        }

        // Build text preserving paragraph breaks between blocks and line breaks between lines
        val textBuilder = StringBuilder()
        val segments = mutableListOf<HighlightSegment>()

        val wordsByLine = selectedWords.groupBy { it.blockIndex to it.lineIndex }
        var previousBlockIndex: Int? = null
        var overallRect: Rect2D? = null

        for ((key, wordsInLine) in wordsByLine) {
            val blockIdx = key.first
            if (previousBlockIndex != null) {
                if (blockIdx != previousBlockIndex) {
                    textBuilder.append("\n\n")
                } else {
                    textBuilder.append("\n")
                }
            }
            previousBlockIndex = blockIdx

            val lineWords = wordsInLine.sortedBy { it.wordIndexInLine }
            val lineTextParts = mutableListOf<String>()
            var lineRect: Rect2D? = null

            for (word in lineWords) {
                val isFirstSelected = word.globalIndex == startIdx
                val isLastSelected = word.globalIndex == endIdx

                val charStart = if (isFirstSelected) {
                    norm.startCharOffset.coerceIn(0, word.text.length)
                } else {
                    0
                }
                val charEnd = if (isLastSelected && norm.endCharOffset != null) {
                    norm.endCharOffset.coerceIn(charStart, word.text.length)
                } else {
                    word.text.length
                }

                val slice = word.text.substring(charStart, charEnd)
                if (slice.isNotEmpty()) {
                    lineTextParts.add(slice)
                }

                val wordRect = computeWordSliceRect(word, charStart, charEnd)
                lineRect = lineRect?.union(wordRect) ?: wordRect
                overallRect = overallRect?.union(wordRect) ?: wordRect
            }

            textBuilder.append(lineTextParts.joinToString(" "))
            if (lineRect != null) {
                val cornerPoints = if (lineWords.size == 1 && lineWords.first().cornerPoints.size >= 4) {
                    lineWords.first().cornerPoints
                } else {
                    emptyList()
                }
                segments.add(
                    HighlightSegment(
                        bounds = lineRect,
                        cornerPoints = cornerPoints,
                        lineIndex = lineWords.first().lineIndex
                    )
                )
            }
        }

        val firstSeg = segments.firstOrNull()
        val lastSeg = segments.lastOrNull()
        val startAnchor = firstSeg?.let { PointF2D(it.bounds.left, it.bounds.bottom) }
        val endAnchor = lastSeg?.let { PointF2D(it.bounds.right, it.bounds.bottom) }

        return ResolvedSelection(
            text = textBuilder.toString(),
            segments = segments,
            startHandleAnchor = startAnchor,
            endHandleAnchor = endAnchor,
            boundingRect = overallRect
        )
    }

    /**
     * Resolves a set of selected block indices and line keys into ordered text.
     * Deduplicates lines that are already included via a selected block.
     */
    fun resolveMultiSelection(
        ocr: OcrResult,
        selectedBlockIndices: Set<Int>,
        selectedLineKeys: Set<String>,
        customBlockOrder: List<Int>? = null
    ): String {
        val orderedBlockIndices = customBlockOrder
            ?.filter { it in ocr.blocks.indices }
            ?: ocr.blocks.indices.toList()

        val paragraphChunks = mutableListOf<String>()

        for (blockIdx in orderedBlockIndices) {
            val block = ocr.blocks[blockIdx]
            if (blockIdx in selectedBlockIndices) {
                paragraphChunks.add(block.lines.joinToString("\n") { it.text })
            } else {
                val pickedLines = block.lines.filter { it.key in selectedLineKeys }
                if (pickedLines.isNotEmpty()) {
                    paragraphChunks.add(pickedLines.joinToString("\n") { it.text })
                }
            }
        }

        return paragraphChunks.joinToString("\n\n")
    }

    /**
     * Selects the full word range covering every word in [ocr].
     */
    fun selectAll(ocr: OcrResult): SelectionRange? {
        if (ocr.isEmpty) return null
        return SelectionRange(startWordIndex = 0, endWordIndex = ocr.allWords.lastIndex)
    }

    private fun computeWordSliceRect(word: OcrWord, charStart: Int, charEnd: Int): Rect2D {
        if (charStart == 0 && charEnd == word.text.length) return word.bounds
        if (word.symbols.size == word.text.length && charStart < charEnd) {
            val firstSym = word.symbols[charStart].bounds
            val lastSym = word.symbols[charEnd - 1].bounds
            return firstSym.union(lastSym)
        }
        if (word.text.isEmpty()) return word.bounds
        val leftFrac = charStart.toFloat() / word.text.length.toFloat()
        val rightFrac = charEnd.toFloat() / word.text.length.toFloat()
        return Rect2D(
            left = word.bounds.left + word.bounds.width * leftFrac,
            top = word.bounds.top,
            right = word.bounds.left + word.bounds.width * rightFrac,
            bottom = word.bounds.bottom
        )
    }

    private fun isPointInWord(word: OcrWord, point: PointF2D, margin: Float): Boolean {
        if (margin == 0f && word.cornerPoints.size >= 4 && pointInPolygon(point, word.cornerPoints)) {
            return true
        }
        return word.bounds.containsExpanded(point.x, point.y, margin, margin)
    }

    /**
     * Ray-casting point-in-polygon check for rotated/skewed text boxes.
     */
    fun pointInPolygon(point: PointF2D, polygon: List<PointF2D>): Boolean {
        if (polygon.size < 3) return false
        var inside = false
        var j = polygon.lastIndex
        for (i in polygon.indices) {
            val xi = polygon[i].x
            val yi = polygon[i].y
            val xj = polygon[j].x
            val yj = polygon[j].y
            val intersect = ((yi > point.y) != (yj > point.y)) &&
                (point.x < (xj - xi) * (point.y - yi) / ((yj - yi).takeIf { abs(it) > 1e-6f } ?: 1e-6f) + xi)
            if (intersect) inside = !inside
            j = i
        }
        return inside
    }

    private fun distanceToRect(point: PointF2D, rect: Rect2D): Float {
        val dx = when {
            point.x < rect.left -> rect.left - point.x
            point.x > rect.right -> point.x - rect.right
            else -> 0f
        }
        val dy = when {
            point.y < rect.top -> rect.top - point.y
            point.y > rect.bottom -> point.y - rect.bottom
            else -> 0f
        }
        return hypot(dx, dy)
    }

    private fun distanceToRectX(x: Float, rect: Rect2D): Float = when {
        x < rect.left -> rect.left - x
        x > rect.right -> x - rect.right
        else -> 0f
    }
}
