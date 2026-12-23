package com.copiatexto.app.model

import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin 2D point in original image coordinates so engines remain JVM unit-testable.
 */
data class PointF2D(
    val x: Float,
    val y: Float
)

/**
 * Pure Kotlin axis-aligned rectangle in original image coordinates.
 */
data class Rect2D(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = max(0f, right - left)
    val height: Float get() = max(0f, bottom - top)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun contains(x: Float, y: Float): Boolean =
        x in left..right && y in top..bottom

    fun containsExpanded(x: Float, y: Float, marginX: Float, marginY: Float): Boolean =
        x >= left - marginX && x <= right + marginX && y >= top - marginY && y <= bottom + marginY

    fun intersects(other: Rect2D): Boolean =
        left < other.right && right > other.left && top < other.bottom && bottom > other.top

    fun union(other: Rect2D): Rect2D = Rect2D(
        left = min(left, other.left),
        top = min(top, other.top),
        right = max(right, other.right),
        bottom = max(bottom, other.bottom)
    )

    companion object {
        fun fromPoints(p1: PointF2D, p2: PointF2D): Rect2D = Rect2D(
            left = min(p1.x, p2.x),
            top = min(p1.y, p2.y),
            right = max(p1.x, p2.x),
            bottom = max(p1.y, p2.y)
        )
    }
}

/**
 * Character/symbol-level recognition unit returned by ML Kit v2 when available.
 */
data class OcrSymbol(
    val text: String,
    val bounds: Rect2D,
    val cornerPoints: List<PointF2D> = emptyList(),
    val indexInWord: Int = 0
)

/**
 * Word-level recognition unit mapped to both image geometry and reading-order indices.
 */
data class OcrWord(
    val text: String,
    val bounds: Rect2D,
    val cornerPoints: List<PointF2D> = emptyList(),
    val symbols: List<OcrSymbol> = emptyList(),
    val blockIndex: Int,
    val lineIndex: Int,
    val wordIndexInLine: Int,
    val globalIndex: Int
)

/**
 * Line-level recognition unit.
 */
data class OcrLine(
    val text: String,
    val bounds: Rect2D,
    val cornerPoints: List<PointF2D> = emptyList(),
    val words: List<OcrWord>,
    val blockIndex: Int,
    val lineIndexInBlock: Int,
    val globalLineIndex: Int
) {
    val key: String get() = "$blockIndex:$lineIndexInBlock"
}

/**
 * Block-level recognition unit (paragraph or column group).
 */
data class OcrBlock(
    val text: String,
    val bounds: Rect2D,
    val cornerPoints: List<PointF2D> = emptyList(),
    val lines: List<OcrLine>,
    val blockIndex: Int
)

/**
 * Complete OCR output for a single image in original (post-EXIF, post-rotation) image coordinates.
 */
data class OcrResult(
    val blocks: List<OcrBlock>,
    val allWords: List<OcrWord>,
    val allLines: List<OcrLine>,
    val fullText: String,
    val imageWidth: Int,
    val imageHeight: Int
) {
    val isEmpty: Boolean get() = allWords.isEmpty()

    companion object {
        fun empty(imageWidth: Int = 0, imageHeight: Int = 0): OcrResult = OcrResult(
            blocks = emptyList(),
            allWords = emptyList(),
            allLines = emptyList(),
            fullText = "",
            imageWidth = imageWidth,
            imageHeight = imageHeight
        )
    }
}

/**
 * Active selection span in global word indices with optional character-level offsets.
 */
data class SelectionRange(
    val startWordIndex: Int,
    val endWordIndex: Int,
    val startCharOffset: Int = 0,
    val endCharOffset: Int? = null // null means full end word
) {
    fun normalized(): SelectionRange {
        return if (startWordIndex <= endWordIndex) {
            this
        } else {
            SelectionRange(
                startWordIndex = endWordIndex,
                endWordIndex = startWordIndex,
                startCharOffset = 0,
                endCharOffset = null
            )
        }
    }
}

/**
 * Selection interaction modes inside the photo viewer.
 */
enum class SelectionMode {
    WORD,
    BLOCK,
    LINE,
    AREA
}

/**
 * Output formatting modes when copying or editing text.
 */
enum class TextFormatMode {
    SINGLE_LINE,
    PRESERVE_PARAGRAPHS
}

/**
 * Represents a candidate overlap detected between the end of one page and the start of the next.
 * Never deleted automatically without user confirmation.
 */
data class OverlapProposal(
    val pageAIndex: Int,
    val pageBIndex: Int,
    val matchedLines: List<String>,
    val accepted: Boolean = false
)

/**
 * A highlight slice (one visual segment per selected line run) for rendering over the photo.
 */
data class HighlightSegment(
    val bounds: Rect2D,
    val cornerPoints: List<PointF2D> = emptyList(),
    val lineIndex: Int
)

/**
 * Result of resolving a selection range into text and visual highlight segments.
 */
data class ResolvedSelection(
    val text: String,
    val segments: List<HighlightSegment>,
    val startHandleAnchor: PointF2D?,
    val endHandleAnchor: PointF2D?,
    val boundingRect: Rect2D?
)
