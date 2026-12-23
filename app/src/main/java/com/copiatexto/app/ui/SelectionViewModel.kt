package com.copiatexto.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.copiatexto.app.capture.PendingCaptureHolder
import com.copiatexto.app.data.ImageSource
import com.copiatexto.app.data.TextRecognizer
import com.copiatexto.app.engine.TextAssembler
import com.copiatexto.app.engine.TextSelectionEngine
import com.copiatexto.app.model.OcrResult
import com.copiatexto.app.model.OverlapProposal
import com.copiatexto.app.model.PointF2D
import com.copiatexto.app.model.Rect2D
import com.copiatexto.app.model.ResolvedSelection
import com.copiatexto.app.model.SelectionMode
import com.copiatexto.app.model.SelectionRange
import com.copiatexto.app.model.TextFormatMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class AppScreen {
    HOME,
    VIEWER,
    EDITOR,
    MULTI_PAGE
}

data class PageItem(
    val id: String = UUID.randomUUID().toString(),
    val uri: Uri? = null,
    val isFromProjection: Boolean = false,
    val thumbnail: Bitmap? = null,
    val width: Int = 0,
    val height: Int = 0,
    val ocrResult: OcrResult? = null,
    val isRecognizing: Boolean = false,
    val errorMessage: String? = null,
    val selectedBlockIndices: Set<Int> = emptySet(),
    val selectedLineKeys: Set<String> = emptySet(),
    val selectionRange: SelectionRange? = null,
    val resolvedSelection: ResolvedSelection? = null,
    val contrastEnhanced: Boolean = false,
    val rotationDegrees: Int = 0
) {
    /** Best text representing what the user selected on this page. */
    fun extractSelectedText(): String {
        val ocr = ocrResult ?: return ""
        val fromRange = resolvedSelection?.text.orEmpty()
        if (fromRange.isNotBlank()) return fromRange
        if (selectedBlockIndices.isNotEmpty() || selectedLineKeys.isNotEmpty()) {
            return TextSelectionEngine.resolveMultiSelection(
                ocr = ocr,
                selectedBlockIndices = selectedBlockIndices,
                selectedLineKeys = selectedLineKeys
            )
        }
        return ""
    }
}

data class PendingLongPress(
    val pageId: String,
    val imagePoint: PointF2D
)

data class UiState(
    val screen: AppScreen = AppScreen.HOME,
    val pages: List<PageItem> = emptyList(),
    val activePageIndex: Int = 0,
    val activeBitmap: Bitmap? = null,
    val previousBitmapBeforeAdjust: Bitmap? = null,
    val previousOcrBeforeAdjust: OcrResult? = null,
    val canUndoImageAdjust: Boolean = false,
    val showTextOverlay: Boolean = false,
    val selectionMode: SelectionMode = SelectionMode.WORD,
    val showLineListSheet: Boolean = false,
    val isCropModeActive: Boolean = false,
    val editorText: String = "",
    val editorOriginalText: String = "",
    val editorUndoStack: List<String> = emptyList(),
    val editorFormatMode: TextFormatMode = TextFormatMode.PRESERVE_PARAGRAPHS,
    val overlapProposals: List<OverlapProposal> = emptyList(),
    val mergedPreviewText: String = "",
    val pendingLongPress: PendingLongPress? = null,
    val openedFromShare: Boolean = false,
    val statusMessage: String? = null,
    val hasPendingCaptureReady: Boolean = false
) {
    val activePage: PageItem? get() = pages.getOrNull(activePageIndex)
}

class SelectionViewModel(application: Application) : AndroidViewModel(application) {

    private val imageSource = ImageSource(application)
    private val textRecognizer = TextRecognizer()

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private var ocrJob: Job? = null
    private var loadJob: Job? = null

    fun refreshPendingCaptureAvailability() {
        val available = PendingCaptureHolder.peekIfFresh() != null
        _uiState.update { it.copy(hasPendingCaptureReady = available) }
    }

