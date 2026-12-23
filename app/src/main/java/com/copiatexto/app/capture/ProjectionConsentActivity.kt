package com.copiatexto.app.capture

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

/**
 * Transparent activity responsible for requesting user consent via MediaProjectionManager.
 * - If the user cancels or denies permission, closes immediately without starting the service
 *   or touching the clipboard.
 * - If approved, passes the single-use token to [ProjectionService].
 */
class ProjectionConsentActivity : ComponentActivity() {

    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val serviceIntent = Intent(this, ProjectionService::class.java).apply {
                action = ProjectionService.ACTION_START_CAPTURE
                putExtra(ProjectionService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ProjectionService.EXTRA_RESULT_DATA, data)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE)
                as? MediaProjectionManager
            if (projectionManager == null) {
                finish()
                return
            }
            captureLauncher.launch(projectionManager.createScreenCaptureIntent())
        }
    }
}
