package com.bomore.reader.ui.reader

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfReaderScreen(
    title: String,
    uriString: String,
    initialPage: Int,
    initialScrollOffset: Int = 0,
    onProgressChanged: (page: Int, scrollOffset: Int) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pageCount by remember { mutableIntStateOf(0) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var pfd by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var renderer by remember { mutableStateOf<PdfRenderer?>(null) }
    val renderMutex = remember { Mutex() }
    val bitmapCache = remember { LruCache<Int, Bitmap>(12) }
    var showShareDialog by remember { mutableStateOf(false) }

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialPage.coerceAtLeast(0),
        initialFirstVisibleItemScrollOffset = initialScrollOffset.coerceAtLeast(0)
    )
    val currentVisiblePage by remember { derivedStateOf { listState.firstVisibleItemIndex } }
    val currentScrollOffset by remember { derivedStateOf { listState.firstVisibleItemScrollOffset } }

    LaunchedEffect(currentVisiblePage, currentScrollOffset) {
        if (pageCount > 0) {
            onProgressChanged(currentVisiblePage, currentScrollOffset)
        }
    }

    DisposableEffect(uriString) {
        try {
            val uri = Uri.parse(uriString)
            val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
                ?: error("File PDF tidak dapat dibuka")
            val pdfRenderer = PdfRenderer(descriptor)
            pfd = descriptor
            renderer = pdfRenderer
            pageCount = pdfRenderer.pageCount
        } catch (e: Exception) {
            errorMsg = e.message ?: "Gagal membuka PDF"
        }

        onDispose {
            bitmapCache.evictAll()
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 3.5f)
        offset = if (scale > 1f) offset + panChange else Offset.Zero
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (pageCount > 0) {
                            Text(
                                text = "Halaman ${currentVisiblePage + 1} dari $pageCount",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Kembali")
                    }
                },
                actions = {
                    IconButton(onClick = { showShareDialog = true }) {
                        Icon(Icons.Default.Share, contentDescription = "Bagikan PDF")
                    }
                }
            )
        },
        bottomBar = {
            if (pageCount > 0) {
                Surface(tonalElevation = 3.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = {
                                if (currentVisiblePage > 0) {
                                    scope.launch { listState.animateScrollToItem(currentVisiblePage - 1) }
                                }
                            },
                            enabled = currentVisiblePage > 0
                        ) {
                            Icon(Icons.Default.ArrowBack, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Back")
                        }
                        Text(
                            text = "Hal ${currentVisiblePage + 1} / $pageCount",
                            style = MaterialTheme.typography.labelMedium
                        )
                        TextButton(
                            onClick = {
                                if (currentVisiblePage < pageCount - 1) {
                                    scope.launch { listState.animateScrollToItem(currentVisiblePage + 1) }
                                }
                            },
                            enabled = currentVisiblePage < pageCount - 1
                        ) {
                            Text("Next")
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.Default.ArrowForward, contentDescription = null)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .transformable(state = transformState)
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y
                )
        ) {
            when {
                errorMsg != null -> {
                    Text(
                        text = errorMsg.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                    )
                }

                pageCount == 0 -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                else -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(pageCount) { index ->
                            PdfPageItem(
                                pageIndex = index,
                                renderer = renderer,
                                mutex = renderMutex,
                                cache = bitmapCache
                            )
                        }
                    }
                }
            }
        }
    }

    if (showShareDialog) {
        AlertDialog(
            onDismissRequest = { showShareDialog = false },
            icon = { Icon(Icons.Default.Share, contentDescription = null) },
            title = { Text("Bagikan PDF") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showShareDialog = false
                                scope.launch { sharePdfToTarget(context, uriString, title, ShareTarget.WHATSAPP) }
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Chat, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text("Kirim ke WhatsApp", style = MaterialTheme.typography.bodyLarge)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showShareDialog = false
                                scope.launch { sharePdfToTarget(context, uriString, title, ShareTarget.EMAIL) }
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Email, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text("Kirim ke Email", style = MaterialTheme.typography.bodyLarge)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showShareDialog = false
                                scope.launch { sharePdfToTarget(context, uriString, title, ShareTarget.OTHER) }
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text("Aplikasi Lainnya", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showShareDialog = false }) {
                    Text("Batal")
                }
            }
        )
    }
}

