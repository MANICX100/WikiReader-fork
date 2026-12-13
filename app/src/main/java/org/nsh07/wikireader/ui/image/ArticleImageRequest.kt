package org.nsh07.wikireader.ui.image

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Scale
import org.nsh07.wikireader.data.WikiPhoto

internal const val CARD_SIZE = 1280
internal const val VIEWER_SIZE = 1920

// Keep Wikimedia's encoded filename, format suffix and query parameters intact.
private val thumbnailWidth = Regex("""/\d+px-(?=[^/]+$)""")

internal fun WikiPhoto.displaySource(thumbnail: WikiPhoto?, maxSide: Int): String {
    if (width <= maxSide || thumbnail == null) return source
    if (thumbnail.width >= maxSide) return thumbnail.source
    val url = thumbnail.source
    if ("/thumb/" !in url) return source
    val widthPrefix = thumbnailWidth.find(url.substringBefore('?')) ?: return source
    return url.replaceRange(widthPrefix.range, "/${maxSide}px-")
}

// AsyncImagePainter has no layout constraints here. Bound both axes, even on fallback
// to the original file, so a large image cannot require a full-resolution bitmap.
internal fun articleImageRequest(context: Context, source: String?, maxSide: Int) =
    ImageRequest.Builder(context)
        .data(source)
        .size(maxSide)
        .scale(Scale.FIT)
        .crossfade(true)
        .build()

@Composable
internal fun rememberArticlePainter(
    photo: WikiPhoto?,
    thumbnail: WikiPhoto?,
    maxSide: Int
): AsyncImagePainter {
    val context = LocalContext.current
    var source by remember(photo, thumbnail, maxSide) {
        mutableStateOf(photo?.displaySource(thumbnail, maxSide))
    }
    return rememberAsyncImagePainter(
        model = remember(context, source, maxSide) { articleImageRequest(context, source, maxSide) },
        contentScale = ContentScale.Crop,
        onError = { source = photo?.source }
    )
}
