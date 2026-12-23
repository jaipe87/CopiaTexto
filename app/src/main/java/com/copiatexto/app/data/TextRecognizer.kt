package com.copiatexto.app.data

import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import com.copiatexto.app.engine.TextAssembler
import com.copiatexto.app.model.OcrBlock
import com.copiatexto.app.model.OcrLine
import com.copiatexto.app.model.OcrResult
import com.copiatexto.app.model.OcrSymbol
import com.copiatexto.app.model.OcrWord
import com.copiatexto.app.model.PointF2D
import com.copiatexto.app.model.Rect2D
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Local OCR wrapper around ML Kit Text Recognition v2 (bundled Latin model).
 * - Works offline (airplane mode) from first launch with zero downloads.
 * - For very tall screenshots (aspect ratio > 2.8), processes overlapping vertical strips
 *   and maps coordinates back into original image space.
 * - Respects coroutine cancellation so rapid photo switching ignores stale results.
 */
class TextRecognizer {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun recognize(bitmap: Bitmap): OcrResult = withContext(Dispatchers.Default) {
        coroutineContext.ensureActive()
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) {
            return@withContext OcrResult.empty(width, height)
        }

        val isVeryTall = height > width * 2.8f && height > 2400
        if (!isVeryTall) {
            val visionText = runSingleRecognition(bitmap)
            coroutineContext.ensureActive()
            return@withContext convertMlKitResult(visionText, width, height, offsetY = 0f)
        }

        // Overlapping vertical strip tiling for long scrolling screenshots
        val stripHeight = min(height, (width * 1.8f).toInt().coerceAtLeast(1600))
        val overlap = (stripHeight * 0.14f).toInt().coerceAtLeast(180)
        val step = max(200, stripHeight - overlap)

        val collectedBlocks = mutableListOf<OcrBlock>()
        var y = 0
        while (y < height) {
            coroutineContext.ensureActive()
            val h = min(stripHeight, height - y)
            val strip = Bitmap.createBitmap(bitmap, 0, y, width, h)
            try {
                val visionText = runSingleRecognition(strip)
                val stripResult = convertMlKitResult(visionText, width, height, offsetY = y.toFloat())
                collectedBlocks.addAll(stripResult.blocks)
            } finally {
                if (strip !== bitmap) {
                    strip.recycle()
                }
            }
            if (y + h >= height) break
            y += step
        }

