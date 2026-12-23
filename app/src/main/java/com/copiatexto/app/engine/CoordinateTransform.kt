package com.copiatexto.app.engine

import com.copiatexto.app.model.PointF2D
import com.copiatexto.app.model.Rect2D
import kotlin.math.max
import kotlin.math.min

/**
 * Bidirectional coordinate transform between original image pixel space and Compose view space.
 * Applies the exact same scale, zoom, pan, and letterbox offsets to both the photo and highlights.
 */
data class CoordinateTransform(
    val imageWidth: Float,
    val imageHeight: Float,
    val viewWidth: Float,
    val viewHeight: Float,
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f
) {
    /** Base fit-center scale before user pinch zoom. */
    val baseScale: Float = if (imageWidth > 0f && imageHeight > 0f && viewWidth > 0f && viewHeight > 0f) {
        min(viewWidth / imageWidth, viewHeight / imageHeight)
    } else {
        1f
    }

    /** Effective rendered scale including user zoom. */
    val totalScale: Float = baseScale * max(1f, zoom)

    /** Top-left offset of the scaled image centered in the viewport, plus user pan. */
    val offsetX: Float = (viewWidth - imageWidth * totalScale) / 2f + panX
    val offsetY: Float = (viewHeight - imageHeight * totalScale) / 2f + panY

    fun imageToView(point: PointF2D): PointF2D = PointF2D(
        x = point.x * totalScale + offsetX,
        y = point.y * totalScale + offsetY
    )

    fun imageToView(x: Float, y: Float): PointF2D = PointF2D(
        x = x * totalScale + offsetX,
        y = y * totalScale + offsetY
    )

    fun viewToImage(point: PointF2D): PointF2D = PointF2D(
        x = if (totalScale > 0f) (point.x - offsetX) / totalScale else point.x,
        y = if (totalScale > 0f) (point.y - offsetY) / totalScale else point.y
    )

    fun viewToImage(x: Float, y: Float): PointF2D = PointF2D(
        x = if (totalScale > 0f) (x - offsetX) / totalScale else x,
        y = if (totalScale > 0f) (y - offsetY) / totalScale else y
    )

    fun imageToViewRect(rect: Rect2D): Rect2D = Rect2D(
        left = rect.left * totalScale + offsetX,
        top = rect.top * totalScale + offsetY,
        right = rect.right * totalScale + offsetX,
        bottom = rect.bottom * totalScale + offsetY
    )

    fun viewToImageRect(rect: Rect2D): Rect2D {
        val p1 = viewToImage(rect.left, rect.top)
        val p2 = viewToImage(rect.right, rect.bottom)
        return Rect2D.fromPoints(p1, p2)
    }

    /**
     * Clamps pan offsets so the zoomed image cannot be dragged completely off-screen.
     */
    fun clampPan(rawPanX: Float, rawPanY: Float): PointF2D {
        val scaledW = imageWidth * totalScale
        val scaledH = imageHeight * totalScale
        val maxPanX = max(0f, (scaledW - viewWidth) / 2f + viewWidth * 0.15f)
        val maxPanY = max(0f, (scaledH - viewHeight) / 2f + viewHeight * 0.15f)
        return PointF2D(
            x = rawPanX.coerceIn(-maxPanX, maxPanX),
            y = rawPanY.coerceIn(-maxPanY, maxPanY)
        )
    }
}
