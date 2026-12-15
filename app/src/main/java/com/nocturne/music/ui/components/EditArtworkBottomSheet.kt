package com.nocturne.music.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nocturne.music.designsystem.NocturnePalette
import com.nocturne.music.designsystem.matteSurface
import com.nocturne.music.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditArtworkBottomSheet(
    song: Song,
    onDismiss: () -> Unit,
    onSaveArtwork: (Bitmap, Boolean, Boolean) -> Unit,
    onRemoveArtwork: (Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var applyToAlbum by remember { mutableStateOf(false) }
    var embedInFile by remember { mutableStateOf(false) }
    
    var pickedImageUri by remember { mutableStateOf<Uri?>(null) }
    
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pickedImageUri = uri
        }
    }

    if (pickedImageUri != null) {
        CropImageScreen(
            uri = pickedImageUri!!,
            onCropped = { bitmap ->
                if (bitmap != null) {
                    onSaveArtwork(bitmap, embedInFile, applyToAlbum)
                }
                onDismiss()
            },
            onCancel = { pickedImageUri = null }
        )
    } else {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            containerColor = NocturnePalette.ObsidianSurface,
            scrimColor = Color.Black.copy(alpha = 0.5f),
            dragHandle = null,
            modifier = Modifier.padding(top = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp)
            ) {
                Text(
                    text = "Edit Artwork",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(24.dp))
                
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    ArtworkImage(
                        artworkUri = song.albumArtUri,
                        artworkKey = "${song.id}_${song.customArtworkUpdatedAtMs}",
                        contentDescription = song.title,
                        shape = RoundedCornerShape(12.dp),
                        seedTitle = song.album,
                        iconSize = 48.dp,
                        modifier = Modifier.size(160.dp)
                    )
                }
                
                Spacer(modifier = Modifier.height(32.dp))
                
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .matteSurface(RoundedCornerShape(12.dp))
                        .clickable {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.ImageSearch, contentDescription = null, tint = Color.White)
                    Spacer(modifier = Modifier.width(16.dp))
                    Text("Choose from gallery", color = Color.White, style = MaterialTheme.typography.titleMedium)
                }
                
                Spacer(modifier = Modifier.height(12.dp))
                
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .matteSurface(RoundedCornerShape(12.dp))
                        .clickable {
                            onRemoveArtwork(applyToAlbum)
                            onDismiss()
                        }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, tint = NocturnePalette.CrimsonRose)
                    Spacer(modifier = Modifier.width(16.dp))
                    Text("Remove custom artwork", color = NocturnePalette.CrimsonRose, style = MaterialTheme.typography.titleMedium)
                }
                
                Spacer(modifier = Modifier.height(24.dp))
                
                Text("Options", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
                Spacer(modifier = Modifier.height(12.dp))
                
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Apply to all songs in album", color = Color.White, style = MaterialTheme.typography.bodyLarge)
                    Switch(
                        checked = applyToAlbum,
                        onCheckedChange = { applyToAlbum = it },
                        colors = androidx.compose.material3.SwitchDefaults.colors(
                            checkedThumbColor = androidx.compose.ui.graphics.Color(0xFF0B1A12),
                            checkedTrackColor = com.nocturne.music.designsystem.NocturnePalette.EmeraldGlow,
                            checkedBorderColor = com.nocturne.music.designsystem.NocturnePalette.EmeraldGlow,
                            uncheckedThumbColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.60f),
                            uncheckedTrackColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.12f),
                            uncheckedBorderColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.24f)
                        )
                    )
                }
                
                Spacer(modifier = Modifier.height(8.dp))
                
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Also save into the audio file", color = Color.White, style = MaterialTheme.typography.bodyLarge)
                    Switch(
                        checked = embedInFile,
                        onCheckedChange = { embedInFile = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = androidx.compose.ui.graphics.Color(0xFF0B1A12),
                            checkedTrackColor = com.nocturne.music.designsystem.NocturnePalette.EmeraldGlow,
                            checkedBorderColor = com.nocturne.music.designsystem.NocturnePalette.EmeraldGlow,
                            uncheckedThumbColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.60f),
                            uncheckedTrackColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.12f),
                            uncheckedBorderColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.24f)
                        )
                    )
                }
                
                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }
}

