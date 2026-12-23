package com.copiatexto.app.engine

import com.copiatexto.app.model.PointF2D
import com.copiatexto.app.model.Rect2D
import org.junit.Assert.assertEquals
import org.junit.Test

class CoordinateTransformTest {

    @Test
    fun `round trip image to view and back preserves point under zoom and pan`() {
        val transform = CoordinateTransform(
            imageWidth = 1080f,
            imageHeight = 2400f,
            viewWidth = 1080f,
            viewHeight = 2200f,
            zoom = 2.5f,
            panX = -140f,
            panY = 85f
        )

        val original = PointF2D(412f, 960f)
        val viewPt = transform.imageToView(original)
        val back = transform.viewToImage(viewPt)

        assertEquals(original.x, back.x, 0.01f)
        assertEquals(original.y, back.y, 0.01f)
    }

    @Test
    fun `imageToViewRect and viewToImageRect invert accurately`() {
        val transform = CoordinateTransform(
            imageWidth = 1200f,
            imageHeight = 900f,
            viewWidth = 1080f,
            viewHeight = 1920f,
            zoom = 1.8f,
            panX = 32f,
            panY = -50f
        )

        val rect = Rect2D(100f, 200f, 540f, 340f)
        val viewRect = transform.imageToViewRect(rect)
        val roundTrip = transform.viewToImageRect(viewRect)

        assertEquals(rect.left, roundTrip.left, 0.01f)
        assertEquals(rect.top, roundTrip.top, 0.01f)
        assertEquals(rect.right, roundTrip.right, 0.01f)
        assertEquals(rect.bottom, roundTrip.bottom, 0.01f)
    }
}