    fun openPendingProjectionCapture() {
        val bitmap = PendingCaptureHolder.consumeIfFresh() ?: run {
            _uiState.update {
                it.copy(
                    hasPendingCaptureReady = false,
                    statusMessage = "La captura temporal ya expiró. Toma una nueva con «Copiar pantalla»."
                )
            }
            return
        }
        cancelBackgroundWork()
        val thumb = imageSource.createThumbnail(bitmap)
        val page = PageItem(
            uri = null,
            isFromProjection = true,
            thumbnail = thumb,
            width = bitmap.width,
            height = bitmap.height,
            isRecognizing = true
        )
        _uiState.update {
            it.copy(
                screen = AppScreen.VIEWER,
                pages = listOf(page),
                activePageIndex = 0,
                activeBitmap = bitmap,
                previousBitmapBeforeAdjust = null,
                previousOcrBeforeAdjust = null,
                canUndoImageAdjust = false,
                showTextOverlay = false,
                selectionMode = SelectionMode.WORD,
                isCropModeActive = false,
                pendingLongPress = null,
                openedFromShare = false,
                hasPendingCaptureReady = false,
                statusMessage = null
            )
        }
        runOcrOnBitmap(page.id, bitmap)
    }

    fun openImages(uris: List<Uri>, fromShare: Boolean = false) {
        if (uris.isEmpty()) return
        cancelBackgroundWork()

        val newPages = uris.map { uri -> PageItem(uri = uri, isRecognizing = false) }
        val targetScreen = if (uris.size > 1) AppScreen.MULTI_PAGE else AppScreen.VIEWER

        _uiState.update {
            it.copy(
                screen = targetScreen,
                pages = newPages,
                activePageIndex = 0,
                activeBitmap = null,
                previousBitmapBeforeAdjust = null,
                previousOcrBeforeAdjust = null,
                canUndoImageAdjust = false,
                showTextOverlay = false,
                selectionMode = SelectionMode.WORD,
                isCropModeActive = false,
                overlapProposals = emptyList(),
                mergedPreviewText = "",
                pendingLongPress = null,
                openedFromShare = fromShare,
                statusMessage = null
            )
        }

        if (uris.size == 1) {
            loadAndRecognizePage(0)
        } else {
            // Process multiple captures sequentially to bound peak memory usage
            loadJob = viewModelScope.launch {
                for (index in newPages.indices) {
                    val page = _uiState.value.pages.getOrNull(index) ?: break
                    val uri = page.uri ?: continue
                    updatePage(page.id) { it.copy(isRecognizing = true, errorMessage = null) }
                    val result = imageSource.loadBitmap(uri, maxDimensionPx = 2048)
                    result.onSuccess { loaded ->
                        val thumb = imageSource.createThumbnail(loaded.bitmap)
                        val ocr = runCatching { textRecognizer.recognize(loaded.bitmap) }.getOrNull()
                        loaded.bitmap.recycle()
                        updatePage(page.id) {
                            it.copy(
                                thumbnail = thumb,
                                width = loaded.originalWidth,
                                height = loaded.originalHeight,
                                ocrResult = ocr,
                                isRecognizing = false,
                                errorMessage = if (ocr == null || ocr.isEmpty) {
                                    "No se pudo leer esta pantalla"
                                } else {
                                    null
                                }
                            )
                        }
                    }.onFailure { err ->
                        updatePage(page.id) {
                            it.copy(
                                isRecognizing = false,
                                errorMessage = err.message ?: "No se pudo abrir la imagen."
                            )
                        }
                    }
                }
            }
        }
    }

    fun openPageInViewer(index: Int) {
        if (index !in _uiState.value.pages.indices) return
        cancelBackgroundWork()
        _uiState.update {
            it.copy(
                activePageIndex = index,
                screen = AppScreen.VIEWER,
                showTextOverlay = false,
                selectionMode = SelectionMode.WORD,
                isCropModeActive = false,
                previousBitmapBeforeAdjust = null,
                previousOcrBeforeAdjust = null,
                canUndoImageAdjust = false,
                pendingLongPress = null
            )
        }
        loadAndRecognizePage(index)
    }

