package com.copiatexto.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.copiatexto.app.model.Rect2D
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Decoded image result carrying both display bitmap dimensions and metadata.
 */
data class LoadedImage(
    val bitmap: Bitmap,
    val originalWidth: Int,
    val originalHeight: Int,
    val mimeType: String?
)

/**
 * Opens photos and screenshots via Android Photo Picker or shared content URIs.
 * - Reads dimensions before decoding to bound memory usage.
 * - Applies EXIF orientation once (including camera mirror/flip tags).
 * - Provides non-destructive rotate, crop, and contrast-enhancement helpers.
 */
class ImageSource(private val context: Context) {

    suspend fun loadBitmap(
        uri: Uri,
        maxDimensionPx: Int = DEFAULT_MAX_DECODE_DIM
    ): Result<LoadedImage> = withContext(Dispatchers.IO) {
        runCatching {
            val mimeType = context.contentResolver.getType(uri)

            // 1. Read bounds only first
            val boundsOptions = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            } ?: error("No se pudo abrir la imagen. Comparte una copia JPEG o PNG.")

            if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
                error("Formato no compatible. Comparte una copia JPEG o PNG desde Galería.")
            }

            // 2. Compute power-of-two sample size to keep memory bounded
            val sampleSize = computeInSampleSize(
                boundsOptions.outWidth,
                boundsOptions.outHeight,
                maxDimensionPx
            )

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }

            val rawBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: error("No se pudo decodificar la imagen. Si es HEIC o está en la nube, descárgala primero o comparte una copia JPEG.")

            // 3. Apply EXIF orientation once (including mirror/flip transforms)
            val orientation = readExifOrientation(uri)
            val orientedBitmap = applyExifOrientation(rawBitmap, orientation)
            if (orientedBitmap !== rawBitmap) {
                rawBitmap.recycle()
            }

            LoadedImage(
                bitmap = orientedBitmap,
                originalWidth = orientedBitmap.width,
                originalHeight = orientedBitmap.height,
                mimeType = mimeType
            )
        }
    }

    /**
     * Generates a small thumbnail bitmap for the multi-page screen so full images
     * do not need to remain loaded simultaneously.
     */
    fun createThumbnail(source: Bitmap, maxEdgePx: Int = 240): Bitmap {
        val maxSide = max(source.width, source.height)
        if (maxSide <= maxEdgePx) return source.copy(Bitmap.Config.ARGB_8888, false)
        val scale = maxEdgePx.toFloat() / maxSide.toFloat()
        val targetW = max(1, (source.width * scale).roundToInt())
        val targetH = max(1, (source.height * scale).roundToInt())
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }

    /**
     * Rotates a bitmap clockwise by [degrees] (typically 90, 180, or 270).
     */
    fun rotateBitmap(source: Bitmap, degrees: Float): Bitmap {
        val normalized = ((degrees % 360f) + 360f) % 360f
        if (normalized == 0f) return source
        val matrix = Matrix().apply { postRotate(normalized) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    /**
     * Crops a region defined in pixel coordinates of [source].
     */
    fun cropBitmap(source: Bitmap, rect: Rect2D): Bitmap {
        val left = rect.left.roundToInt().coerceIn(0, max(0, source.width - 1))
        val top = rect.top.roundToInt().coerceIn(0, max(0, source.height - 1))
        val right = rect.right.roundToInt().coerceIn(left + 1, source.width)
        val bottom = rect.bottom.roundToInt().coerceIn(top + 1, source.height)
        val width = max(1, right - left)
        val height = max(1, bottom - top)
        return Bitmap.createBitmap(source, left, top, width, height)
    }

    /**
     * Creates a temporary high-contrast grayscale copy to improve OCR on glossy labels,
     * reflections, or faint receipt ink without altering the original image.
     */
    fun enhanceContrast(source: Bitmap, contrast: Float = 1.45f, brightness: Float = -24f): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val gray = ColorMatrix().apply { setSaturation(0f) }
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, brightness,
                0f, contrast, 0f, 0f, brightness,
                0f, 0f, contrast, 0f, brightness,
                0f, 0f, 0f, 1f, 0f
            )
        )
        gray.postConcat(contrastMatrix)
        paint.colorFilter = ColorMatrixColorFilter(gray)
        canvas.drawBitmap(source, 0f, 0f, paint)
        return out
    }

    /**
     * Re-opens the original URI at full resolution (bounded safely) and crops [normalizedArea]
     * so small label text can be re-read at maximum sharpness.
     */
    suspend fun cropFromOriginalUri(
        uri: Uri,
        normalizedRectInOriented: Rect2D
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        runCatching {
            val loaded = loadBitmap(uri, maxDimensionPx = FULL_RES_CROP_MAX_DIM).getOrThrow()
            val pixelRect = Rect2D(
                left = normalizedRectInOriented.left * loaded.bitmap.width,
                top = normalizedRectInOriented.top * loaded.bitmap.height,
                right = normalizedRectInOriented.right * loaded.bitmap.width,
                bottom = normalizedRectInOriented.bottom * loaded.bitmap.height
            )
            val cropped = cropBitmap(loaded.bitmap, pixelRect)
            if (cropped !== loaded.bitmap) {
                loaded.bitmap.recycle()
            }
            cropped
        }
    }

    private fun readExifOrientation(uri: Uri): Int {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun computeInSampleSize(width: Int, height: Int, maxDimension: Int): Int {
        var inSampleSize = 1
        val maxSide = max(width, height)
        if (maxSide > maxDimension) {
            val halfMax = maxSide / 2
            while (halfMax / inSampleSize >= maxDimension) {
                inSampleSize *= 2
            }
        }
        return max(1, inSampleSize)
    }

    companion object {
        const val DEFAULT_MAX_DECODE_DIM = 2560
        const val FULL_RES_CROP_MAX_DIM = 4096
    }
}
