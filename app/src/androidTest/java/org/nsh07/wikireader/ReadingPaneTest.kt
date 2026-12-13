package org.nsh07.wikireader

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test
import org.nsh07.wikireader.ui.readingPane

class ReadingPaneTest {
    private val size = IntSize(1800, 1200)

    @Test
    fun bookPostureAvoidsVerticalHinge() {
        val hinge = Rect(800f, 0f, 820f, 1200f)
        assertEquals(Rect(820f, 0f, 1800f, 1200f), readingPane(size, hinge, true))
    }

    @Test
    fun tabletopPostureUsesTopHalfWhenPanesAreEqual() {
        val hinge = Rect(0f, 590f, 1800f, 610f)
        assertEquals(Rect(0f, 0f, 1800f, 590f), readingPane(size, hinge, false))
    }
}