@Composable
fun CropImageScreen(
    uri: Uri,
    onCropped: (Bitmap?) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var cropViewportPx by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    BackHandler(onBack = onCancel)

    LaunchedEffect(uri) {
        scale = 1f
        offset = Offset.Zero
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val maxDecodeDim = 2048
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val source = ImageDecoder.createSource(context.contentResolver, uri)
                    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        val maxSide = maxOf(info.size.width, info.size.height)
                        if (maxSide > maxDecodeDim) {
                            val ratio = maxDecodeDim.toFloat() / maxSide
                            decoder.setTargetSize(
                                (info.size.width * ratio).roundToInt().coerceAtLeast(1),
                                (info.size.height * ratio).roundToInt().coerceAtLeast(1)
                            )
                        }
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        decoder.isMutableRequired = true
                    }
                } else {
                    val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, boundsOpts)
                    }
                    var sampleSize = 1
                    val maxSide = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
                    while (maxSide / sampleSize > maxDecodeDim) {
                        sampleSize *= 2
                    }
                    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, decodeOpts)
                    }
                }
            }.getOrNull()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        val loadedBitmap = bitmap
        if (loadedBitmap != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(loadedBitmap, cropViewportPx) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 5f)
                            scale = newScale
                            val viewport = cropViewportPx.toFloat()
                            if (viewport > 0f) {
                                val baseScale = maxOf(
                                    viewport / loadedBitmap.width.toFloat(),
                                    viewport / loadedBitmap.height.toFloat()
                                )
                                val maxX = (((loadedBitmap.width * baseScale * newScale) - viewport) / 2f).coerceAtLeast(0f)
                                val maxY = (((loadedBitmap.height * baseScale * newScale) - viewport) / 2f).coerceAtLeast(0f)
                                offset = Offset(
                                    x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                    y = (offset.y + pan.y).coerceIn(-maxY, maxY)
                                )
                            } else {
                                offset += pan
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .onSizeChanged { cropViewportPx = it.width }
                ) {
                    Image(
                        bitmap = loadedBitmap.asImageBitmap(),
                        contentDescription = "Artwork crop preview",
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y
                            ),
                        contentScale = ContentScale.Crop
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .border(1.5.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(24.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = onCancel) {
                Text("Cancel", color = Color.White)
            }
            Button(
                enabled = loadedBitmap != null,
                onClick = {
                    val bmp = loadedBitmap ?: return@Button
                    val capturedScale = scale
                    val capturedOffset = offset
                    val viewport = cropViewportPx.toFloat()
                    scope.launch(Dispatchers.IO) {
                        val cropped = runCatching {
                            if (viewport > 0f) {
                                val baseScale = maxOf(
                                    viewport / bmp.width.toFloat(),
                                    viewport / bmp.height.toFloat()
                                )
                                val totalScale = baseScale * capturedScale
                                val rawSide = (viewport / totalScale).roundToInt().coerceIn(1, minOf(bmp.width, bmp.height))
                                val rawLeft = (bmp.width / 2f + (-viewport / 2f - capturedOffset.x) / totalScale).roundToInt()
                                val rawTop = (bmp.height / 2f + (-viewport / 2f - capturedOffset.y) / totalScale).roundToInt()
                                val safeLeft = rawLeft.coerceIn(0, (bmp.width - rawSide).coerceAtLeast(0))
                                val safeTop = rawTop.coerceIn(0, (bmp.height - rawSide).coerceAtLeast(0))
                                Bitmap.createBitmap(bmp, safeLeft, safeTop, rawSide, rawSide)
                            } else {
                                val side = minOf(bmp.width, bmp.height)
                                Bitmap.createBitmap(
                                    bmp,
                                    (bmp.width - side) / 2,
                                    (bmp.height - side) / 2,
                                    side,
                                    side
                                )
                            }
                        }.getOrDefault(bmp)
                        withContext(Dispatchers.Main) {
                            onCropped(cropped)
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color.White)
            ) {
                Text("Save", color = Color.Black)
            }
        }
    }
}
