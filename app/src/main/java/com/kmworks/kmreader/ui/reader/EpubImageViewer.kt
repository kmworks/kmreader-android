package com.kmworks.kmreader.ui.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.epub.EpubImageTarget
import com.kmworks.kmreader.core.epub.EpubResource
import com.kmworks.kmreader.core.image.BundledImageDecoder
import com.kmworks.kmreader.ui.components.AppModalDialog
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Long-press menu for a page image (view / save).
 *
 * Deliberately the same shape as the DIVINA reader's long-press menu ([ReaderPageMenuSheet]):
 * a modal card with plain text rows, so the two readers' image actions read as one feature.
 */
@Composable
internal fun EpubImageMenuDialog(
    target: EpubImageTarget,
    onView: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val fallbackTitle = stringResource(R.string.epub_image_menu_title)
    val title = target.alt.ifBlank { target.fileName.ifBlank { fallbackTitle } }
    AppModalDialog(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.padding(bottom = 24.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            ImageMenuRow(
                label = stringResource(R.string.epub_image_view),
                onClick = {
                    onDismiss()
                    onView()
                },
            )
            ImageMenuRow(
                label = stringResource(R.string.epub_image_save),
                onClick = {
                    onDismiss()
                    onSave()
                },
            )
        }
    }
}

@Composable
private fun ImageMenuRow(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * Full-screen image viewer.
 *
 * The image is decoded from the same [EpubResource] the page was painted from, so an offline book
 * works and no second URL scheme has to exist. Paged EPUB has no pinch zoom of its own (the page
 * pixel maths is vw-based and zoom would desync it), which is why this viewer carries the zoom:
 * double-tap toggles 1x/2.5x about the tapped point, pinch goes to 5x, drag pans inside the
 * painted bounds, and a single tap at 1x closes.
 */
@Composable
internal fun EpubImageViewerDialog(
    target: EpubImageTarget,
    fetchResource: (href: String) -> EpubResource?,
    onDismiss: () -> Unit,
) {
    var bitmap by remember(target.href) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(target.href) { mutableStateOf(false) }
    LaunchedEffect(target.href) {
        val decoded = withContext(Dispatchers.IO) {
            fetchResource(target.href)?.let { decodeForViewer(it.data) }
        }
        if (decoded != null) bitmap = decoded.asImageBitmap() else failed = true
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            val image = bitmap
            when {
                image != null -> ZoomableImage(
                    image = image,
                    // The alt text is the only description of the plate a screen reader has.
                    contentDescription = target.alt.ifBlank { null },
                    onDismiss = onDismiss,
                )
                failed -> Text(
                    text = stringResource(R.string.epub_image_load_failed),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
                else -> CircularProgressIndicator(color = Color.White)
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.epub_image_viewer_close),
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun ZoomableImage(
    image: ImageBitmap,
    contentDescription: String?,
    onDismiss: () -> Unit,
) {
    var scale by remember(image) { mutableFloatStateOf(1f) }
    var offset by remember(image) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }

    // Pan bounds: the overflow of the painted (fit) image at the current scale, per axis, so the
    // image can never be dragged off into empty space and back — the classic viewer rubber-band
    // that leaves the user staring at black.
    fun boundsAt(s: Float): Pair<Float, Float> {
        if (s <= 1f || viewport.width <= 0 || viewport.height <= 0) return 0f to 0f
        val fit = min(
            viewport.width / image.width.toFloat(),
            viewport.height / image.height.toFloat(),
        )
        val spanX = image.width * fit * s - viewport.width
        val spanY = image.height * fit * s - viewport.height
        return max(spanX / 2f, 0f) to max(spanY / 2f, 0f)
    }

    fun clamp(raw: Offset, s: Float): Offset {
        val (boundX, boundY) = boundsAt(s)
        return Offset(raw.x.coerceIn(-boundX, boundX), raw.y.coerceIn(-boundY, boundY))
    }

    // Zoom about a focal point in viewport coordinates: the content under the fingers (or under
    // the double-tap) keeps its place, which is what makes a pinch feel attached to the image.
    fun zoomTo(target: Float, focal: Offset, extraPan: Offset) {
        val next = target.coerceIn(1f, 5f)
        val ratio = next / scale
        val center = Offset(viewport.width / 2f, viewport.height / 2f)
        val v = focal - center
        val moved = Offset(
            v.x * (1f - ratio) + offset.x * ratio + extraPan.x,
            v.y * (1f - ratio) + offset.y * ratio + extraPan.y,
        )
        scale = next
        offset = clamp(moved, next)
    }

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { viewport = it }
            .pointerInput(image) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    // `zoom` is the gesture's incremental scale factor for this frame.
                    zoomTo(scale * zoom, centroid, pan)
                }
            }
            .pointerInput(image) {
                detectTapGestures(
                    onTap = { if (scale > 1.01f) reset() else onDismiss() },
                    onDoubleTap = { tap ->
                        if (scale > 1.01f) reset() else zoomTo(2.5f, tap, Offset.Zero)
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = image,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}

/** Detail cap for the viewer: 2560px of the long edge is ~26MB RGBA at 4:3 and still sharp. */
private const val MAX_VIEWER_EDGE_PX = 2560

/**
 * Decodes archive bytes at a bounded size. BitmapFactory reads SVG as nothing at all (there is no
 * vector decoder on the platform), so an SVG plate fails here and the viewer says so instead of
 * spinning forever; saving it still works, since that path copies the bytes untouched.
 */
private fun decodeForViewer(bytes: ByteArray): Bitmap? {
    if (BundledImageDecoder.isSupported(bytes)) {
        return BundledImageDecoder.decode(bytes, MAX_VIEWER_EDGE_PX, MAX_VIEWER_EDGE_PX)
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_VIEWER_EDGE_PX) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) }.getOrNull()
}