    private fun loadAndRecognizePage(index: Int) {
        val page = _uiState.value.pages.getOrNull(index) ?: return
        val uri = page.uri ?: return
        val pageId = page.id

        ocrJob?.cancel()
        loadJob?.cancel()

        loadJob = viewModelScope.launch {
            updatePage(pageId) { it.copy(isRecognizing = true, errorMessage = null) }
            val result = imageSource.loadBitmap(uri)
            result.onSuccess { loaded ->
                // Guard against rapid photo switching
                if (_uiState.value.activePage?.id != pageId) {
                    loaded.bitmap.recycle()
                    return@launch
                }
                val thumb = page.thumbnail ?: imageSource.createThumbnail(loaded.bitmap)
                _uiState.update {
                    it.copy(activeBitmap = loaded.bitmap)
                }
                updatePage(pageId) {
                    it.copy(
                        thumbnail = thumb,
                        width = loaded.originalWidth,
                        height = loaded.originalHeight
                    )
                }
                val existingOcr = _uiState.value.pages.firstOrNull { it.id == pageId }?.ocrResult
                if (existingOcr != null && existingOcr.imageWidth == loaded.originalWidth &&
                    existingOcr.imageHeight == loaded.originalHeight && !page.contrastEnhanced &&
                    page.rotationDegrees == 0
                ) {
                    updatePage(pageId) { it.copy(isRecognizing = false) }
                    applyPendingLongPressIfAny(pageId, existingOcr)
                } else {
                    runOcrOnBitmap(pageId, loaded.bitmap)
                }
            }.onFailure { err ->
                if (_uiState.value.activePage?.id != pageId) return@launch
                updatePage(pageId) {
                    it.copy(
                        isRecognizing = false,
                        errorMessage = err.message ?: "No se pudo abrir la imagen. Comparte una copia JPEG."
                    )
                }
            }
        }
    }

    private fun runOcrOnBitmap(pageId: String, bitmap: Bitmap) {
        ocrJob?.cancel()
        ocrJob = viewModelScope.launch {
            updatePage(pageId) { it.copy(isRecognizing = true, errorMessage = null) }
            try {
                val ocr = textRecognizer.recognize(bitmap)
                // Ignore stale results if user switched photo during OCR
                if (_uiState.value.activePage?.id != pageId) return@launch

                updatePage(pageId) {
                    it.copy(
                        ocrResult = ocr,
                        width = bitmap.width,
                        height = bitmap.height,
                        isRecognizing = false,
                        errorMessage = if (ocr.isEmpty) "No se pudo leer esta pantalla" else null
                    )
                }
                applyPendingLongPressIfAny(pageId, ocr)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                if (_uiState.value.activePage?.id != pageId) return@launch
                updatePage(pageId) {
                    it.copy(
                        isRecognizing = false,
                        errorMessage = "No se pudo leer esta pantalla"
                    )
                }
            }
        }
    }

    /**
     * Handles long press on a word in original image coordinates.
     * If OCR is still running, remembers the contact point and shows "Leyendo texto...".
     */
    fun onLongPressAt(imagePoint: PointF2D) {
        val page = _uiState.value.activePage ?: return
        val ocr = page.ocrResult
        if (ocr == null) {
            if (page.isRecognizing) {
                _uiState.update {
                    it.copy(
                        pendingLongPress = PendingLongPress(page.id, imagePoint),
                        statusMessage = "Leyendo texto…"
                    )
                }
            }
            return
        }
        selectWordAt(page.id, ocr, imagePoint)
    }

