package com.copiatexto.app.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build

/**
 * Writes plain text to the system clipboard ONLY after an explicit user tap on "Copiar".
 * Returns whether the app should show its own confirmation message (false on Android 13+
 * where the OS displays its native clipboard confirmation overlay).
 */
object ClipboardWriter {

    fun copyPlainText(context: Context, text: String, label: String = "CopiaTexto"): Boolean {
        if (text.isEmpty()) return false
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        val clip = ClipData.newPlainText(label, text)
        clipboard.setPrimaryClip(clip)
        // Android 13 (API 33+) shows a built-in visual clipboard confirmation
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
    }
}
