package com.hypershutter.camera.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypershutter.camera.model.CameraFormatters
import com.hypershutter.camera.model.SavedPhoto
import com.hypershutter.camera.ui.theme.HyperColors
import com.hypershutter.camera.ui.theme.MonoStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun GalleryScreen(
    photos: List<SavedPhoto>,
    onReadExif: (Uri) -> Map<String, String>,
    onDelete: (SavedPhoto) -> Unit,
    onClose: () -> Unit
) {
    var selectedPhoto by remember { mutableStateOf<SavedPhoto?>(null) }
    val context = LocalContext.current

    if (selectedPhoto != null) {
        val current = selectedPhoto!!
        PhotoDetailViewer(
            photo = current,
            onReadExif = onReadExif,
            onShare = { sharePhoto(context, current) },
            onDelete = {
                onDelete(current)
                selectedPhoto = null
            },
            onBack = { selectedPhoto = null }
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HyperColors.Obsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = HyperColors.TextPrimary)
            }
            Column {
                Text(
                    text = "HYPERSHUTTER ARCHIVE",
                    style = MonoStyle.copy(fontSize = 10.sp, letterSpacing = 1.4.sp, color = HyperColors.Amber, fontWeight = FontWeight.Bold)
                )
                Text(
                    text = "${photos.size} Long Exposure Captures",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = HyperColors.TextPrimary
                )
            }
        }

        if (photos.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        tint = HyperColors.TextMuted,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("No captures yet", fontSize = 15.sp, color = HyperColors.TextSecondary)
                    Text(
                        "Photos save to Pictures/HyperShutter",
                        style = MonoStyle.copy(fontSize = 11.sp, color = HyperColors.TextMuted)
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(photos, key = { it.id }) { photo ->
                    GalleryThumbnailTile(photo = photo, onClick = { selectedPhoto = photo })
                }
            }
        }
    }
}

@Composable
private fun GalleryThumbnailTile(photo: SavedPhoto, onClick: () -> Unit) {
    val context = LocalContext.current
    var bitmap by remember(photo.uri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(photo.uri) {
        bitmap = withContext(Dispatchers.IO) {
            decodeSampledBitmapFromUri(context, photo.uri, 360)
        }
    }

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(HyperColors.SurfaceDark)
            .border(0.75.dp, HyperColors.BorderHairline, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = photo.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        val tag = when {
            photo.displayName.endsWith(".dng", ignoreCase = true) -> "DNG"
            photo.displayName.contains("_ASTRO_") -> "ASTRO"
            photo.displayName.contains("_TRAILS_") -> "TRAILS"
            photo.displayName.contains("_SILKY_") -> "SILKY"
            photo.displayName.contains("_MOTION_") -> "MOTION"
            else -> "RAW"
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(4.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(HyperColors.GlassPanel)
                .padding(horizontal = 5.dp, vertical = 2.dp)
        ) {
            Text(
                text = tag,
                style = MonoStyle.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold, color = HyperColors.Amber)
            )
        }
    }
}

@Composable
private fun PhotoDetailViewer(
    photo: SavedPhoto,
    onReadExif: (Uri) -> Map<String, String>,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var bitmap by remember(photo.uri) { mutableStateOf<Bitmap?>(null) }
    var exifMap by remember(photo.uri) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var showInfo by remember { mutableStateOf(false) }

    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(photo.uri) {
        withContext(Dispatchers.IO) {
            val bmp = decodeSampledBitmapFromUri(context, photo.uri, 1600)
            val exif = onReadExif(photo.uri)
            withContext(Dispatchers.Main) {
                bitmap = bmp
                exifMap = exif
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HyperColors.Obsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = HyperColors.TextPrimary)
            }
            Text(
                text = photo.displayName,
                maxLines = 1,
                style = MonoStyle.copy(fontSize = 11.sp, color = HyperColors.TextSecondary),
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
            )
            Row {
                IconButton(onClick = { showInfo = !showInfo }) {
                    Icon(
                        Icons.Rounded.Info,
                        contentDescription = "EXIF Info",
                        tint = if (showInfo) HyperColors.Amber else HyperColors.TextPrimary
                    )
                }
                IconButton(onClick = onShare) {
                    Icon(Icons.Rounded.Share, contentDescription = "Share", tint = HyperColors.TextPrimary)
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = HyperColors.Crimson)
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 6f)
                        scale = nextScale
                        if (nextScale > 1.05f) {
                            offsetX += pan.x
                            offsetY += pan.y
                        } else {
                            offsetX = 0f
                            offsetY = 0f
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = photo.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offsetX,
                            translationY = offsetY
                        )
                )
            } else {
                Text(
                    text = if (photo.displayName.endsWith(".dng", ignoreCase = true)) {
                        "16-bit RAW DNG File (${CameraFormatters.formatFileSize(photo.sizeBytes)})\nOpen in Lightroom / Snapseed via Share"
                    } else {
                        "Loading full-resolution photo..."
                    },
                    style = MonoStyle.copy(fontSize = 12.sp, color = HyperColors.TextSecondary)
                )
            }
        }

        if (showInfo) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(HyperColors.SurfaceDark)
                    .border(1.dp, HyperColors.BorderHairline)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "EXIF TELEMETRY",
                    style = MonoStyle.copy(fontSize = 10.sp, letterSpacing = 1.4.sp, color = HyperColors.Amber, fontWeight = FontWeight.Bold)
                )
                Text(
                    text = "${photo.width}×${photo.height} · ${CameraFormatters.formatFileSize(photo.sizeBytes)} · ${photo.mimeType}",
                    style = MonoStyle.copy(fontSize = 11.sp, color = HyperColors.Cyan)
                )
                exifMap.forEach { (k, v) ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(k, fontSize = 12.sp, color = HyperColors.TextSecondary)
                        Text(v, style = MonoStyle.copy(fontSize = 11.sp, color = HyperColors.TextPrimary))
                    }
                }
            }
        }
    }
}

private fun sharePhoto(context: Context, photo: SavedPhoto) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = photo.mimeType
        putExtra(Intent.EXTRA_STREAM, photo.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share Long Exposure"))
}

fun decodeSampledBitmapFromUri(context: Context, uri: Uri, maxDim: Int): Bitmap? {
    return try {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        var sampleSize = 1
        val longest = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
        while (longest / sampleSize > maxDim * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        }
    } catch (_: Exception) {
        null
    }
}
