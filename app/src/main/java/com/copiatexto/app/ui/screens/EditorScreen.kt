package com.copiatexto.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.copiatexto.app.model.TextFormatMode

/**
 * Revision / Editor screen ("Revisión"):
 * - Native Android text selection handles for fine character editing.
 * - Optional reference preview strip of the original image to cross-check 0/O, 1/I, 5/S.
 * - Toggle chips: "Una línea" and "Conservar párrafos".
 * - "Deshacer", "Compartir" (text only), and "Copiar" (disabled when text is empty).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    text: String,
    formatMode: TextFormatMode,
    canUndo: Boolean,
    referenceBitmap: Bitmap?,
    onTextChange: (String) -> Unit,
    onFormatChange: (TextFormatMode) -> Unit,
    onUndo: () -> Unit,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Revisión") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Atrás"
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onUndo, enabled = canUndo) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Undo,
                            contentDescription = "Deshacer"
                        )
                    }
                    IconButton(onClick = { onShare(text) }, enabled = text.isNotBlank()) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = "Compartir solo texto"
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (referenceBitmap != null && !referenceBitmap.isRecycled) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    tonalElevation = 2.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(100.dp)
                ) {
                    Image(
                        bitmap = referenceBitmap.asImageBitmap(),
                        contentDescription = "Referencia original para verificar 0/O, 1/I, 5/S",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(6.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = formatMode == TextFormatMode.SINGLE_LINE,
                    onClick = { onFormatChange(TextFormatMode.SINGLE_LINE) },
                    label = { Text("Una línea") }
                )
                FilterChip(
                    selected = formatMode == TextFormatMode.PRESERVE_PARAGRAPHS,
                    onClick = { onFormatChange(TextFormatMode.PRESERVE_PARAGRAPHS) },
                    label = { Text("Conservar párrafos") }
                )
            }

            OutlinedTextField(
                value = text,
                onValueChange = onTextChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                textStyle = TextStyle(
                    fontFamily = FontFamily.SansSerif,
                    fontSize = 16.sp,
                    lineHeight = 23.sp
                ),
                placeholder = { Text("El texto seleccionado aparecerá aquí…") },
                supportingText = {
                    Text("Verifica códigos (0/O, 1/I, 5/S), precios y unidades antes de copiar.")
                }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onShare(text) },
                    enabled = text.isNotBlank(),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Compartir")
                }

                Button(
                    onClick = { onCopy(text) },
                    enabled = text.isNotBlank(),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copiar")
                }
            }
        }
    }
}
