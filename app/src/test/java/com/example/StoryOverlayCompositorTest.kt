package com.example

import com.example.util.StoryFilterPreset
import com.example.util.StoryOverlayCompositor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryOverlayCompositorTest {

    private val identity = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )

    @Test
    fun everyPresetIsAFull4x5ColourMatrix() {
        // android.graphics.ColorMatrix and Compose ColorMatrix both reject any other size.
        StoryOverlayCompositor.filters.forEach { preset ->
            assertEquals(
                "${preset.label} must supply 20 matrix values",
                20,
                preset.values.size
            )
        }
    }

    @Test
    fun originalPresetIsIdentityAndMarkedOriginal() {
        val original = StoryOverlayCompositor.filters.first()
        assertTrue("first preset must be the untouched frame", original.isOriginal)
        assertEquals(identity.toList(), original.values.toList())
    }

    @Test
    fun onlyTheFirstPresetLeavesColoursAlone() {
        val untouched = StoryOverlayCompositor.filters.filter { it.values.contentEquals(identity) }
        assertEquals(1, untouched.size)
        assertTrue(untouched.single().isOriginal)
    }

    @Test
    fun presetsHaveUniqueLabelsForTheFilterRail() {
        val labels = StoryOverlayCompositor.filters.map(StoryFilterPreset::label)
        assertEquals(labels.size, labels.distinct().size)
    }

    @Test
    fun alphaChannelStaysOpaqueSoFramesNeverBakeTransparent() {
        StoryOverlayCompositor.filters.forEach { preset ->
            val values = preset.values
            // Each of the first three rows takes its alpha coefficient from the last (alpha)
            // row, which is left as a plain pass-through.
            assertEquals("${preset.label} red row alpha", 0f, values[3])
            assertEquals("${preset.label} green row alpha", 0f, values[8])
            assertEquals("${preset.label} blue row alpha", 0f, values[13])
            assertEquals("${preset.label} alpha scale", 1f, values[18])
            assertEquals("${preset.label} alpha offset", 0f, values[19])
        }
    }
}
