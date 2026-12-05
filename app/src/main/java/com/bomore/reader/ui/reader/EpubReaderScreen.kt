package com.bomore.reader.ui.reader

import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Palette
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bomore.reader.model.EpubTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpubReaderScreen(
    title: String,
    uriString: String,
    initialChapter: Int,
    initialScrollY: Int,
    initialTheme: EpubTheme,
    initialFontSize: Int,
    onProgressChanged: (chapter: Int, scrollY: Int) -> Unit,
    onThemeChanged: (EpubTheme) -> Unit,
    onFontSizeChanged: (Int) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var book by remember { mutableStateOf<EpubBook?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var chapterIndex by remember { mutableIntStateOf(initialChapter.coerceAtLeast(0)) }
    var pendingRestoreScrollY by remember { mutableIntStateOf(initialScrollY.coerceAtLeast(0)) }
    var latestScrollY by remember { mutableIntStateOf(initialScrollY.coerceAtLeast(0)) }
    var fontSizePx by remember { mutableIntStateOf(initialFontSize) }
    var theme by remember { mutableStateOf(initialTheme) }

    LaunchedEffect(uriString) {
        EpubParser.parse(context, uriString)
            .onSuccess { parsed ->
                book = parsed
                if (chapterIndex >= parsed.chapters.size) {
                    chapterIndex = 0
                }
            }
            .onFailure { err ->
                errorMsg = err.message ?: "Gagal membaca file EPUB"
            }
    }

    LaunchedEffect(chapterIndex) {
        if (book != null) {
            onProgressChanged(chapterIndex, latestScrollY)
        }
    }

    DisposableEffect(uriString) {
        onDispose {
            if (book != null) {
                onProgressChanged(chapterIndex, latestScrollY)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val activeBook = book
                    Column {
                        Text(activeBook?.title ?: title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (activeBook != null && activeBook.chapters.isNotEmpty()) {
                            val ch = activeBook.chapters[chapterIndex]
                            Text(
                                text = "${ch.title} (${chapterIndex + 1}/${activeBook.chapters.size})",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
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
                    IconButton(
                        onClick = {
                            val next = if (fontSizePx >= 26) 14 else fontSizePx + 2
                            fontSizePx = next
                            onFontSizeChanged(next)
                        }
                    ) {
                        Icon(Icons.Default.FormatSize, contentDescription = "Ukuran huruf")
                    }
                    IconButton(
                        onClick = {
                            val values = EpubTheme.entries
                            val nextTheme = values[(theme.ordinal + 1) % values.size]
                            theme = nextTheme
                            onThemeChanged(nextTheme)
                        }
                    ) {
                        Icon(Icons.Default.Palette, contentDescription = "Tema baca")
                    }
                }
            )
        },
        bottomBar = {
            val total = book?.chapters?.size ?: 0
            if (total > 0) {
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
                                if (chapterIndex > 0) {
                                    pendingRestoreScrollY = 0
                                    latestScrollY = 0
                                    chapterIndex--
                                }
                            },
                            enabled = chapterIndex > 0
                        ) {
                            Icon(Icons.Default.ArrowBack, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Back")
                        }
                        Text(
                            text = "${fontSizePx}px • ${theme.label}",
                            style = MaterialTheme.typography.labelMedium
                        )
                        TextButton(
                            onClick = {
                                if (chapterIndex < total - 1) {
                                    pendingRestoreScrollY = 0
                                    latestScrollY = 0
                                    chapterIndex++
                                }
                            },
                            enabled = chapterIndex < total - 1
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

                book == null -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                book!!.chapters.isEmpty() -> {
                    Text(
                        text = "EPUB tidak memiliki bab yang dapat dibaca.",
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                else -> {
                    val chapter = book!!.chapters[chapterIndex]
                    val styledHtml = remember(chapter.htmlContent, fontSizePx, theme) {
                        """
                        <!DOCTYPE html>
                        <html>
                        <head>
                          <meta name="viewport" content="width=device-width, initial-scale=1.0">
                          <style>
                            body {
                              background-color: ${theme.bgHex};
                              color: ${theme.fgHex};
                              font-family: Georgia, serif;
                              font-size: ${fontSizePx}px;
                              line-height: 1.65;
                              padding: 16px 18px 40px 18px;
                              margin: 0;
                              word-wrap: break-word;
                            }
                            img, svg, image {
                              max-width: 100% !important;
                              height: auto !important;
                              display: block;
                              margin: 12px auto;
                            }
                            h1, h2, h3 { line-height: 1.3; }
                          </style>
                        </head>
                        <body>${chapter.htmlContent}</body>
                        </html>
                        """.trimIndent()
                    }

                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = false
                                settings.allowFileAccess = true
                                settings.allowContentAccess = true
                                settings.loadsImagesAutomatically = true
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        val targetY = pendingRestoreScrollY
                                        if (targetY > 0) {
                                            view?.postDelayed({
                                                view.scrollTo(0, targetY)
                                            }, 120)
                                        } else {
                                            view?.scrollTo(0, 0)
                                        }
                                    }
                                }
                                setOnScrollChangeListener { _, _, scrollY, _, _ ->
                                    latestScrollY = scrollY
                                    onProgressChanged(chapterIndex, scrollY)
                                }
                            }
                        },
                        update = { webView ->
                            webView.loadDataWithBaseURL(
                                chapter.baseUrl,
                                styledHtml,
                                "text/html",
                                "UTF-8",
                                null
                            )
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}
