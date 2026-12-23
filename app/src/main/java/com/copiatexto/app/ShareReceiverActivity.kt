package com.copiatexto.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity

/**
 * Receives ACTION_SEND and ACTION_SEND_MULTIPLE intents for image MIME types
 * from Samsung Gallery, Google Photos, or screenshot share bars.
 * Validates URIs, forwards temporary read permission, and launches [MainActivity].
 */
class ShareReceiverActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val sharedUris = extractImageUris(intent)
        if (sharedUris.isNotEmpty()) {
            val forwardIntent = Intent(this, MainActivity::class.java).apply {
                action = MainActivity.ACTION_OPEN_SHARED_IMAGES
                putParcelableArrayListExtra(MainActivity.EXTRA_IMAGE_URIS, ArrayList(sharedUris))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                // Preserve clipData so temporary read permission propagates cleanly to MainActivity
                clipData = intent.clipData
            }
            startActivity(forwardIntent)
        }
        finish()
    }

    private fun extractImageUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        val type = intent.type ?: ""
        if (!type.startsWith("image/") && type != "*/*") {
            return emptyList()
        }

        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                listOfNotNull(uri)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                list?.filterNotNull() ?: emptyList()
            }
            else -> emptyList()
        }
    }
}
