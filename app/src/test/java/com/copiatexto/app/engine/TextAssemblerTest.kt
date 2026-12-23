package com.copiatexto.app.engine

import com.copiatexto.app.model.OverlapProposal
import com.copiatexto.app.model.TextFormatMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextAssemblerTest {

    @Test
    fun `formatSingleLine replaces line breaks and preserves model codes, prices, and units`() {
        val raw = "Ventilador industrial orbital 3 en 1\nBossko BK-8220VO/NG · 60 W\nS/ 129.90 · 18\""
        val formatted = TextAssembler.format(raw, TextFormatMode.SINGLE_LINE)
        assertEquals(
            "Ventilador industrial orbital 3 en 1 Bossko BK-8220VO/NG · 60 W S/ 129.90 · 18\"",
            formatted
        )
    }

    @Test
    fun `formatPreserveParagraphs keeps paragraph structure and bullets`() {
        val raw = "Características principales:\n• Potencia: 60 W\n• Modelo: BK-8220VO/NG\n\nGarantía de 12 meses."
        val formatted = TextAssembler.format(raw, TextFormatMode.PRESERVE_PARAGRAPHS)
        assertEquals(raw, formatted)
    }

    @Test
    fun `detectOverlaps finds exact full-line overlap after normalizing whitespace`() {
        val page1 = "Párrafo uno.\nLínea compartida   entre pantallas\nSegunda línea compartida"
        val page2 = "Línea compartida entre pantallas\nSegunda línea compartida\nPárrafo dos."
        val page3 = "Párrafo dos.\nPárrafo tres final."

        val proposals = TextAssembler.detectOverlaps(listOf(page1, page2, page3))

        assertEquals(2, proposals.size)
        assertEquals(0, proposals[0].pageAIndex)
        assertEquals(1, proposals[0].pageBIndex)
        assertEquals(2, proposals[0].matchedLines.size)
        assertFalse(proposals[0].accepted)

        assertEquals(1, proposals[1].pageAIndex)
        assertEquals(2, proposals[1].pageBIndex)
        assertEquals(1, proposals[1].matchedLines.size)
        assertFalse(proposals[1].accepted)
    }

    @Test
    fun `mergePages never deletes overlapping lines unless user confirms`() {
        val page1 = "Inicio\nLínea repetida"
        val page2 = "Línea repetida\nFinal"
        val proposals = TextAssembler.detectOverlaps(listOf(page1, page2))

        val unconfirmedMerge = TextAssembler.mergePages(
            pageTexts = listOf(page1, page2),
            proposals = proposals,
            mode = TextFormatMode.PRESERVE_PARAGRAPHS
        )
        assertTrue(unconfirmedMerge.contains("Línea repetida\n\nLínea repetida"))

        val confirmedProposals = proposals.map { OverlapProposal(it.pageAIndex, it.pageBIndex, it.matchedLines, accepted = true) }
        val confirmedMerge = TextAssembler.mergePages(
            pageTexts = listOf(page1, page2),
            proposals = confirmedProposals,
            mode = TextFormatMode.PRESERVE_PARAGRAPHS
        )
        assertEquals("Inicio\nLínea repetida\n\nFinal", confirmedMerge)
    }
}
