package io.github.ixivpzz.aidiary.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest

private val DefaultCornerRadius = 12.dp
private const val CONTENT_SCHEME_PREFIX = "content://"
private const val FILE_SCHEME_PREFIX = "file://"
private const val RESOURCE_SCHEME_PREFIX = "android.resource://"

@Composable
fun PhotoThumbnail(
    uri: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = DefaultCornerRadius
) {
    val shape = RoundedCornerShape(cornerRadius)
    val context = LocalContext.current
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (isLocalPhotoUri(uri)) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(uri)
                    .crossfade(false)
                    .build(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Outlined.Image,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun isLocalPhotoUri(uri: String): Boolean {
    val normalized = uri.trim().lowercase()
    return normalized.startsWith(CONTENT_SCHEME_PREFIX) ||
        normalized.startsWith(FILE_SCHEME_PREFIX) ||
        normalized.startsWith(RESOURCE_SCHEME_PREFIX)
}
