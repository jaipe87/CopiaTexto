package com.copiatexto.app.engine

import com.copiatexto.app.model.OcrBlock
import com.copiatexto.app.model.OcrLine
import com.copiatexto.app.model.OcrResult
import com.copiatexto.app.model.OcrSymbol
import com.copiatexto.app.model.OcrWord
import com.copiatexto.app.model.PointF2D
import com.copiatexto.app.model.Rect2D
import com.copiatexto.app.model.SelectionRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSelectionEngineTest {

    private fun buildTwoColumnReceiptOcr(): OcrResult {
        // Block 0: Description column (left)
        val w0 = OcrWord("Ventilador", Rect2D(20f, 100f, 140f, 130f), blockIndex = 0, lineIndex = 0, wordIndexInLine = 0, globalIndex = 0)
        val w1 = OcrWord("orbital", Rect2D(150f, 100f, 230f, 130f), blockIndex = 0, lineIndex = 0, wordIndexInLine = 1, globalIndex = 1)
        val modelSymbols = "BK-8220VO/NG".mapIndexed { idx, ch ->
            val left = 20f + idx * 14f
            OcrSymbol(ch.toString(), Rect2D(left, 145f, left + 14f, 175f), indexInWord = idx)
        }
        val w2 = OcrWord("BK-8220VO/NG", Rect2D(20f, 145f, 188f, 175f), symbols = modelSymbols, blockIndex = 0, lineIndex = 1, wordIndexInLine = 0, globalIndex = 2)

        val l0 = OcrLine("Ventilador orbital", Rect2D(20f, 100f, 230f, 130f), words = listOf(w0, w1), blockIndex = 0, lineIndexInBlock = 0, globalLineIndex = 0)
        val l1 = OcrLine("BK-8220VO/NG", Rect2D(20f, 145f, 188f, 175f), words = listOf(w2), blockIndex = 0, lineIndexInBlock = 1, globalLineIndex = 1)
        val b0 = OcrBlock("Ventilador orbital\nBK-8220VO/NG", Rect2D(20f, 100f, 230f, 175f), lines = listOf(l0, l1), blockIndex = 0)

        // Block 1: Price column (right)
        val w3 = OcrWord("S/", Rect2D(460f, 100f, 490f, 130f), blockIndex = 1, lineIndex = 2, wordIndexInLine = 0, globalIndex = 3)
        val w4 = OcrWord("129.90", Rect2D(500f, 100f, 590f, 130f), blockIndex = 1, lineIndex = 2, wordIndexInLine = 1, globalIndex = 4)
        val l2 = OcrLine("S/ 129.90", Rect2D(460f, 100f, 590f, 130f), words = listOf(w3, w4), blockIndex = 1, lineIndexInBlock = 0, globalLineIndex = 2)
        val b1 = OcrBlock("S/ 129.90", Rect2D(460f, 100f, 590f, 130f), lines = listOf(l2), blockIndex = 1)

        return OcrResult(
            blocks = listOf(b0, b1),
            allWords = listOf(w0, w1, w2, w3, w4),
            allLines = listOf(l0, l1, l2),
            fullText = "Ventilador orbital\nBK-8220VO/NG\n\nS/ 129.90",
            imageWidth = 700,
            imageHeight = 400
        )
    }

    @Test
    fun `findWordAt returns null in empty space instead of jumping to distant text`() {
        val ocr = buildTwoColumnReceiptOcr()
        val hit = TextSelectionEngine.findWordAt(ocr, PointF2D(350f, 350f))
        assertNull(hit)
    }

    @Test
    fun `findHandleTarget stays within description column on vertical drag`() {
        val ocr = buildTwoColumnReceiptOcr()
        val target = TextSelectionEngine.findHandleTarget(
            ocr = ocr,
            point = PointF2D(120f, 160f),
            preferredBlockIndex = 0
        )
        assertNotNull(target)
        assertEquals("BK-8220VO/NG", target!!.first.text)
    }

    @Test
    fun `resolveSelection isolates model code without including price column`() {
        val ocr = buildTwoColumnReceiptOcr()
        val resolved = TextSelectionEngine.resolveSelection(
            ocr = ocr,
            range = SelectionRange(startWordIndex = 2, endWordIndex = 2)
        )
        assertEquals("BK-8220VO/NG", resolved.text)
        assertEquals(1, resolved.segments.size)
        assertNotNull(resolved.startHandleAnchor)
        assertNotNull(resolved.endHandleAnchor)
    }

    @Test
    fun `resolveSelection handles multi-line selection across lines in same block`() {
        val ocr = buildTwoColumnReceiptOcr()
        val resolved = TextSelectionEngine.resolveSelection(
            ocr = ocr,
            range = SelectionRange(startWordIndex = 0, endWordIndex = 2)
        )
        assertEquals("Ventilador orbital\nBK-8220VO/NG", resolved.text)
        assertEquals(2, resolved.segments.size)
    }

    @Test
    fun `resolveMultiSelection deduplicates lines inside selected blocks`() {
        val ocr = buildTwoColumnReceiptOcr()
        val text = TextSelectionEngine.resolveMultiSelection(
            ocr = ocr,
            selectedBlockIndices = setOf(0),
            selectedLineKeys = setOf("0:0")
        )
        assertEquals("Ventilador orbital\nBK-8220VO/NG", text)
    }

    @Test
    fun `findLinesInArea returns only intersecting lines`() {
        val ocr = buildTwoColumnReceiptOcr()
        val lines = TextSelectionEngine.findLinesInArea(ocr, Rect2D(450f, 90f, 600f, 140f))
        assertEquals(1, lines.size)
        assertTrue(lines.first().text.contains("129.90"))
    }
}
