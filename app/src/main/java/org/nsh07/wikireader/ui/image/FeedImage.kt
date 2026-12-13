package org.nsh07.wikireader.ui.image

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FeedImage(
    source: String?,
    modifier: Modifier = Modifier,
    description: String? = null,
    width: Int? = null,
    height: Int? = null,
    loadingIndicator: Boolean,
    background: Boolean,
    colorFilter: ColorFilter? = null
) {
    val context = LocalContext.current
    val painter = rememberAsyncImagePainter(
        model = ImageRequest.Builder(context)
            .data(source)
            .crossfade(true)
            .build(),
        contentScale = ContentScale.Fit,
    )

    val painterState by painter.state.collectAsStateWithLifecycle()

    val frame = (if (width != null && height != null && width > 0 && height > 0)
        modifier.fillMaxWidth().aspectRatio(width.toFloat() / height)
    else modifier.fillMaxSize())
        .background(if (background) Color.White else Color.Transparent)
        .padding(6.dp)

    when (painterState) {
        is AsyncImagePainter.State.Success -> {
            Image(
                painter = painter,
                contentDescription = description,
                contentScale = ContentScale.Fit,
                colorFilter = colorFilter,
                modifier = frame
            )
        }

        is AsyncImagePainter.State.Loading -> {
            Box(
                contentAlignment = Alignment.Center,
                modifier = frame
            ) {
                if (loadingIndicator) LoadingIndicator()
                else CircularWavyProgressIndicator()
            }
        }

        else -> {
            Spacer(
                modifier = frame
            )
        }
    }
}