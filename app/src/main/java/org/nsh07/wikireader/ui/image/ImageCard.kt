package org.nsh07.wikireader.ui.image

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.nsh07.wikireader.data.WikiPhoto
import org.nsh07.wikireader.ui.theme.WRShapeDefaults.cardShape

/**
 * Composable for displaying a Wikipedia image with its associated text
 *
 * Displays an [androidx.compose.foundation.Image] composable fetched from a URI with a
 * [androidx.compose.material3.CircularWavyProgressIndicator] while the image is loading, with the
 * image title and description at the bottom of a card.
 *
 * @param photo A (nullable) WikiPhoto object. The image url and aspect ratio are provided by this
 * object
 */

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun SharedTransitionScope.ImageCard(
    photo: WikiPhoto?,
    thumbnail: WikiPhoto?,
    title: String,
    showPhoto: Boolean,
    background: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (photo == null || !showPhoto || photo.width <= 0 || photo.height <= 0) return

    val maxHeight = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp() * 0.6f
    }
    val maxWidth = minOf(720.dp, maxHeight * (photo.width.toFloat() / photo.height))
    val contentScale = ContentScale.Fit
    val painter = rememberArticlePainter(photo, thumbnail, CARD_SIZE)
    val painterState by painter.state.collectAsStateWithLifecycle()

    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceContainer),
        shape = cardShape,
        modifier = modifier
            .padding(horizontal = 16.dp)
            .widthIn(max = maxWidth)
            .fillMaxWidth()
    ) {
        PageImage(
            photo = photo,
            photoDesc = title,
            painter = painter,
            painterState = painterState,
            contentScale = contentScale,
            background = background,
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
        )
    }
}