        return@withContext mergeStripBlocks(collectedBlocks, width, height)
    }

    fun close() {
        recognizer.close()
    }

    private suspend fun runSingleRecognition(bitmap: Bitmap): Text {
        val image = InputImage.fromBitmap(bitmap, 0)
        return recognizer.process(image).await()
    }

    private fun convertMlKitResult(
        visionText: Text,
        imageWidth: Int,
        imageHeight: Int,
        offsetY: Float
    ): OcrResult {
        val blocks = mutableListOf<OcrBlock>()
        val allLines = mutableListOf<OcrLine>()
        val allWords = mutableListOf<OcrWord>()

        var globalWordIdx = 0
        var globalLineIdx = 0

        for ((blockIdx, mlBlock) in visionText.textBlocks.withIndex()) {
            val blockLines = mutableListOf<OcrLine>()

            for ((lineIdxInBlock, mlLine) in mlBlock.lines.withIndex()) {
                val lineWords = mutableListOf<OcrWord>()

                for ((wordIdxInLine, mlElement) in mlLine.elements.withIndex()) {
                    val symbols = mlElement.symbols.mapIndexed { symIdx, mlSym ->
                        OcrSymbol(
                            text = mlSym.text,
                            bounds = mlSym.boundingBox.toRect2D(offsetY),
                            cornerPoints = mlSym.cornerPoints.toPointList(offsetY),
                            indexInWord = symIdx
                        )
                    }

                    val word = OcrWord(
                        text = mlElement.text,
                        bounds = mlElement.boundingBox.toRect2D(offsetY),
                        cornerPoints = mlElement.cornerPoints.toPointList(offsetY),
                        symbols = symbols,
                        blockIndex = blockIdx,
                        lineIndex = globalLineIdx,
                        wordIndexInLine = wordIdxInLine,
                        globalIndex = globalWordIdx
                    )
                    lineWords.add(word)
                    allWords.add(word)
                    globalWordIdx++
                }

                if (lineWords.isNotEmpty()) {
                    val line = OcrLine(
                        text = mlLine.text,
                        bounds = mlLine.boundingBox.toRect2D(offsetY),
                        cornerPoints = mlLine.cornerPoints.toPointList(offsetY),
                        words = lineWords,
                        blockIndex = blockIdx,
                        lineIndexInBlock = lineIdxInBlock,
                        globalLineIndex = globalLineIdx
                    )
                    blockLines.add(line)
                    allLines.add(line)
                    globalLineIdx++
                }
            }

            if (blockLines.isNotEmpty()) {
                blocks.add(
                    OcrBlock(
                        text = blockLines.joinToString("\n") { it.text },
                        bounds = mlBlock.boundingBox.toRect2D(offsetY),
                        cornerPoints = mlBlock.cornerPoints.toPointList(offsetY),
                        lines = blockLines,
                        blockIndex = blockIdx
                    )
                )
            }
        }

        val fullText = blocks.joinToString("\n\n") { it.text }
        return OcrResult(
            blocks = blocks,
            allWords = allWords,
            allLines = allLines,
            fullText = fullText,
            imageWidth = imageWidth,
            imageHeight = imageHeight
        )
    }

    /**
     * Re-indexes tiled strip results and deduplicates lines appearing inside strip overlap zones.
     */
    private fun mergeStripBlocks(
        rawBlocks: List<OcrBlock>,
        imageWidth: Int,
        imageHeight: Int
    ): OcrResult {
        val seenLines = mutableListOf<OcrLine>()
        val finalBlocks = mutableListOf<OcrBlock>()
        val finalLines = mutableListOf<OcrLine>()
        val finalWords = mutableListOf<OcrWord>()

        var nextBlockIdx = 0
        var nextLineIdx = 0
        var nextWordIdx = 0

        for (rawBlock in rawBlocks.sortedBy { it.bounds.top }) {
            val keptLines = mutableListOf<OcrLine>()
            var blockBounds: Rect2D? = null

            for (rawLine in rawBlock.lines) {
                val normText = TextAssembler.normalizeForComparison(rawLine.text)
                val isDuplicate = seenLines.any { existing ->
                    TextAssembler.normalizeForComparison(existing.text) == normText &&
                        abs(existing.bounds.centerY - rawLine.bounds.centerY) < max(existing.bounds.height, rawLine.bounds.height) * 0.7f
                }
                if (isDuplicate) continue

                val reindexedWords = rawLine.words.mapIndexed { wIdx, word ->
                    word.copy(
                        blockIndex = nextBlockIdx,
                        lineIndex = nextLineIdx,
                        wordIndexInLine = wIdx,
                        globalIndex = nextWordIdx++
                    )
                }
                val reindexedLine = rawLine.copy(
                    words = reindexedWords,
                    blockIndex = nextBlockIdx,
                    lineIndexInBlock = keptLines.size,
                    globalLineIndex = nextLineIdx++
                )
                seenLines.add(reindexedLine)
                keptLines.add(reindexedLine)
                finalLines.add(reindexedLine)
                finalWords.addAll(reindexedWords)
                blockBounds = blockBounds?.union(reindexedLine.bounds) ?: reindexedLine.bounds
            }

            if (keptLines.isNotEmpty() && blockBounds != null) {
                finalBlocks.add(
                    OcrBlock(
                        text = keptLines.joinToString("\n") { it.text },
                        bounds = blockBounds,
                        cornerPoints = emptyList(),
                        lines = keptLines,
                        blockIndex = nextBlockIdx++
                    )
                )
            }
        }

        return OcrResult(
            blocks = finalBlocks,
            allWords = finalWords,
            allLines = finalLines,
            fullText = finalBlocks.joinToString("\n\n") { it.text },
            imageWidth = imageWidth,
            imageHeight = imageHeight
        )
    }

    private fun Rect?.toRect2D(offsetY: Float): Rect2D {
        if (this == null) return Rect2D(0f, offsetY, 0f, offsetY)
        return Rect2D(
            left = left.toFloat(),
            top = top.toFloat() + offsetY,
            right = right.toFloat(),
            bottom = bottom.toFloat() + offsetY
        )
    }

    private fun Array<Point>?.toPointList(offsetY: Float): List<PointF2D> {
        if (this == null) return emptyList()
        return map { PointF2D(it.x.toFloat(), it.y.toFloat() + offsetY) }
    }
}
