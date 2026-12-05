package com.bomore.reader.ui.manga

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.bomore.reader.manga.MangaRepository
import com.bomore.reader.model.MangaPage
import com.bomore.reader.model.MangaReadMode
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MangaReaderScreen(
    title: String,
    detailUrl: String,
    preloadedPages: List<MangaPage>? = null,
    initialReadMode: MangaReadMode = MangaReadMode.VERTICAL,
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    repository: MangaRepository,
    onBack: () -> Unit
) {
    var pages by remember { mutableStateOf<List<MangaPage>>(preloadedPages.orEmpty()) }
    var isLoading by remember { mutableStateOf(preloadedPages == null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var verticalMode by remember { mutableStateOf(initialReadMode == MangaReadMode.VERTICAL) }
    var showHud by remember { mutableStateOf(true) }
    val resolvedUrls = remember { mutableStateMapOf<Int, String>() }
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(pageCount = { pages.size })
    var containerWidthPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(detailUrl, preloadedPages) {
        if (preloadedPages != null) {
            pages = preloadedPages
            preloadedPages.forEach { p ->
                if (!p.directImageUrl.isNullOrBlank()) {
                    resolvedUrls[p.index] = p.directImageUrl
                }
            }
            isLoading = false
            return@LaunchedEffect
        }

        isLoading = true
        errorMsg = null
        repository.fetchMangaPages(detailUrl)
            .onSuccess { list ->
                pages = list
                list.forEach { p ->
                    if (!p.directImageUrl.isNullOrBlank()) {
                        resolvedUrls[p.index] = p.directImageUrl
                    }
                }
            }
            .onFailure { err ->
                errorMsg = err.message ?: "Gagal memuat halaman manga"
            }
        isLoading = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { containerWidthPx = it.width.toFloat() }
    ) {
        when {
            isLoading -> {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.White
                )
            }

            errorMsg != null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(errorMsg.orEmpty(), color = Color.White)
                }
            }

            pages.isEmpty() -> {
                Text(
                    "Tidak ada gambar halaman ditemukan.",
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            verticalMode -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { showHud = !showHud })
                        }
                ) {
                    itemsIndexed(pages, key = { _, p -> p.index }) { _, page ->
                        MangaPageView(
                            page = page,
                            resolvedUrl = resolvedUrls[page.index],
                            onResolve = {
                                repository.resolvePageImageUrl(page).onSuccess { url ->
                                    resolvedUrls[page.index] = url
                                }
                            },
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            else -> {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(pages.size, containerWidthPx) {
                            detectTapGestures(
                                onTap = { offset ->
                                    val w = containerWidthPx
                                    if (w > 0f && offset.x < w * 0.30f) {
                                        if (pagerState.currentPage > 0) {
                                            scope.launch {
                                                pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                            }
                                        }
                                    } else if (w > 0f && offset.x > w * 0.70f) {
                                        if (pagerState.currentPage < pages.size - 1) {
                                            scope.launch {
                                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                            }
                                        }
                                    } else {
                                        showHud = !showHud
                                    }
                                }
                            )
                        }
                ) { idx ->
                    val page = pages[idx]
                    ZoomableBox(modifier = Modifier.fillMaxSize()) {
                        MangaPageView(
                            page = page,
                            resolvedUrl = resolvedUrls[page.index],
                            onResolve = {
                                repository.resolvePageImageUrl(page).onSuccess { url ->
                                    resolvedUrls[page.index] = url
                                }
                            },
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showHud,
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = Color.White
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Kembali", tint = Color.White)
                    }
                },
                actions = {
                    if (onToggleFavorite != null) {
                        IconButton(onClick = onToggleFavorite) {
                            Icon(
                                imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Favorite",
                                tint = if (isFavorite) Color(0xFFFF4D6D) else Color.White
                            )
                        }
                    }
                    IconButton(onClick = { verticalMode = !verticalMode }) {
                        Icon(
                            imageVector = if (verticalMode) Icons.Default.SwapHoriz else Icons.Default.SwapVert,
                            contentDescription = "Ganti mode baca",
                            tint = Color.White
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black.copy(alpha = 0.72f)
                )
            )
        }

        if (showHud && pages.isNotEmpty()) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
            ) {
                val statusText = if (verticalMode) {
                    "${pages.size} Halaman • Scroll Vertikal"
                } else {
                    "Hal ${pagerState.currentPage + 1} / ${pages.size} • Geser / Tap Kiri-Kanan"
                }
                Text(
                    text = statusText,
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun MangaPageView(
    page: MangaPage,
    resolvedUrl: String?,
    onResolve: suspend () -> Unit,
    contentScale: ContentScale,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(page.index, resolvedUrl) {
        if (resolvedUrl == null) {
            onResolve()
        }
    }

    if (resolvedUrl == null) {
        Box(
            modifier = modifier.heightIn(min = 240.dp).padding(vertical = 48.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = Color.White)
        }
    } else {
        SubcomposeAsyncImage(
            model = resolvedUrl,
            contentDescription = "Halaman ${page.index + 1}",
            contentScale = contentScale,
            loading = {
                Box(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = Color.White)
                }
            },
            error = {
                Box(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp).padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Gagal memuat halaman ${page.index + 1}",
                        color = Color.White.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            modifier = modifier
        )
    }
}

@Composable
private fun ZoomableBox(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        // Only intercept pinch-zoom (2+ fingers) or pan when already zoomed in,
                        // leaving single-finger horizontal swipes free for HorizontalPager.
                        if (pointerCount >= 2 || scale > 1.01f) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            scale = (scale * zoomChange).coerceIn(1f, 4f)
                            offset = if (scale > 1.01f) offset + panChange else Offset.Zero
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer(
                scaleX = scale,
                scaleY = scale,
                translationX = offset.x,
                translationY = offset.y
            )
    ) {
        content()
    }
}
