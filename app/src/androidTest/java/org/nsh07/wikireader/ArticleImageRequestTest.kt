package org.nsh07.wikireader

import androidx.test.platform.app.InstrumentationRegistry
import coil3.size.Scale
import coil3.size.Size
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.nsh07.wikireader.data.WikiPhoto
import org.nsh07.wikireader.ui.image.CARD_SIZE
import org.nsh07.wikireader.ui.image.VIEWER_SIZE
import org.nsh07.wikireader.ui.image.articleImageRequest
import org.nsh07.wikireader.ui.image.displaySource

class ArticleImageRequestTest {
    private val original = WikiPhoto("https://upload.wikimedia.org/earth.jpg", 12261, 12261)
    private val path = "https://thumb.wikimedia.org/wikipedia/commons/thumb/2/2d/Earth.jpg/"
    private val thumbnail = WikiPhoto("${path}330px-Earth.jpg?utm_source=en.wikipedia.org", 320, 320)

    @Test
    fun usesDisplayWidthEvenWhenServerRoundedTheThumbnailSize() {
        assertEquals(
            "${path}1920px-Earth.jpg?utm_source=en.wikipedia.org",
            original.displaySource(thumbnail, VIEWER_SIZE)
        )
        assertEquals(
            "${path}1280px-Earth.jpg?utm_source=en.wikipedia.org",
            original.displaySource(thumbnail, CARD_SIZE)
        )
    }

    @Test
    fun preservesSmallOriginalsAndHandlesMissingOrUnrecognizedThumbnails() {
        val small = original.copy(width = 800, height = 600)
        assertEquals(small.source, small.displaySource(thumbnail, CARD_SIZE))
        assertEquals(original.source, original.displaySource(null, VIEWER_SIZE))
        val unknown = thumbnail.copy(source = "${path}Earth.jpg")
        assertEquals(original.source, original.displaySource(unknown, VIEWER_SIZE))
    }

    @Test
    fun boundsOriginalDecodingForFallbackAndFullScreen() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (limit in listOf(CARD_SIZE, VIEWER_SIZE)) {
            val request = articleImageRequest(context, original.source, limit)
            assertEquals(Size(limit, limit), request.sizeResolver.size())
            assertEquals(Scale.FIT, request.scale)
        }
    }
}