private enum class ShareTarget {
    WHATSAPP,
    EMAIL,
    OTHER
}

private suspend fun sharePdfToTarget(
    context: Context,
    uriString: String,
    title: String,
    target: ShareTarget
) {
    val shareUri = withContext(Dispatchers.IO) {
        runCatching {
            val sourceUri = Uri.parse(uriString)
            val sharedDir = File(context.cacheDir, "shared_pdfs").apply { mkdirs() }
            val safeName = title.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .let { if (it.endsWith(".pdf", ignoreCase = true)) it else "$it.pdf" }
            val outFile = File(sharedDir, safeName)
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                outFile.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Gagal membaca file PDF")
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        }.getOrNull()
    }

    if (shareUri == null) {
        Toast.makeText(context, "Gagal menyiapkan file PDF untuk dibagikan", Toast.LENGTH_SHORT).show()
        return
    }

    val baseIntent = Intent(Intent.ACTION_SEND).apply {
        type = "application/pdf"
        putExtra(Intent.EXTRA_STREAM, shareUri)
        putExtra(Intent.EXTRA_SUBJECT, title)
        clipData = ClipData.newUri(context.contentResolver, title, shareUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    when (target) {
        ShareTarget.WHATSAPP -> {
            val waPackages = listOf("com.whatsapp", "com.whatsapp.w4b")
            val launched = waPackages.any { pkg ->
                val waIntent = Intent(baseIntent).setPackage(pkg)
                runCatching {
                    context.startActivity(waIntent)
                    true
                }.getOrDefault(false)
            }
            if (!launched) {
                Toast.makeText(context, "WhatsApp tidak ditemukan, membuka pilihan aplikasi", Toast.LENGTH_SHORT).show()
                context.startActivity(Intent.createChooser(baseIntent, "Bagikan PDF"))
            }
        }

        ShareTarget.EMAIL -> {
            val emailIntent = Intent(baseIntent).apply {
                type = "message/rfc822"
                putExtra(Intent.EXTRA_TEXT, "Terlampir dokumen PDF: $title")
            }
            runCatching {
                context.startActivity(Intent.createChooser(emailIntent, "Kirim PDF via Email"))
            }.onFailure {
                context.startActivity(Intent.createChooser(baseIntent, "Kirim PDF via Email"))
            }
        }

        ShareTarget.OTHER -> {
            context.startActivity(Intent.createChooser(baseIntent, "Bagikan PDF"))
        }
    }
}

@Composable
private fun PdfPageItem(
    pageIndex: Int,
    renderer: PdfRenderer?,
    mutex: Mutex,
    cache: LruCache<Int, Bitmap>
) {
    var bitmap by remember(pageIndex) { mutableStateOf(cache.get(pageIndex)) }

    LaunchedEffect(pageIndex, renderer) {
        if (bitmap == null && renderer != null) {
            val rendered = withContext(Dispatchers.IO) {
                mutex.withLock {
                    cache.get(pageIndex) ?: runCatching {
                        renderer.openPage(pageIndex).use { page ->
                            val targetWidth = 1200
                            val targetHeight = (targetWidth.toFloat() * page.height / page.width).toInt()
                                .coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            cache.put(pageIndex, bmp)
                            bmp
                        }
                    }.getOrNull()
                }
            }
            bitmap = rendered
        }
    }

    Surface(
        tonalElevation = 2.dp,
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Halaman ${pageIndex + 1}",
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(bmp.width.toFloat() / bmp.height.toFloat())
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}
