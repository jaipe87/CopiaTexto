package com.copiatexto.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.copiatexto.app.model.Rect2D
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Decoded image result carrying both display bitmap dimensions and metadata.
 */
data class LoadedImage(
    val bitmap: Bitmap,
    val originalWidth: Int,
    val originalHeight: Int,
    val mimeType: String?,
    val convertedTempFile: File? = null
)

/**
 * Opens photos and screenshots via Android Photo Picker or shared content URIs.
 * - Automatically decodes and converts HEIC, HEIF, AVIF, WebP, BMP, GIF, and any other
 *   format supported by Android's [ImageDecoder] into a compatible ARGB_8888 bitmap
 *   (with a temporary JPEG cache copy when the source isn't already JPEG/PNG).
 * - Applies EXIF orientation once (including camera mirror/flip tags).
 * - Reads dimensions before decoding to bound memory usage.
 * - Provides non-destructive rotate, crop, and contrast-enhancement helpers.
 */
class ImageSource(private val context: Context) {

    suspend fun loadBitmap(
        uri: Uri,
        maxDimensionPx: Int = DEFAULT_MAX_DECODE_DIM
    ): Result<LoadedImage> = withContext(Dispatchers.IO) {
        runCatching {
            val mimeType = resolveMimeType(uri)
            val isAlreadyStandard = mimeType == "image/jpeg" || mimeType == "image/png"

            // Primary path: Android ImageDecoder (API 29+) natively handles HEIC, HEIF,
            // AVIF, WebP, JPEG, PNG, GIF, BMP and applies EXIF orientation automatically.
            val decodedBitmap = decodeWithImageDecoder(uri, maxDimensionPx)
                ?: decodeWithBitmapFactory(uri, maxDimensionPx)
                ?: error("No se pudo abrir la imagen. Verifica que el archivo esté descargado en el teléfono.")

            // Ensure mutable/software ARGB_8888 bitmap so ML Kit and Compose Canvas always work
            val safeBitmap = if (decodedBitmap.config != Bitmap.Config.ARGB_8888) {
                val copy = decodedBitmap.copy(Bitmap.Config.ARGB_8888, false)
                decodedBitmap.recycle()
                copy
            } else {
                decodedBitmap
            }

            // Convert non-JPEG/PNG sources (e.g. HEIC/HEIF from Samsung Galaxy or iPhone)
            // into a temporary JPEG copy in app cache for reliable re-reads/crops during session.
            val tempJpeg = if (!isAlreadyStandard) {
                writeTempJpeg(safeBitmap)
            } else {
                null
            }

            LoadedImage(
                bitmap = safeBitmap,
                originalWidth = safeBitmap.width,
                originalHeight = safeBitmap.height,
                mimeType = if (tempJpeg != null) "image/jpeg" else mimeType,
                convertedTempFile = tempJpeg
            )
        }
    }

    /**
     * Deletes all temporary JPEG copies created from HEIC/HEIF/non-standard images.
     */
    fun clearConvertedTempFiles() {
        try {
            val dir = File(context.cacheDir, CONVERTED_CACHE_DIR)
            if (dir.exists()) {
                dir.deleteRecursively()
            }
        } catch (_: Exception) {
        }
    }

    private fun resolveMimeType(uri: Uri): String? {
        val resolverType = context.contentResolver.getType(uri)?.lowercase()
        if (!resolverType.isNullOrBlank() && resolverType != "application/octet-stream") {
            return resolverType
        }
        val fileName = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty()

        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "heic" -> "image/heic"
            "heif" -> "image/heif"
            "avif" -> "image/avif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "gif" -> "image/gif"
            else -> resolverType
        }
    }

    private fun decodeWithImageDecoder(uri: Uri, maxDimensionPx: Int): Bitmap? {
        return try {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val width = info.size.width
                val height = info.size.height
                val maxSide = max(width, height)
                if (maxSide > maxDimensionPx && maxSide > 0) {
                    val scale = maxDimensionPx.toFloat() / maxSide.toFloat()
                    val targetW = max(1, (width * scale).roundToInt())
                    val targetH = max(1, (height * scale).roundToInt())
                    decoder.setTargetSize(targetW, targetH)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeWithBitmapFactory(uri: Uri, maxDimensionPx: Int): Bitmap? {
        return try {
            val boundsOptions = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            } ?: return null

            if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
                return null
            }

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
            } ?: return null

            val orientation = readExifOrientation(uri)
            val orientedBitmap = applyExifOrientation(rawBitmap, orientation)
            if (orientedBitmap !== rawBitmap) {
                rawBitmap.recycle()
            }
            orientedBitmap
        } catch (_: Exception) {
            null
        }
    }

    private fun writeTempJpeg(bitmap: Bitmap): File? {
        return try {
            val dir = File(context.cacheDir, CONVERTED_CACHE_DIR).apply { mkdirs() }
            val file = File(dir, "converted_${UUID.randomUUID()}.jpg")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            file
        } catch (_: Exception) {
            null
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
        private const val CONVERTED_CACHE_DIR = "converted_images"
    }
}
