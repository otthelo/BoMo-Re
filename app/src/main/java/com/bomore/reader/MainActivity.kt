package com.bomore.reader

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.bomore.reader.data.AppPreferences
import com.bomore.reader.manga.MangaRepository
import com.bomore.reader.model.BookFormat
import com.bomore.reader.model.LocalBook
import com.bomore.reader.model.MangaItem
import com.bomore.reader.model.MangaSource
import com.bomore.reader.network.BypassNetworkClient
import com.bomore.reader.network.BypassVpnService
import com.bomore.reader.network.DohProvider
import com.bomore.reader.ui.library.LibraryScreen
import com.bomore.reader.ui.manga.MangaBrowserScreen
import com.bomore.reader.ui.manga.MangaReaderScreen
import com.bomore.reader.ui.reader.EpubReaderScreen
import com.bomore.reader.ui.reader.PdfReaderScreen
import com.bomore.reader.ui.settings.BypassSettingsScreen
import kotlinx.coroutines.launch
import java.util.UUID

private sealed interface ActiveReader {
    data class Manga(val item: MangaItem) : ActiveReader
    data class Book(val book: LocalBook) : ActiveReader
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                BoMoMainApp(initialViewUri = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data)
            }
        }
    }
}

@Composable
private fun BoMoMainApp(initialViewUri: Uri?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { AppPreferences(context) }
    val mangaRepo = remember { MangaRepository() }

    val sources by prefs.sourcesFlow.collectAsState(initial = AppPreferences.DEFAULT_SOURCES)
    val activeSourceUrl by prefs.activeSourceUrlFlow.collectAsState(initial = AppPreferences.DEFAULT_SOURCES.first().url)
    val books by prefs.booksFlow.collectAsState(initial = emptyList())
    val isDohEnabled by prefs.dohEnabledFlow.collectAsState(initial = true)
    val isDpiBypassEnabled by prefs.dpiBypassFlow.collectAsState(initial = true)
    val dohProvider by prefs.dohProviderFlow.collectAsState(initial = DohProvider.CLOUDFLARE)
    val isVpnActive by BypassVpnService.isRunning.collectAsState()

    // Sync bypass settings to singleton network client
    LaunchedEffect(isDohEnabled, isDpiBypassEnabled, dohProvider) {
        BypassNetworkClient.dohEnabled = isDohEnabled
        BypassNetworkClient.dpiBypassEnabled = isDpiBypassEnabled
        BypassNetworkClient.currentProvider = dohProvider
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var activeReader by remember { mutableStateOf<ActiveReader?>(null) }

    // Manga browser state
    var mangaItems by remember { mutableStateOf<List<MangaItem>>(emptyList()) }
    var mangaLoading by remember { mutableStateOf(false) }
    var mangaError by remember { mutableStateOf<String?>(null) }
    var mangaPage by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }

    fun loadManga(url: String = activeSourceUrl, query: String = searchQuery, page: Int = mangaPage) {
        scope.launch {
            mangaLoading = true
            mangaError = null
            mangaRepo.fetchMangaList(url, query, page)
                .onSuccess { mangaItems = it }
                .onFailure { mangaError = it.message ?: "Gagal terhubung ke $url" }
            mangaLoading = false
        }
    }

    LaunchedEffect(activeSourceUrl) {
        mangaPage = 0
        loadManga(url = activeSourceUrl, query = searchQuery, page = 0)
    }

    // Handle external PDF/EPUB open intent
    LaunchedEffect(initialViewUri) {
        if (initialViewUri != null) {
            val mime = context.contentResolver.getType(initialViewUri).orEmpty()
            val name = queryFileName(context, initialViewUri)
            val format = if (mime.contains("epub") || name.endsWith(".epub", true)) {
                BookFormat.EPUB
            } else {
                BookFormat.PDF
            }
            val newBook = LocalBook(
                id = UUID.randomUUID().toString(),
                title = name,
                uriString = initialViewUri.toString(),
                format = format
            )
            activeReader = ActiveReader.Book(newBook)
        }
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            BypassVpnService.start(context)
        }
    }

    fun toggleVpn() {
        if (isVpnActive) {
            BypassVpnService.stop(context)
        } else {
            val prepareIntent = VpnService.prepare(context)
            if (prepareIntent != null) {
                vpnPermissionLauncher.launch(prepareIntent)
            } else {
                BypassVpnService.start(context)
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val mime = context.contentResolver.getType(uri).orEmpty()
            val name = queryFileName(context, uri)
            val format = if (mime.contains("epub") || name.endsWith(".epub", true)) {
                BookFormat.EPUB
            } else {
                BookFormat.PDF
            }
            val newBook = LocalBook(
                id = UUID.randomUUID().toString(),
                title = name,
                uriString = uri.toString(),
                format = format
            )
            scope.launch {
                val updated = listOf(newBook) + books.filterNot { it.uriString == newBook.uriString }
                prefs.saveBooks(updated)
            }
            activeReader = ActiveReader.Book(newBook)
        }
    }

    // If a reader is open, show full-screen reader
    when (val reader = activeReader) {
        is ActiveReader.Manga -> {
            MangaReaderScreen(
                title = reader.item.title,
                detailUrl = reader.item.detailUrl,
                repository = mangaRepo,
                onBack = { activeReader = null }
            )
            return
        }

        is ActiveReader.Book -> {
            if (reader.book.format == BookFormat.PDF) {
                PdfReaderScreen(
                    title = reader.book.title,
                    uriString = reader.book.uriString,
                    initialPage = reader.book.lastPage,
                    onPageChanged = { page ->
                        scope.launch {
                            val updated = books.map {
                                if (it.id == reader.book.id) it.copy(lastPage = page) else it
                            }
                            prefs.saveBooks(updated)
                        }
                    },
                    onBack = { activeReader = null }
                )
            } else {
                EpubReaderScreen(
                    title = reader.book.title,
                    uriString = reader.book.uriString,
                    initialChapter = reader.book.lastPage,
                    onChapterChanged = { ch ->
                        scope.launch {
                            val updated = books.map {
                                if (it.id == reader.book.id) it.copy(lastPage = ch) else it
                            }
                            prefs.saveBooks(updated)
                        }
                    },
                    onBack = { activeReader = null }
                )
            }
            return
        }

        null -> Unit
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.CollectionsBookmark, contentDescription = null) },
                    label = { Text("Manga") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.MenuBook, contentDescription = null) },
                    label = { Text("PDF & Ebook") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.VpnLock, contentDescription = null) },
                    label = { Text("Auto-VPN") }
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (selectedTab) {
                0 -> MangaBrowserScreen(
                    sources = sources,
                    activeSourceUrl = activeSourceUrl,
                    items = mangaItems,
                    isLoading = mangaLoading,
                    errorMessage = mangaError,
                    currentPage = mangaPage,
                    searchQuery = searchQuery,
                    isVpnActive = isVpnActive,
                    isDohEnabled = isDohEnabled,
                    onSelectSource = { url ->
                        scope.launch { prefs.setActiveSourceUrl(url) }
                    },
                    onAddSource = { name, rawUrl ->
                        val normalized = mangaRepo.normalizeUrl(rawUrl)
                        val newSource = MangaSource(
                            id = UUID.randomUUID().toString(),
                            name = name,
                            url = normalized
                        )
                        scope.launch {
                            val updated = sources.filterNot { it.url.equals(normalized, true) } + newSource
                            prefs.saveSources(updated)
                            prefs.setActiveSourceUrl(normalized)
                        }
                    },
                    onRemoveSource = { source ->
                        scope.launch {
                            val updated = sources.filterNot { it.id == source.id }
                            if (updated.isNotEmpty()) {
                                prefs.saveSources(updated)
                                if (activeSourceUrl.equals(source.url, true)) {
                                    prefs.setActiveSourceUrl(updated.first().url)
                                }
                            }
                        }
                    },
                    onSearchQueryChange = { searchQuery = it },
                    onSearchSubmit = {
                        mangaPage = 0
                        loadManga(activeSourceUrl, searchQuery, 0)
                    },
                    onPageChange = { newPage ->
                        mangaPage = newPage
                        loadManga(activeSourceUrl, searchQuery, newPage)
                    },
                    onRefresh = { loadManga(activeSourceUrl, searchQuery, mangaPage) },
                    onToggleVpn = { toggleVpn() },
                    onOpenManga = { item -> activeReader = ActiveReader.Manga(item) }
                )

                1 -> LibraryScreen(
                    books = books,
                    onPickFile = {
                        filePickerLauncher.launch(
                            arrayOf("application/pdf", "application/epub+zip")
                        )
                    },
                    onOpenBook = { book -> activeReader = ActiveReader.Book(book) },
                    onDeleteBook = { book ->
                        scope.launch {
                            prefs.saveBooks(books.filterNot { it.id == book.id })
                        }
                    }
                )

                2 -> BypassSettingsScreen(
                    isVpnActive = isVpnActive,
                    isDohEnabled = isDohEnabled,
                    isDpiBypassEnabled = isDpiBypassEnabled,
                    selectedProvider = dohProvider,
                    onToggleVpn = { toggleVpn() },
                    onToggleDoh = { enabled -> scope.launch { prefs.setDohEnabled(enabled) } },
                    onToggleDpiBypass = { enabled -> scope.launch { prefs.setDpiBypassEnabled(enabled) } },
                    onSelectProvider = { p -> scope.launch { prefs.setDohProvider(p) } }
                )
            }
        }
    }
}

private fun queryFileName(context: android.content.Context, uri: Uri): String {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = cursor.getString(idx)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
    return uri.lastPathSegment?.substringAfterLast('/') ?: "Dokumen"
}
