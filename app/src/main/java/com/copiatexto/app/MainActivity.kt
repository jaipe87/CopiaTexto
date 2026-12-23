package com.copiatexto.app

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.copiatexto.app.capture.CaptureTileService
import com.copiatexto.app.capture.ProjectionService
import com.copiatexto.app.data.ClipboardWriter
import com.copiatexto.app.ui.AppScreen
import com.copiatexto.app.ui.SelectionViewModel
import com.copiatexto.app.ui.screens.EditorScreen
import com.copiatexto.app.ui.screens.HomeScreen
import com.copiatexto.app.ui.screens.MultiPageScreen
import com.copiatexto.app.ui.screens.PhotoViewerScreen
import com.copiatexto.app.ui.theme.CopiaTextoTheme

class MainActivity : ComponentActivity() {

    private val viewModel: SelectionViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        requestQuickSettingsTile()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!viewModel.navigateBack()) {
                    finish()
                }
            }
        })

        handleIncomingIntent(intent)

        setContent {
            CopiaTextoTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()

                // Android Photo Picker (no broad storage permission required!)
                val pickMultipleLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 12)
                ) { uris ->
                    if (uris.isNotEmpty()) {
                        viewModel.openImages(uris, fromShare = false)
                    }
                }

                when (state.screen) {
                    AppScreen.HOME -> {
                        HomeScreen(
                            hasPendingCapture = state.hasPendingCaptureReady,
                            onPickPhotos = {
                                pickMultipleLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onAddQuickTile = {
                                promptNotificationThenAddTile()
                            },
                            onOpenPendingCapture = {
                                viewModel.openPendingProjectionCapture()
                            }
                        )
                    }

                    AppScreen.VIEWER -> {
                        val activePage = state.activePage
                        if (activePage != null) {
                            PhotoViewerScreen(
                                page = activePage,
                                bitmap = state.activeBitmap,
                                showTextOverlay = state.showTextOverlay,
                                selectionMode = state.selectionMode,
                                showLineListSheet = state.showLineListSheet,
                                isCropModeActive = state.isCropModeActive,
                                canUndoImageAdjust = state.canUndoImageAdjust,
                                statusMessage = state.statusMessage,
                                onBack = {
                                    if (!viewModel.navigateBack()) finish()
                                },
                                onLongPressAt = viewModel::onLongPressAt,
                                onHandleDrag = viewModel::updateSelectionHandle,
                                onClearSelection = viewModel::clearSelection,
                                onSelectAll = viewModel::selectAll,
                                onToggleTextOverlay = viewModel::toggleTextOverlay,
                                onSelectMode = viewModel::setSelectionMode,
                                onToggleBlock = viewModel::toggleBlockSelection,
                                onToggleLine = viewModel::toggleLineSelection,
                                onSelectArea = viewModel::selectArea,
                                onToggleLineListSheet = viewModel::toggleLineListSheet,
                                onToggleCropMode = viewModel::setCropMode,
                                onCropAndReread = viewModel::cropAndReread,
                                onRotate90 = viewModel::rotateActiveImage90,
                                onEnhanceContrast = viewModel::enhanceContrastAndReread,
                                onUndoImageAdjust = viewModel::undoImageAdjust,
                                onCopy = { text -> copyAndNotify(text) },
                                onEdit = { viewModel.openEditorFromActiveSelection() },
                                onShare = { text -> shareTextOnly(text) }
                            )
                        }
                    }

                    AppScreen.EDITOR -> {
                        EditorScreen(
                            text = state.editorText,
                            formatMode = state.editorFormatMode,
                            canUndo = state.editorUndoStack.isNotEmpty(),
                            referenceBitmap = state.activeBitmap,
                            onTextChange = viewModel::updateEditorText,
                            onFormatChange = viewModel::applyEditorFormat,
                            onUndo = viewModel::undoEditorChange,
                            onCopy = { text -> copyAndNotify(text) },
                            onShare = { text -> shareTextOnly(text) },
                            onBack = {
                                if (!viewModel.navigateBack()) finish()
                            }
                        )
                    }

                    AppScreen.MULTI_PAGE -> {
                        MultiPageScreen(
                            pages = state.pages,
                            proposals = state.overlapProposals,
                            mergedPreview = state.mergedPreviewText,
                            onOpenPage = viewModel::openPageInViewer,
                            onMovePage = viewModel::movePage,
                            onRemovePage = viewModel::removePage,
                            onBuildMerge = viewModel::buildMultiPageMergeProposals,
                            onToggleProposal = viewModel::toggleOverlapProposal,
                            onCopyMerged = { text -> copyAndNotify(text) },
                            onEditMerged = viewModel::openMergedInEditor,
                            onBack = {
                                if (!viewModel.navigateBack()) finish()
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPendingCaptureAvailability()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        when (intent?.action) {
            ACTION_OPEN_SHARED_IMAGES -> {
                val uris: List<Uri> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(EXTRA_IMAGE_URIS, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(EXTRA_IMAGE_URIS)
                } ?: emptyList()

                if (uris.isNotEmpty()) {
                    viewModel.openImages(uris, fromShare = true)
                }
            }
            ProjectionService.ACTION_OPEN_PENDING_CAPTURE -> {
                viewModel.openPendingProjectionCapture()
            }
        }
    }

    private fun copyAndNotify(text: String) {
        val shouldShowToast = ClipboardWriter.copyPlainText(this, text)
        if (shouldShowToast) {
            Toast.makeText(this, "Texto copiado", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Shares ONLY the selected plain text — never the image, location, or metadata.
     */
    private fun shareTextOnly(text: String) {
        if (text.isBlank()) return
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(sendIntent, "Compartir texto"))
    }

    private fun promptNotificationThenAddTile() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        requestQuickSettingsTile()
    }

    private fun requestQuickSettingsTile() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val statusBarManager = getSystemService(StatusBarManager::class.java)
            if (statusBarManager != null) {
                statusBarManager.requestAddTileService(
                    ComponentName(this, CaptureTileService::class.java),
                    getString(R.string.tile_label),
                    Icon.createWithResource(this, R.drawable.ic_tile_capture),
                    mainExecutor
                ) { resultCode ->
                    val message = when (resultCode) {
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                            "Botón «Copiar pantalla» agregado al panel rápido."
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                            "El botón «Copiar pantalla» ya está en tu panel rápido."
                        else ->
                            "Puedes agregar «Copiar pantalla» editando tu panel de ajustes rápidos."
                    }
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                }
                return
            }
        }
        Toast.makeText(
            this,
            "Desliza el panel rápido, pulsa editar (+) y agrega «Copiar pantalla».",
            Toast.LENGTH_LONG
        ).show()
    }

    companion object {
        const val ACTION_OPEN_SHARED_IMAGES = "com.copiatexto.app.action.OPEN_SHARED_IMAGES"
        const val EXTRA_IMAGE_URIS = "extra_image_uris"
    }
}
