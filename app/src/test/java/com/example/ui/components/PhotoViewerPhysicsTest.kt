package com.example.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoViewerPhysicsTest {

    private val width = 1000f
    private val flick = 600f

    private fun step(
        offsetX: Float,
        velocityX: Float = 0f,
        canNext: Boolean = true,
        canPrev: Boolean = true
    ) = PhotoViewerPhysics.pageStep(offsetX, velocityX, width, flick, canNext, canPrev)

    @Test
    fun shortSlowDragStaysOnTheCurrentPhoto() {
        assertEquals(0, step(offsetX = -200f))
        assertEquals(0, step(offsetX = 200f))
    }

    @Test
    fun dragPastThirtyPercentOfWidthChangesPhoto() {
        assertEquals(1, step(offsetX = -301f))
        assertEquals(-1, step(offsetX = 301f))
    }

    @Test
    fun quickFlickAdvancesEvenWhenTheDragIsShort() {
        assertEquals(1, step(offsetX = -50f, velocityX = -900f))
        assertEquals(-1, step(offsetX = 50f, velocityX = 900f))
    }

    @Test
    fun slowVelocityDoesNotCountAsAFlick() {
        assertEquals(0, step(offsetX = -50f, velocityX = -100f))
    }

    @Test
    fun noNextPhotoPastTheLastOne() {
        assertEquals(0, step(offsetX = -500f, velocityX = -2000f, canNext = false))
    }

    @Test
    fun noPreviousPhotoBeforeTheFirstOne() {
        assertEquals(0, step(offsetX = 500f, velocityX = 2000f, canPrev = false))
    }

    @Test
    fun downwardReleasePastOneHundredPixelsDismisses() {
        assertTrue(PhotoViewerPhysics.shouldDismiss(101f, 0f, 100f, 1200f))
        assertFalse(PhotoViewerPhysics.shouldDismiss(99f, 0f, 100f, 1200f))
    }

    @Test
    fun fastDownwardFlickDismissesEvenWhenShort() {
        assertTrue(PhotoViewerPhysics.shouldDismiss(10f, 1500f, 100f, 1200f))
        assertFalse(PhotoViewerPhysics.shouldDismiss(10f, 300f, 100f, 1200f))
    }
}