    private fun applyPendingLongPressIfAny(pageId: String, ocr: OcrResult) {
        val pending = _uiState.value.pendingLongPress ?: return
        if (pending.pageId != pageId) return
        _uiState.update { it.copy(pendingLongPress = null, statusMessage = null) }
        selectWordAt(pageId, ocr, pending.imagePoint)
    }

    private fun selectWordAt(pageId: String, ocr: OcrResult, imagePoint: PointF2D) {
        val word = TextSelectionEngine.findWordAt(ocr, imagePoint)
        if (word == null) {
            _uiState.update {
                it.copy(statusMessage = "No hay texto bajo el dedo. Acerca la imagen para seleccionar.")
            }
            return
        }
        val range = SelectionRange(
            startWordIndex = word.globalIndex,
            endWordIndex = word.globalIndex
        )
        val resolved = TextSelectionEngine.resolveSelection(ocr, range)
        updatePage(pageId) {
            it.copy(
                selectionRange = range,
                resolvedSelection = resolved,
                selectedBlockIndices = emptySet(),
                selectedLineKeys = emptySet()
            )
        }
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun updateSelectionHandle(isStartHandle: Boolean, imagePoint: PointF2D) {
        val page = _uiState.value.activePage ?: return
        val ocr = page.ocrResult ?: return
        val currentRange = page.selectionRange ?: return

        val anchorWordIdx = if (isStartHandle) currentRange.endWordIndex else currentRange.startWordIndex
        val anchorBlock = ocr.allWords.getOrNull(anchorWordIdx)?.blockIndex

        val (targetWord, charIdx) = TextSelectionEngine.findHandleTarget(
            ocr = ocr,
            point = imagePoint,
            preferredBlockIndex = anchorBlock
        ) ?: return

        val newRange = if (isStartHandle) {
            if (targetWord.globalIndex <= currentRange.endWordIndex) {
                SelectionRange(
                    startWordIndex = targetWord.globalIndex,
                    endWordIndex = currentRange.endWordIndex,
                    startCharOffset = if (charIdx < targetWord.text.length) charIdx else 0,
                    endCharOffset = currentRange.endCharOffset
                )
            } else {
                SelectionRange(
                    startWordIndex = currentRange.endWordIndex,
                    endWordIndex = targetWord.globalIndex,
                    startCharOffset = 0,
                    endCharOffset = if (charIdx > 0) charIdx else null
                )
            }
        } else {
            if (targetWord.globalIndex >= currentRange.startWordIndex) {
                SelectionRange(
                    startWordIndex = currentRange.startWordIndex,
                    endWordIndex = targetWord.globalIndex,
                    startCharOffset = currentRange.startCharOffset,
                    endCharOffset = if (charIdx > 0) charIdx else null
                )
            } else {
                SelectionRange(
                    startWordIndex = targetWord.globalIndex,
                    endWordIndex = currentRange.startWordIndex,
                    startCharOffset = if (charIdx < targetWord.text.length) charIdx else 0,
                    endCharOffset = null
                )
            }
        }

        val resolved = TextSelectionEngine.resolveSelection(ocr, newRange)
        updatePage(page.id) {
            it.copy(
                selectionRange = newRange,
                resolvedSelection = resolved
            )
        }
    }

    fun clearSelection() {
        val page = _uiState.value.activePage ?: return
        updatePage(page.id) {
            it.copy(
                selectionRange = null,
                resolvedSelection = null,
                selectedBlockIndices = emptySet(),
                selectedLineKeys = emptySet()
            )
        }
        _uiState.update { it.copy(pendingLongPress = null) }
    }

    fun selectAll() {
        val page = _uiState.value.activePage ?: return
        val ocr = page.ocrResult ?: return
        val allRange = TextSelectionEngine.selectAll(ocr) ?: return
        val resolved = TextSelectionEngine.resolveSelection(ocr, allRange)
        updatePage(page.id) {
            it.copy(
                selectionRange = allRange,
                resolvedSelection = resolved,
                selectedBlockIndices = ocr.blocks.indices.toSet(),
                selectedLineKeys = emptySet()
            )
        }
    }

    fun toggleTextOverlay() {
        _uiState.update { it.copy(showTextOverlay = !it.showTextOverlay, isCropModeActive = false) }
    }

    fun setSelectionMode(mode: SelectionMode) {
        _uiState.update { it.copy(selectionMode = mode, isCropModeActive = false) }
    }

    fun toggleBlockSelection(blockIndex: Int) {
        val page = _uiState.value.activePage ?: return
        val ocr = page.ocrResult ?: return
        val updatedBlocks = if (blockIndex in page.selectedBlockIndices) {
            page.selectedBlockIndices - blockIndex
        } else {
            page.selectedBlockIndices + blockIndex
        }
        updatePage(page.id) {
            it.copy(
                selectedBlockIndices = updatedBlocks,
                selectionRange = null,
                resolvedSelection = null
            )
        }
        if (updatedBlocks.isEmpty() && page.selectedLineKeys.isEmpty()) {
            _uiState.update { it.copy(statusMessage = null) }
        } else {
            val preview = TextSelectionEngine.resolveMultiSelection(ocr, updatedBlocks, page.selectedLineKeys)
            _uiState.update { it.copy(statusMessage = "Seleccionado: ${preview.length} caracteres") }
        }
    }

    fun toggleLineSelection(lineKey: String) {
        val page = _uiState.value.activePage ?: return
        val updatedLines = if (lineKey in page.selectedLineKeys) {
            page.selectedLineKeys - lineKey
        } else {
            page.selectedLineKeys + lineKey
        }
        updatePage(page.id) {
            it.copy(
                selectedLineKeys = updatedLines,
                selectionRange = null,
                resolvedSelection = null
            )
        }
    }

    fun selectArea(areaInImage: Rect2D) {
        val page = _uiState.value.activePage ?: return
        val ocr = page.ocrResult ?: return
        val words = TextSelectionEngine.findWordsInArea(ocr, areaInImage)
        if (words.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "No se encontró texto en el área marcada.") }
            return
        }
        val minIdx = words.minOf { it.globalIndex }
        val maxIdx = words.maxOf { it.globalIndex }
        val range = SelectionRange(minIdx, maxIdx)
        val resolved = TextSelectionEngine.resolveSelection(ocr, range)
        updatePage(page.id) {
            it.copy(
                selectionRange = range,
                resolvedSelection = resolved,
                selectedBlockIndices = emptySet(),
                selectedLineKeys = emptySet()
            )
        }
    }

    fun toggleLineListSheet(show: Boolean) {
        _uiState.update { it.copy(showLineListSheet = show) }
    }

    fun setCropMode(active: Boolean) {
        _uiState.update { it.copy(isCropModeActive = active) }
    }

    fun rotateActiveImage90() {
        val page = _uiState.value.activePage ?: return
        val bitmap = _uiState.value.activeBitmap ?: return
        saveUndoSnapshot(bitmap, page.ocrResult)
        val rotated = imageSource.rotateBitmap(bitmap, 90f)
        _uiState.update {
            it.copy(
                activeBitmap = rotated,
                canUndoImageAdjust = true,
                statusMessage = "Imagen girada 90°. Releyendo texto…"
            )
        }
        updatePage(page.id) {
            it.copy(
                rotationDegrees = (it.rotationDegrees + 90) % 360,
                selectionRange = null,
                resolvedSelection = null,
                selectedBlockIndices = emptySet(),
                selectedLineKeys = emptySet()
            )
        }
        runOcrOnBitmap(page.id, rotated)
    }

    fun enhanceContrastAndReread() {
        val page = _uiState.value.activePage ?: return
        val bitmap = _uiState.value.activeBitmap ?: return
        saveUndoSnapshot(bitmap, page.ocrResult)
        val enhanced = imageSource.enhanceContrast(bitmap)
        _uiState.update {
            it.copy(
                activeBitmap = enhanced,
                canUndoImageAdjust = true,
                statusMessage = "Contraste mejorado. Releyendo texto…"
            )
        }
        updatePage(page.id) {
            it.copy(
                contrastEnhanced = true,
                selectionRange = null,
                resolvedSelection = null
            )
        }
        runOcrOnBitmap(page.id, enhanced)
    }

    fun cropAndReread(areaInImage: Rect2D) {
        val page = _uiState.value.activePage ?: return
        val bitmap = _uiState.value.activeBitmap ?: return
        if (areaInImage.width < 20f || areaInImage.height < 20f) return

        saveUndoSnapshot(bitmap, page.ocrResult)
        val cropped = imageSource.cropBitmap(bitmap, areaInImage)
        _uiState.update {
            it.copy(
                activeBitmap = cropped,
                canUndoImageAdjust = true,
                isCropModeActive = false,
                statusMessage = "Zona recortada. Releyendo texto…"
            )
        }
        updatePage(page.id) {
            it.copy(
                selectionRange = null,
                resolvedSelection = null,
                selectedBlockIndices = emptySet(),
                selectedLineKeys = emptySet()
            )
        }
        runOcrOnBitmap(page.id, cropped)
    }

    fun undoImageAdjust() {
        val page = _uiState.value.activePage ?: return
        val prevBitmap = _uiState.value.previousBitmapBeforeAdjust ?: return
        val prevOcr = _uiState.value.previousOcrBeforeAdjust
        _uiState.update {
            it.copy(
                activeBitmap = prevBitmap,
                previousBitmapBeforeAdjust = null,
                previousOcrBeforeAdjust = null,
                canUndoImageAdjust = false,
                statusMessage = "Cambio deshecho."
            )
        }
        updatePage(page.id) {
            it.copy(
                ocrResult = prevOcr,
                width = prevBitmap.width,
                height = prevBitmap.height,
                contrastEnhanced = false,
                selectionRange = null,
                resolvedSelection = null
            )
        }
    }

    private fun saveUndoSnapshot(currentBitmap: Bitmap, currentOcr: OcrResult?) {
        _uiState.update {
            it.copy(
                previousBitmapBeforeAdjust = currentBitmap,
                previousOcrBeforeAdjust = currentOcr
            )
        }
    }

    fun openEditorWithText(text: String) {
        _uiState.update {
            it.copy(
                screen = AppScreen.EDITOR,
                editorText = text,
                editorOriginalText = text,
                editorUndoStack = emptyList(),
                editorFormatMode = TextFormatMode.PRESERVE_PARAGRAPHS
            )
        }
    }

    fun openEditorFromActiveSelection() {
        val page = _uiState.value.activePage ?: return
        val text = page.extractSelectedText().ifBlank { page.ocrResult?.fullText.orEmpty() }
        openEditorWithText(text)
    }

    fun updateEditorText(newText: String) {
        _uiState.update { state ->
            val stack = if (state.editorText != newText) {
                (state.editorUndoStack + state.editorText).takeLast(20)
            } else {
                state.editorUndoStack
            }
            state.copy(
                editorText = newText,
                editorUndoStack = stack
            )
        }
    }

    fun applyEditorFormat(mode: TextFormatMode) {
        _uiState.update { state ->
            val formatted = TextAssembler.format(state.editorOriginalText, mode)
            state.copy(
                editorFormatMode = mode,
                editorUndoStack = (state.editorUndoStack + state.editorText).takeLast(20),
                editorText = formatted
            )
        }
    }

    fun undoEditorChange() {
        _uiState.update { state ->
            val previous = state.editorUndoStack.lastOrNull() ?: return@update state
            state.copy(
                editorText = previous,
                editorUndoStack = state.editorUndoStack.dropLast(1)
            )
        }
    }

    // --- Multi-page actions ---

    fun movePage(index: Int, direction: Int) {
        val target = index + direction
        val list = _uiState.value.pages.toMutableList()
        if (index !in list.indices || target !in list.indices) return
        val item = list.removeAt(index)
        list.add(target, item)
        _uiState.update { it.copy(pages = list, overlapProposals = emptyList(), mergedPreviewText = "") }
    }

    fun removePage(index: Int) {
        val list = _uiState.value.pages.toMutableList()
        if (index !in list.indices) return
        list.removeAt(index)
        _uiState.update {
            it.copy(
                pages = list,
                activePageIndex = it.activePageIndex.coerceIn(0, (list.size - 1).coerceAtLeast(0)),
                overlapProposals = emptyList(),
                mergedPreviewText = "",
                screen = if (list.isEmpty()) AppScreen.HOME else it.screen
            )
        }
    }

    fun buildMultiPageMergeProposals() {
        val pageTexts = _uiState.value.pages.map { page ->
            page.extractSelectedText().ifBlank { page.ocrResult?.fullText.orEmpty() }
        }
        val proposals = TextAssembler.detectOverlaps(pageTexts)
        val merged = TextAssembler.mergePages(
            pageTexts = pageTexts,
            proposals = proposals,
            mode = _uiState.value.editorFormatMode
        )
        _uiState.update {
            it.copy(
                overlapProposals = proposals,
                mergedPreviewText = merged
            )
        }
    }

    fun toggleOverlapProposal(proposalIndex: Int) {
        val state = _uiState.value
        val updated = state.overlapProposals.mapIndexed { idx, proposal ->
            if (idx == proposalIndex) proposal.copy(accepted = !proposal.accepted) else proposal
        }
        val pageTexts = state.pages.map { page ->
            page.extractSelectedText().ifBlank { page.ocrResult?.fullText.orEmpty() }
        }
        val merged = TextAssembler.mergePages(pageTexts, updated, state.editorFormatMode)
        _uiState.update {
            it.copy(
                overlapProposals = updated,
                mergedPreviewText = merged
            )
        }
    }

    fun openMergedInEditor() {
        val text = _uiState.value.mergedPreviewText
        if (text.isNotBlank()) {
            openEditorWithText(text)
        }
    }

    fun navigateBack(): Boolean {
        return when (_uiState.value.screen) {
            AppScreen.EDITOR -> {
                _uiState.update {
                    it.copy(
                        screen = if (it.pages.isNotEmpty()) AppScreen.VIEWER else AppScreen.HOME
                    )
                }
                true
            }
            AppScreen.VIEWER -> {
                if (_uiState.value.pages.size > 1) {
                    _uiState.update { it.copy(screen = AppScreen.MULTI_PAGE, activeBitmap = null) }
                    true
                } else if (_uiState.value.openedFromShare) {
                    // Return to originating app (Samsung Gallery / Google Photos / Mercado Libre)
                    false
                } else {
                    _uiState.update {
                        it.copy(screen = AppScreen.HOME, activeBitmap = null, pages = emptyList())
                    }
                    PendingCaptureHolder.discard()
                    imageSource.clearConvertedTempFiles()
                    true
                }
            }
            AppScreen.MULTI_PAGE -> {
                if (_uiState.value.openedFromShare) {
                    false
                } else {
                    _uiState.update { it.copy(screen = AppScreen.HOME, activeBitmap = null, pages = emptyList()) }
                    imageSource.clearConvertedTempFiles()
                    true
                }
            }
            AppScreen.HOME -> false
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun updatePage(pageId: String, transform: (PageItem) -> PageItem) {
        _uiState.update { state ->
            state.copy(
                pages = state.pages.map { if (it.id == pageId) transform(it) else it }
            )
        }
    }

    private fun cancelBackgroundWork() {
        ocrJob?.cancel()
        loadJob?.cancel()
    }

    override fun onCleared() {
        cancelBackgroundWork()
        textRecognizer.close()
        imageSource.clearConvertedTempFiles()
        super.onCleared()
    }
}
