package com.copiatexto.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.copiatexto.app.engine.CoordinateTransform
import com.copiatexto.app.engine.TextSelectionEngine
import com.copiatexto.app.model.PointF2D
import com.copiatexto.app.model.Rect2D
import com.copiatexto.app.model.SelectionMode
import com.copiatexto.app.ui.PageItem
import com.copiatexto.app.ui.theme.BrandBlue
import com.copiatexto.app.ui.theme.HandleColor
import com.copiatexto.app.ui.theme.OverlayBoxFill
import com.copiatexto.app.ui.theme.OverlayBoxStroke
import com.copiatexto.app.ui.theme.OverlaySelectedFill
import com.copiatexto.app.ui.theme.SelectionHighlight
import com.copiatexto.app.ui.theme.SelectionStroke
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Full-screen interactive photo & screenshot viewer ("Visor de fotos y capturas").
 * Mirrors iPhone Live Text interaction:
 * - Clean full-screen photo with no permanent boxes.
 * - Long-press any word to select just that word with 2 draggable handles.
 * - Magnifier loupe offset above the finger while dragging a handle.
 * - Contextual menu ("Copiar", "Seleccionar todo", "Editar", "Compartir") positioned
 *   above or below the selection depending on available space, hidden while zooming/panning.
 * - "Ver texto" overlay enabling Bloque, Línea, Área, and accessible Lista de líneas.
 * - Temporary image adjustments: Girar, Recortar y volver a leer, Mejorar contraste, Deshacer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoViewerScreen(
    page: PageItem,
    bitmap: Bitmap?,
    showTextOverlay: Boolean,
    selectionMode: SelectionMode,
    showLineListSheet: Boolean,
    isCropModeActive: Boolean,
    canUndoImageAdjust: Boolean,
    statusMessage: String?,
    onBack: () -> Unit,
    onLongPressAt: (PointF2D) -> Unit,
    onHandleDrag: (isStart: Boolean, imagePoint: PointF2D) -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onToggleTextOverlay: () -> Unit,
    onSelectMode: (SelectionMode) -> Unit,
    onToggleBlock: (Int) -> Unit,
    onToggleLine: (String) -> Unit,
    onSelectArea: (Rect2D) -> Unit,
    onToggleLineListSheet: (Boolean) -> Unit,
    onToggleCropMode: (Boolean) -> Unit,
    onCropAndReread: (Rect2D) -> Unit,
    onRotate90: () -> Unit,
    onEnhanceContrast: () -> Unit,
    onUndoImageAdjust: () -> Unit,
    onCopy: (String) -> Unit,
    onEdit: () -> Unit,
    onShare: (String) -> Unit
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    var zoom by remember(page.id) { mutableFloatStateOf(1f) }
    var panX by remember(page.id) { mutableFloatStateOf(0f) }
    var panY by remember(page.id) { mutableFloatStateOf(0f) }
    var isGesturingZoomOrPan by remember { mutableStateOf(false) }

    var draggingHandleIsStart by remember { mutableStateOf<Boolean?>(null) }
    var magnifierFingerViewPos by remember { mutableStateOf<Offset?>(null) }

    var areaDragStart by remember { mutableStateOf<Offset?>(null) }
    var areaDragCurrent by remember { mutableStateOf<Offset?>(null) }

    // Reset zoom/pan when image dimensions change (e.g. after rotate or crop)
    LaunchedEffect(bitmap?.width, bitmap?.height) {
        zoom = 1f
        panX = 0f
        panY = 0f
    }

    val selectedText = page.extractSelectedText()
    val hasSelection = selectedText.isNotBlank() || page.resolvedSelection != null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0C))
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val viewWidthPx = with(density) { maxWidth.toPx() }
            val viewHeightPx = with(density) { maxHeight.toPx() }

            val imageWidth = bitmap?.width?.toFloat() ?: page.width.toFloat().coerceAtLeast(1f)
            val imageHeight = bitmap?.height?.toFloat() ?: page.height.toFloat().coerceAtLeast(1f)

            val transform = remember(imageWidth, imageHeight, viewWidthPx, viewHeightPx, zoom, panX, panY) {
                CoordinateTransform(
                    imageWidth = imageWidth,
                    imageHeight = imageHeight,
                    viewWidth = viewWidthPx,
                    viewHeight = viewHeightPx,
                    zoom = zoom,
                    panX = panX,
                    panY = panY
                )
            }

            if (bitmap != null && !bitmap.isRecycled) {
                val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
                val latestTransform by rememberUpdatedState(transform)
                val latestDraggingHandle by rememberUpdatedState(draggingHandleIsStart)
                val latestIsCropMode by rememberUpdatedState(isCropModeActive)
                val latestShowOverlay by rememberUpdatedState(showTextOverlay)
                val latestSelectionMode by rememberUpdatedState(selectionMode)
                val latestPage by rememberUpdatedState(page)
                val latestOnLongPressAt by rememberUpdatedState(onLongPressAt)
                val latestOnHandleDrag by rememberUpdatedState(onHandleDrag)
                val latestOnClearSelection by rememberUpdatedState(onClearSelection)
                val latestOnToggleBlock by rememberUpdatedState(onToggleBlock)
                val latestOnToggleLine by rememberUpdatedState(onToggleLine)

                // Base canvas: image + OCR overlays + selection highlights + handles + area box
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        // Multi-touch pinch-zoom & pan (never interferes with handle dragging or long-press sweep)
                        .pointerInput(imageWidth, imageHeight, viewWidthPx, viewHeightPx) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent()
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount >= 2 && latestDraggingHandle == null) {
                                        isGesturingZoomOrPan = true
                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        val newZoom = (zoom * zoomChange).coerceIn(1f, 6f)
                                        val candidate = CoordinateTransform(
                                            imageWidth, imageHeight, viewWidthPx, viewHeightPx,
                                            newZoom, panX + panChange.x, panY + panChange.y
                                        ).clampPan(panX + panChange.x, panY + panChange.y)
                                        zoom = newZoom
                                        panX = candidate.x
                                        panY = candidate.y
                                        event.changes.forEach { it.consume() }
                                    } else if (pressedCount == 1 && zoom > 1.02f &&
                                        latestDraggingHandle == null &&
                                        !latestIsCropMode &&
                                        !(latestShowOverlay && latestSelectionMode == SelectionMode.AREA)
                                    ) {
                                        val anyConsumed = event.changes.any { it.isConsumed }
                                        if (!anyConsumed) {
                                            val panChange = event.calculatePan()
                                            if (panChange != Offset.Zero) {
                                                isGesturingZoomOrPan = true
                                                val clamped = latestTransform.clampPan(
                                                    panX + panChange.x,
                                                    panY + panChange.y
                                                )
                                                panX = clamped.x
                                                panY = clamped.y
                                            }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                                isGesturingZoomOrPan = false
                            }
                        }
                        // Tap interaction (block/line toggle or dismiss selection)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { offset ->
                                    val imgPt = latestTransform.viewToImage(offset.x, offset.y)
                                    val ocr = latestPage.ocrResult
                                    if (latestShowOverlay && ocr != null) {
                                        when (latestSelectionMode) {
                                            SelectionMode.BLOCK -> {
                                                val block = TextSelectionEngine.findBlockAt(ocr, imgPt)
                                                if (block != null) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    latestOnToggleBlock(block.blockIndex)
                                                } else {
                                                    latestOnClearSelection()
                                                }
                                            }
                                            SelectionMode.LINE -> {
                                                val line = TextSelectionEngine.findLineAt(ocr, imgPt)
                                                if (line != null) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    latestOnToggleLine(line.key)
                                                } else {
                                                    latestOnClearSelection()
                                                }
                                            }
                                            else -> latestOnClearSelection()
                                        }
                                    } else {
                                        latestOnClearSelection()
                                    }
                                }
                            )
                        }
                        // Long-press AND sweep-drag to select a whole phrase in one fluid gesture
                        .pointerInput(Unit) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { startOffset ->
                                    if (!latestIsCropMode) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        val imgPt = latestTransform.viewToImage(startOffset.x, startOffset.y)
                                        draggingHandleIsStart = false
                                        magnifierFingerViewPos = startOffset
                                        latestOnLongPressAt(imgPt)
                                    }
                                },
                                onDrag = { change, _ ->
                                    if (!latestIsCropMode) {
                                        change.consume()
                                        val fingerPos = change.position
                                        magnifierFingerViewPos = fingerPos
                                        val imgPt = latestTransform.viewToImage(fingerPos.x, fingerPos.y)
                                        latestOnHandleDrag(false, imgPt)
                                    }
                                },
                                onDragEnd = {
                                    draggingHandleIsStart = null
                                    magnifierFingerViewPos = null
                                },
                                onDragCancel = {
                                    draggingHandleIsStart = null
                                    magnifierFingerViewPos = null
                                }
                            )
                        }
                        // Area lasso or Crop rectangle drag
                        .pointerInput(transform, showTextOverlay, selectionMode, isCropModeActive) {
                            if (isCropModeActive || (showTextOverlay && selectionMode == SelectionMode.AREA)) {
                                detectDragGestures(
                                    onDragStart = { start ->
                                        areaDragStart = start
                                        areaDragCurrent = start
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        areaDragCurrent = change.position
                                    },
                                    onDragEnd = {
                                        val s = areaDragStart
                                        val e = areaDragCurrent
                                        areaDragStart = null
                                        areaDragCurrent = null
                                        if (s != null && e != null) {
                                            val viewRect = Rect2D.fromPoints(
                                                PointF2D(s.x, s.y),
                                                PointF2D(e.x, e.y)
                                            )
                                            if (viewRect.width > 18f && viewRect.height > 18f) {
                                                val imgRect = transform.viewToImageRect(viewRect)
                                                if (isCropModeActive) {
                                                    onCropAndReread(imgRect)
                                                } else {
                                                    onSelectArea(imgRect)
                                                }
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        areaDragStart = null
                                        areaDragCurrent = null
                                    }
                                )
                            }
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val destW = (imageWidth * transform.totalScale).roundToInt().coerceAtLeast(1)
                        val destH = (imageHeight * transform.totalScale).roundToInt().coerceAtLeast(1)
                        val destOffsetX = transform.offsetX.roundToInt()
                        val destOffsetY = transform.offsetY.roundToInt()

                        drawImage(
                            image = imageBitmap,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(bitmap.width, bitmap.height),
                            dstOffset = IntOffset(destOffsetX, destOffsetY),
                            dstSize = IntSize(destW, destH)
                        )

                        val ocr = page.ocrResult

                        // Optional "Ver texto" zone boxes
                        if (showTextOverlay && ocr != null) {
                            when (selectionMode) {
                                SelectionMode.BLOCK -> {
                                    for (block in ocr.blocks) {
                                        val vr = transform.imageToViewRect(block.bounds)
                                        val isSelected = block.blockIndex in page.selectedBlockIndices
                                        drawRoundRect(
                                            color = if (isSelected) OverlaySelectedFill else OverlayBoxFill,
                                            topLeft = Offset(vr.left, vr.top),
                                            size = Size(vr.width, vr.height),
                                            cornerRadius = CornerRadius(6f, 6f)
                                        )
                                        drawRoundRect(
                                            color = if (isSelected) SelectionStroke else OverlayBoxStroke,
                                            topLeft = Offset(vr.left, vr.top),
                                            size = Size(vr.width, vr.height),
                                            cornerRadius = CornerRadius(6f, 6f),
                                            style = Stroke(width = if (isSelected) 3f else 1.5f)
                                        )
                                    }
                                }
                                SelectionMode.LINE -> {
                                    for (line in ocr.allLines) {
                                        val vr = transform.imageToViewRect(line.bounds)
                                        val isSelected = line.key in page.selectedLineKeys
                                        drawRoundRect(
                                            color = if (isSelected) OverlaySelectedFill else OverlayBoxFill,
                                            topLeft = Offset(vr.left, vr.top),
                                            size = Size(vr.width, vr.height),
                                            cornerRadius = CornerRadius(4f, 4f)
                                        )
                                        drawRoundRect(
                                            color = if (isSelected) SelectionStroke else OverlayBoxStroke,
                                            topLeft = Offset(vr.left, vr.top),
                                            size = Size(vr.width, vr.height),
                                            cornerRadius = CornerRadius(4f, 4f),
                                            style = Stroke(width = if (isSelected) 2.5f else 1.2f)
                                        )
                                    }
                                }
                                SelectionMode.WORD, SelectionMode.AREA -> {
                                    for (line in ocr.allLines) {
                                        val vr = transform.imageToViewRect(line.bounds)
                                        drawRoundRect(
                                            color = Color(0x1EFFFFFF),
                                            topLeft = Offset(vr.left, vr.top),
                                            size = Size(vr.width, vr.height),
                                            cornerRadius = CornerRadius(4f, 4f)
                                        )
                                    }
                                }
                            }
                        }

                        // Active word-range selection highlights (one per line run)
                        val resolved = page.resolvedSelection
                        if (resolved != null) {
                            for (seg in resolved.segments) {
                                val vr = transform.imageToViewRect(seg.bounds)
                                drawRoundRect(
                                    color = SelectionHighlight,
                                    topLeft = Offset(vr.left, vr.top),
                                    size = Size(vr.width, vr.height),
                                    cornerRadius = CornerRadius(5f, 5f)
                                )
                                drawRoundRect(
                                    color = SelectionStroke,
                                    topLeft = Offset(vr.left, vr.top),
                                    size = Size(vr.width, vr.height),
                                    cornerRadius = CornerRadius(5f, 5f),
                                    style = Stroke(width = 1.8f)
                                )
                            }
                        }

                        // Active area lasso or crop box
                        val dStart = areaDragStart
                        val dEnd = areaDragCurrent
                        if (dStart != null && dEnd != null) {
                            val left = min(dStart.x, dEnd.x)
                            val top = min(dStart.y, dEnd.y)
                            val w = max(1f, max(dStart.x, dEnd.x) - left)
                            val h = max(1f, max(dStart.y, dEnd.y) - top)
                            drawRect(
                                color = if (isCropModeActive) Color(0x44F59E0B) else SelectionHighlight,
                                topLeft = Offset(left, top),
                                size = Size(w, h)
                            )
                            drawRect(
                                color = if (isCropModeActive) Color(0xFFF59E0B) else BrandBlue,
                                topLeft = Offset(left, top),
                                size = Size(w, h),
                                style = Stroke(width = 3f)
                            )
                        }
                    }

                    // Draggable start & end selection handles
                    val resolved = page.resolvedSelection
                    if (resolved?.startHandleAnchor != null && resolved.endHandleAnchor != null && !isGesturingZoomOrPan) {
                        val startView = transform.imageToView(resolved.startHandleAnchor)
                        val endView = transform.imageToView(resolved.endHandleAnchor)

                        SelectionHandle(
                            anchorView = startView,
                            isStart = true,
                            onDragStart = {
                                draggingHandleIsStart = true
                                magnifierFingerViewPos = Offset(startView.x, startView.y)
                            },
                            onDrag = { deltaView ->
                                val prev = magnifierFingerViewPos ?: Offset(startView.x, startView.y)
                                val nextView = Offset(prev.x + deltaView.x, prev.y + deltaView.y)
                                magnifierFingerViewPos = nextView
                                val imgPt = latestTransform.viewToImage(nextView.x, nextView.y)
                                latestOnHandleDrag(true, imgPt)
                            },
                            onDragEnd = {
                                draggingHandleIsStart = null
                                magnifierFingerViewPos = null
                            }
                        )

                        SelectionHandle(
                            anchorView = endView,
                            isStart = false,
                            onDragStart = {
                                draggingHandleIsStart = false
                                magnifierFingerViewPos = Offset(endView.x, endView.y)
                            },
                            onDrag = { deltaView ->
                                val prev = magnifierFingerViewPos ?: Offset(endView.x, endView.y)
                                val nextView = Offset(prev.x + deltaView.x, prev.y + deltaView.y)
                                magnifierFingerViewPos = nextView
                                val imgPt = latestTransform.viewToImage(nextView.x, nextView.y)
                                latestOnHandleDrag(false, imgPt)
                            },
                            onDragEnd = {
                                draggingHandleIsStart = null
                                magnifierFingerViewPos = null
                            }
                        )
                    }

                    // Floating contextual action menu near selection (hidden while zooming/panning/dragging handle)
                    if (hasSelection && !isGesturingZoomOrPan && draggingHandleIsStart == null && !isCropModeActive) {
                        val bounding = resolved?.boundingRect?.let { transform.imageToViewRect(it) }
                        val menuOffsetY = with(density) {
                            if (bounding != null) {
                                val spaceAbove = bounding.top
                                if (spaceAbove > 170f) {
                                    (bounding.top - 58.dp.toPx()).coerceAtLeast(72.dp.toPx())
                                } else {
                                    (bounding.bottom + 26.dp.toPx()).coerceAtMost(viewHeightPx - 160.dp.toPx())
                                }
                            } else {
                                viewHeightPx - 150.dp.toPx()
                            }
                        }

                        FloatingSelectionMenu(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .offset { IntOffset(0, menuOffsetY.roundToInt()) },
                            onCopy = { onCopy(selectedText) },
                            onSelectAll = onSelectAll,
                            onEdit = onEdit,
                            onShare = { onShare(selectedText) }
                        )
                    }

                    // Offset magnifier loupe while dragging a selection handle
                    val loupePos = magnifierFingerViewPos
                    if (draggingHandleIsStart != null && loupePos != null) {
                        MagnifierLoupe(
                            bitmap = imageBitmap,
                            fingerViewPos = loupePos,
                            transform = transform,
                            viewWidthPx = viewWidthPx
                        )
                    }
                }
            } else if (page.isRecognizing) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.White
                )
            } else {
                Text(
                    text = page.errorMessage ?: "No se pudo leer esta pantalla",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                )
            }
        }

        // Top bar (back + undo + status/OCR pill + "Ver texto" button)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color(0x88000000))
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Atrás",
                    tint = Color.White
                )
            }

            if (page.isRecognizing) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Leyendo texto…",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else if (statusMessage != null) {
                Text(
                    text = statusMessage,
                    color = Color(0xFFE2E8F0),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            } else if (page.errorMessage != null) {
                Text(
                    text = page.errorMessage,
                    color = Color(0xFFFCA5A5),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }

            if (canUndoImageAdjust) {
                IconButton(onClick = onUndoImageAdjust) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Undo,
                        contentDescription = "Deshacer ajuste",
                        tint = Color.White
                    )
                }
            }

            // Subtle "Ver texto" button shown once OCR finishes (or toggled)
            val hasOcrText = page.ocrResult != null && !page.ocrResult.isEmpty
            if (hasOcrText || showTextOverlay) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (showTextOverlay) BrandBlue else Color(0xCC1E293B),
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .clickable { onToggleTextOverlay() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.TextFields,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (showTextOverlay) "Ocultar" else "Ver texto",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }

        // Bottom toolbar for "Ver texto" modes & image adjustments
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color(0xB8000000))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (isCropModeActive) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Arrastra un rectángulo para recortar y volver a leer",
                        color = Color(0xFFFDE68A),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { onToggleCropMode(false) }) {
                        Text("Cancelar", color = Color.White)
                    }
                }
            } else if (showTextOverlay) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ModeChip("Bloque", selectionMode == SelectionMode.BLOCK) {
                        onSelectMode(SelectionMode.BLOCK)
                    }
                    ModeChip("Línea", selectionMode == SelectionMode.LINE) {
                        onSelectMode(SelectionMode.LINE)
                    }
                    ModeChip("Área", selectionMode == SelectionMode.AREA) {
                        onSelectMode(SelectionMode.AREA)
                    }
                    FilterChip(
                        selected = false,
                        onClick = { onToggleLineListSheet(true) },
                        label = { Text("Lista", color = Color.White) },
                        leadingIcon = {
                            Icon(
                                Icons.AutoMirrored.Outlined.FormatListBulleted,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                    FilterChip(
                        selected = false,
                        onClick = onSelectAll,
                        label = { Text("Todo", color = Color.White) }
                    )
                }
            }

            // Image adjustment quick actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ToolButton(Icons.AutoMirrored.Outlined.RotateRight, "Girar", onRotate90)
                ToolButton(
                    icon = Icons.Outlined.Crop,
                    label = "Recortar",
                    onClick = { onToggleCropMode(!isCropModeActive) }
                )
                ToolButton(Icons.Outlined.AutoFixHigh, "Contraste", onEnhanceContrast)
                if (page.ocrResult != null && !page.ocrResult.isEmpty) {
                    ToolButton(Icons.Outlined.Edit, "Editar", onEdit)
                }
            }
        }
    }

    // Accessible list of lines alternative ("Lista de líneas")
    if (showLineListSheet && page.ocrResult != null) {
        ModalBottomSheet(onDismissRequest = { onToggleLineListSheet(false) }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = "Líneas detectadas (${page.ocrResult.allLines.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Toca una línea para copiarla o marcarla.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyColumn(modifier = Modifier.height(340.dp)) {
                    items(page.ocrResult.allLines, key = { it.key }) { line ->
                        val isSelected = line.key in page.selectedLineKeys
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                    else Color.Transparent
                                )
                                .clickable { onToggleLine(line.key) }
                                .padding(vertical = 12.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = line.text,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { onCopy(line.text) }) {
                                Icon(
                                    Icons.Outlined.ContentCopy,
                                    contentDescription = "Copiar línea",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionHandle(
    anchorView: PointF2D,
    isStart: Boolean,
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit
) {
    val density = LocalDensity.current
    val touchSizeDp = 48.dp
    val touchSizePx = with(density) { touchSizeDp.toPx() }
    val offsetX = if (isStart) anchorView.x - touchSizePx + with(density) { 8.dp.toPx() } else anchorView.x - with(density) { 8.dp.toPx() }
    val offsetY = anchorView.y - with(density) { 6.dp.toPx() }

    val latestOnDragStart by rememberUpdatedState(onDragStart)
    val latestOnDrag by rememberUpdatedState(onDrag)
    val latestOnDragEnd by rememberUpdatedState(onDragEnd)

    Box(
        modifier = Modifier
            .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
            .size(touchSizeDp)
            .pointerInput(isStart) {
                detectDragGestures(
                    onDragStart = { latestOnDragStart() },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        latestOnDrag(dragAmount)
                    },
                    onDragEnd = { latestOnDragEnd() },
                    onDragCancel = { latestOnDragEnd() }
                )
            },
        contentAlignment = if (isStart) Alignment.TopEnd else Alignment.TopStart
    ) {
        Box(
            modifier = Modifier
                .padding(horizontal = 4.dp, vertical = 4.dp)
                .size(22.dp)
                .shadow(5.dp, CircleShape)
                .background(Color.White, CircleShape)
                .padding(2.5.dp)
                .background(HandleColor, CircleShape)
        )
    }
}

@Composable
private fun MagnifierLoupe(
    bitmap: androidx.compose.ui.graphics.ImageBitmap,
    fingerViewPos: Offset,
    transform: CoordinateTransform,
    viewWidthPx: Float
) {
    val density = LocalDensity.current
    val loupeSizePx = with(density) { 104.dp.toPx() }
    val loupeRadius = loupeSizePx / 2f
    val yOffsetAboveFinger = with(density) { 96.dp.toPx() }

    val centerX = fingerViewPos.x.coerceIn(loupeRadius + 8f, max(loupeRadius + 8f, viewWidthPx - loupeRadius - 8f))
    val centerY = (fingerViewPos.y - yOffsetAboveFinger).coerceAtLeast(loupeRadius + 16f)

    val imgPoint = transform.viewToImage(fingerViewPos.x, fingerViewPos.y)
    val magZoom = 2.2f

    Canvas(
        modifier = Modifier
            .offset {
                IntOffset((centerX - loupeRadius).roundToInt(), (centerY - loupeRadius).roundToInt())
            }
            .size(104.dp)
            .shadow(10.dp, CircleShape)
            .clip(CircleShape)
    ) {
        val circlePath = Path().apply {
            addOval(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
        }
        clipPath(circlePath) {
            drawRect(color = Color(0xFF111827))
            val scale = transform.totalScale * magZoom
            val dstW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
            val dstH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
            val dstLeft = (size.width / 2f - imgPoint.x * scale).roundToInt()
            val dstTop = (size.height / 2f - imgPoint.y * scale).roundToInt()
            drawImage(
                image = bitmap,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(bitmap.width, bitmap.height),
                dstOffset = IntOffset(dstLeft, dstTop),
                dstSize = IntSize(dstW, dstH)
            )
            // Subtle crosshair at exact selection edge
            drawLine(
                color = BrandBlue,
                start = Offset(size.width / 2f, size.height * 0.25f),
                end = Offset(size.width / 2f, size.height * 0.75f),
                strokeWidth = 2.5f
            )
        }
        drawCircle(color = Color.White, radius = size.width / 2f - 2f, style = Stroke(width = 4f))
    }
}

@Composable
private fun FloatingSelectionMenu(
    modifier: Modifier = Modifier,
    onCopy: () -> Unit,
    onSelectAll: () -> Unit,
    onEdit: () -> Unit,
    onShare: () -> Unit
) {
    Surface(
        modifier = modifier.shadow(10.dp, RoundedCornerShape(24.dp)),
        shape = RoundedCornerShape(24.dp),
        color = Color(0xF01E293B)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            MenuAction(Icons.Outlined.ContentCopy, "Copiar", onCopy)
            MenuAction(Icons.Outlined.SelectAll, "Todo", onSelectAll)
            MenuAction(Icons.Outlined.Edit, "Editar", onEdit)
            MenuAction(Icons.Outlined.Share, "Compartir", onShare)
        }
    }
}

@Composable
private fun MenuAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(text = label, color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, color = Color.White) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = BrandBlue,
            containerColor = Color(0x661E293B)
        )
    )
}

@Composable
private fun ToolButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(5.dp))
        Text(text = label, color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}
