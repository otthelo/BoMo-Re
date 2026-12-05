package com.bomore.reader

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.bomore.reader.data.AppPreferences
import com.bomore.reader.manga.MangaRepository
import com.bomore.reader.model.AppThemeMode
import com.bomore.reader.model.BookFormat
import com.bomore.reader.model.EbookEtalase
import com.bomore.reader.model.EpubTheme
import com.bomore.reader.model.LocalBook
import com.bomore.reader.model.MangaChapter
import com.bomore.reader.model.MangaItem
import com.bomore.reader.model.MangaPage
import com.bomore.reader.model.MangaReadMode
import com.bomore.reader.model.MangaSource
import com.bomore.reader.network.BypassNetworkClient
import com.bomore.reader.network.BypassVpnService
import com.bomore.reader.network.DohProvider
import com.bomore.reader.ui.common.EdgeSwipeBackContainer
import com.bomore.reader.ui.library.FILTER_UNGROUPED
import com.bomore.reader.ui.library.LibraryScreen
import com.bomore.reader.ui.manga.MangaBrowserScreen
import com.bomore.reader.ui.manga.MangaChapterListScreen
import com.bomore.reader.ui.manga.MangaFavoritesScreen
import com.bomore.reader.ui.manga.MangaHomeScreen
import com.bomore.reader.ui.manga.MangaReaderScreen
import com.bomore.reader.ui.reader.CoverExtractor
import com.bomore.reader.ui.reader.EpubReaderScreen
import com.bomore.reader.ui.reader.PdfReaderScreen
import com.bomore.reader.ui.settings.BypassSettingsScreen
import kotlinx.coroutines.launch
import java.util.UUID

private sealed interface MangaSubScreen {
    data object Home : MangaSubScreen
    data class Browser(val source: MangaSource) : MangaSubScreen
    data object Favorites : MangaSubScreen
    data class Chapters(val item: MangaItem, val chapters: List<MangaChapter>) : MangaSubScreen
}

private sealed interface ActiveReader {
    data class Manga(
        val item: MangaItem,
        val readerTitle: String,
        val targetUrl: String,
        val preloadedPages: List<MangaPage>? = null
    ) : ActiveReader

    data class Book(val book: LocalBook) : ActiveReader
}

class MainActivity : ComponentActivity() {
    private val incomingUriState = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.action == Intent.ACTION_VIEW) {
            incomingUriState.value = intent.data
        }
        setContent {
            BoMoMainApp(
                incomingUri = incomingUriState.value,
                onConsumeIncomingUri = { incomingUriState.value = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_VIEW) {
            incomingUriState.value = intent.data
        }
    }
}

@Composable
private fun BoMoMainApp(
    incomingUri: Uri?,
    onConsumeIncomingUri: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { AppPreferences(context) }
    val mangaRepo = remember { MangaRepository() }

    val sources by prefs.sourcesFlow.collectAsState(initial = AppPreferences.DEFAULT_SOURCES)
    val favorites by prefs.favoritesFlow.collectAsState(initial = emptyList())
    val books by prefs.booksFlow.collectAsState(initial = emptyList())
    val etalases by prefs.etalasesFlow.collectAsState(initial = emptyList())
    val isDohEnabled by prefs.dohEnabledFlow.collectAsState(initial = true)
    val isDpiBypassEnabled by prefs.dpiBypassFlow.collectAsState(initial = true)
    val dohProvider by prefs.dohProviderFlow.collectAsState(initial = DohProvider.CLOUDFLARE)
    val themeMode by prefs.themeModeFlow.collectAsState(initial = AppThemeMode.SYSTEM)
    val mangaReadMode by prefs.mangaReadModeFlow.collectAsState(initial = MangaReadMode.VERTICAL)
    val epubTheme by prefs.epubThemeFlow.collectAsState(initial = EpubTheme.SEPIA)
    val epubFontSize by prefs.epubFontSizeFlow.collectAsState(initial = 18)
    val isVpnActive by BypassVpnService.isRunning.collectAsState()

    val useDarkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    MaterialTheme(colorScheme = if (useDarkTheme) darkColorScheme() else lightColorScheme()) {
        // Sync bypass settings to singleton network client
        LaunchedEffect(isDohEnabled, isDpiBypassEnabled, dohProvider) {
            BypassNetworkClient.dohEnabled = isDohEnabled
            BypassNetworkClient.dpiBypassEnabled = isDpiBypassEnabled
            BypassNetworkClient.currentProvider = dohProvider
        }

        var selectedTab by remember { mutableIntStateOf(0) }
        var mangaSubScreen by remember { mutableStateOf<MangaSubScreen>(MangaSubScreen.Home) }
        var activeReader by remember { mutableStateOf<ActiveReader?>(null) }
        var resolvingDetail by remember { mutableStateOf(false) }
        var selectedEtalaseId by remember { mutableStateOf<String?>(null) }
        var lastExitSwipeTime by remember { mutableLongStateOf(0L) }

        // Manga browser state
        var mangaItems by remember { mutableStateOf<List<MangaItem>>(emptyList()) }
        var mangaLoading by remember { mutableStateOf(false) }
        var mangaError by remember { mutableStateOf<String?>(null) }
        var mangaPage by remember { mutableIntStateOf(0) }
        var searchQuery by remember { mutableStateOf("") }

        val favoriteUrls = remember(favorites) { favorites.map { it.detailUrl }.toSet() }

        fun toggleFavorite(item: MangaItem) {
            scope.launch {
                val updated = if (favoriteUrls.contains(item.detailUrl)) {
                    favorites.filterNot { it.detailUrl == item.detailUrl }
                } else {
                    listOf(item) + favorites
                }
                prefs.saveFavorites(updated)
            }
        }

        fun loadManga(url: String, query: String = searchQuery, page: Int = mangaPage) {
            scope.launch {
                mangaLoading = true
                mangaError = null
                mangaRepo.fetchMangaList(url, query, page)
                    .onSuccess { mangaItems = it }
                    .onFailure { mangaError = it.message ?: "Gagal terhubung ke $url" }
                mangaLoading = false
            }
        }

        fun openMangaItem(item: MangaItem) {
            scope.launch {
                resolvingDetail = true
                mangaRepo.fetchMangaDetail(item)
                    .onSuccess { detail ->
                        if (detail.chapters.isNotEmpty()) {
                            mangaSubScreen = MangaSubScreen.Chapters(item, detail.chapters)
                        } else {
                            activeReader = ActiveReader.Manga(
                                item = item,
                                readerTitle = item.title,
                                targetUrl = item.detailUrl,
                                preloadedPages = detail.directPages.takeIf { it.isNotEmpty() }
                            )
                        }
                    }
                    .onFailure {
                        // Fallback directly to reader
                        activeReader = ActiveReader.Manga(
                            item = item,
                            readerTitle = item.title,
                            targetUrl = item.detailUrl
                        )
                    }
                resolvingDetail = false
            }
        }

        // Handle external PDF/EPUB open intent
        LaunchedEffect(incomingUri) {
            if (incomingUri != null) {
                val mime = context.contentResolver.getType(incomingUri).orEmpty()
                val name = queryFileName(context, incomingUri)
                val format = if (mime.contains("epub") || name.endsWith(".epub", true)) {
                    BookFormat.EPUB
                } else {
                    BookFormat.PDF
                }
                val existing = books.firstOrNull { it.uriString == incomingUri.toString() }
                val targetBook = existing ?: LocalBook(
                    id = UUID.randomUUID().toString(),
                    title = name,
                    uriString = incomingUri.toString(),
                    format = format
                )
                if (existing == null) {
                    prefs.saveBooks(listOf(targetBook) + books)
                }
                activeReader = ActiveReader.Book(targetBook)
                onConsumeIncomingUri()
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

        val multiFilePickerLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenMultipleDocuments()
        ) { uris ->
            if (uris.isNotEmpty()) {
                val assignedEtalaseId = if (
                    selectedTab == 1 &&
                    selectedEtalaseId != null &&
                    selectedEtalaseId != FILTER_UNGROUPED
                ) {
                    selectedEtalaseId
                } else {
                    null
                }

                val addedBooks = uris.mapIndexed { idx, uri ->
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
                    LocalBook(
                        id = UUID.randomUUID().toString(),
                        title = name,
                        uriString = uri.toString(),
                        format = format,
                        etalaseId = assignedEtalaseId,
                        addedAt = System.currentTimeMillis() + idx
                    )
                }

                scope.launch {
                    val newUris = addedBooks.map { it.uriString }.toSet()
                    val updated = books.filterNot { it.uriString in newUris } + addedBooks
                    prefs.saveBooks(updated)

                    // Extract covers in background for Volume 1 banner & list thumbnails
                    addedBooks.forEach { book ->
                        launch {
                            val cover = CoverExtractor.extractCover(
                                context = context,
                                uriString = book.uriString,
                                bookId = book.id,
                                format = book.format
                            )
                            if (cover != null) {
                                prefs.updateBookCover(book.id, cover)
                            }
                        }
                    }
                }

                if (addedBooks.size == 1) {
                    activeReader = ActiveReader.Book(addedBooks.first())
                } else {
                    Toast.makeText(
                        context,
                        "${addedBooks.size} file berhasil ditambahkan",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        fun handleBackOrDoubleExit() {
            when {
                activeReader != null -> activeReader = null
                selectedTab == 0 && mangaSubScreen !is MangaSubScreen.Home -> {
                    mangaSubScreen = MangaSubScreen.Home
                }
                selectedTab == 1 && selectedEtalaseId != null -> {
                    selectedEtalaseId = null
                }
                selectedTab != 0 -> {
                    selectedTab = 0
                }
                else -> {
                    val now = System.currentTimeMillis()
                    if (now - lastExitSwipeTime <= 2000L) {
                        (context as? Activity)?.finish()
                    } else {
                        lastExitSwipeTime = now
                        Toast.makeText(
                            context,
                            "Geser sekali lagi dari sisi layar untuk keluar",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }

        // Handle system back button as well
        BackHandler {
            handleBackOrDoubleExit()
        }

        EdgeSwipeBackContainer(onEdgeSwipeBack = { handleBackOrDoubleExit() }) {
            // Full-screen readers
            when (val reader = activeReader) {
                is ActiveReader.Manga -> {
                    MangaReaderScreen(
                        title = reader.readerTitle,
                        detailUrl = reader.targetUrl,
                        preloadedPages = reader.preloadedPages,
                        initialReadMode = mangaReadMode,
                        isFavorite = favoriteUrls.contains(reader.item.detailUrl),
                        onToggleFavorite = { toggleFavorite(reader.item) },
                        repository = mangaRepo,
                        onBack = { activeReader = null }
                    )
                    return@EdgeSwipeBackContainer
                }

                is ActiveReader.Book -> {
                    if (reader.book.format == BookFormat.PDF) {
                        PdfReaderScreen(
                            title = reader.book.title,
                            uriString = reader.book.uriString,
                            initialPage = reader.book.lastPage,
                            initialScrollOffset = reader.book.lastScrollY,
                            onProgressChanged = { page, scrollOffset ->
                                scope.launch {
                                    prefs.updateBookProgress(reader.book.id, page, scrollOffset)
                                }
                            },
                            onBack = { activeReader = null }
                        )
                    } else {
                        EpubReaderScreen(
                            title = reader.book.title,
                            uriString = reader.book.uriString,
                            initialChapter = reader.book.lastPage,
                            initialScrollY = reader.book.lastScrollY,
                            initialTheme = epubTheme,
                            initialFontSize = epubFontSize,
                            onProgressChanged = { ch, scrollY ->
                                scope.launch {
                                    prefs.updateBookProgress(reader.book.id, ch, scrollY)
                                }
                            },
                            onThemeChanged = { newTheme ->
                                scope.launch { prefs.setEpubTheme(newTheme) }
                            },
                            onFontSizeChanged = { newSize ->
                                scope.launch { prefs.setEpubFontSize(newSize) }
                            },
                            onBack = { activeReader = null }
                        )
                    }
                    return@EdgeSwipeBackContainer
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
                        label = { Text("Ebook") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null) },
                        label = { Text("PDF Reader") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 3,
                        onClick = { selectedTab = 3 },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text("Setting") }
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
                    0 -> when (val sub = mangaSubScreen) {
                        MangaSubScreen.Home -> MangaHomeScreen(
                            sources = sources,
                            favoritesCount = favorites.size,
                            isVpnActive = isVpnActive,
                            isDohEnabled = isDohEnabled,
                            onSelectSource = { source ->
                                searchQuery = ""
                                mangaPage = 0
                                mangaSubScreen = MangaSubScreen.Browser(source)
                                loadManga(source.url, "", 0)
                            },
                            onAddSource = { name, rawUrl ->
                                val normalized = mangaRepo.normalizeUrl(rawUrl)
                                val logoUrl = mangaRepo.resolveLogoUrl(normalized)
                                val newSource = MangaSource(
                                    id = UUID.randomUUID().toString(),
                                    name = name,
                                    url = normalized,
                                    logoUrl = logoUrl
                                )
                                scope.launch {
                                    val updated = sources.filterNot { it.url.equals(normalized, true) } + newSource
                                    prefs.saveSources(updated)
                                }
                            },
                            onRemoveSource = { source ->
                                scope.launch {
                                    prefs.saveSources(sources.filterNot { it.id == source.id })
                                }
                            },
                            onOpenFavorites = { mangaSubScreen = MangaSubScreen.Favorites },
                            onToggleVpn = { toggleVpn() }
                        )

                        is MangaSubScreen.Browser -> MangaBrowserScreen(
                            source = sub.source,
                            items = mangaItems,
                            favoriteUrls = favoriteUrls,
                            isLoading = mangaLoading,
                            errorMessage = mangaError,
                            currentPage = mangaPage,
                            searchQuery = searchQuery,
                            isVpnActive = isVpnActive,
                            onBack = { mangaSubScreen = MangaSubScreen.Home },
                            onSearchQueryChange = { searchQuery = it },
                            onSearchSubmit = {
                                mangaPage = 0
                                loadManga(sub.source.url, searchQuery, 0)
                            },
                            onPageChange = { newPage ->
                                mangaPage = newPage
                                loadManga(sub.source.url, searchQuery, newPage)
                            },
                            onRefresh = { loadManga(sub.source.url, searchQuery, mangaPage) },
                            onToggleVpn = { toggleVpn() },
                            onOpenManga = { item -> openMangaItem(item) },
                            onToggleFavorite = { item -> toggleFavorite(item) }
                        )

                        MangaSubScreen.Favorites -> MangaFavoritesScreen(
                            favorites = favorites,
                            onBack = { mangaSubScreen = MangaSubScreen.Home },
                            onOpenManga = { item -> openMangaItem(item) },
                            onRemoveFavorite = { item -> toggleFavorite(item) }
                        )

                        is MangaSubScreen.Chapters -> MangaChapterListScreen(
                            item = sub.item,
                            chapters = sub.chapters,
                            isFavorite = favoriteUrls.contains(sub.item.detailUrl),
                            onToggleFavorite = { toggleFavorite(sub.item) },
                            onSelectChapter = { chapter ->
                                activeReader = ActiveReader.Manga(
                                    item = sub.item,
                                    readerTitle = "${sub.item.title} - ${chapter.title}",
                                    targetUrl = chapter.url
                                )
                            },
                            onBack = { mangaSubScreen = MangaSubScreen.Home }
                        )
                    }

                    1 -> LibraryScreen(
                        books = books,
                        etalases = etalases,
                        selectedEtalaseId = selectedEtalaseId,
                        isEbookHub = true,
                        onSelectEtalase = { selectedEtalaseId = it },
                        onAddEtalase = { name ->
                            val newEtalase = EbookEtalase(
                                id = UUID.randomUUID().toString(),
                                name = name
                            )
                            scope.launch {
                                prefs.saveEtalases(etalases + newEtalase)
                                selectedEtalaseId = newEtalase.id
                            }
                        },
                        onRenameEtalase = { target, newName ->
                            scope.launch {
                                val updated = etalases.map {
                                    if (it.id == target.id) it.copy(name = newName) else it
                                }
                                prefs.saveEtalases(updated)
                            }
                        },
                        onDeleteEtalase = { target ->
                            scope.launch {
                                prefs.saveEtalases(etalases.filterNot { it.id == target.id })
                                val updatedBooks = books.map {
                                    if (it.etalaseId == target.id) it.copy(etalaseId = null) else it
                                }
                                prefs.saveBooks(updatedBooks)
                                if (selectedEtalaseId == target.id) {
                                    selectedEtalaseId = null
                                }
                            }
                        },
                        onMoveBookToEtalase = { targetBook, etalaseId ->
                            scope.launch {
                                val updatedBooks = books.map {
                                    if (it.id == targetBook.id) it.copy(etalaseId = etalaseId) else it
                                }
                                prefs.saveBooks(updatedBooks)
                            }
                        },
                        onPickFiles = {
                            multiFilePickerLauncher.launch(
                                arrayOf("application/epub+zip", "application/pdf")
                            )
                        },
                        onOpenBook = { book -> activeReader = ActiveReader.Book(book) },
                        onDeleteBook = { book ->
                            scope.launch { prefs.saveBooks(books.filterNot { it.id == book.id }) }
                        }
                    )

                    2 -> LibraryScreen(
                        books = books,
                        isEbookHub = false,
                        onPickFiles = { multiFilePickerLauncher.launch(arrayOf("application/pdf")) },
                        onOpenBook = { book -> activeReader = ActiveReader.Book(book) },
                        onDeleteBook = { book ->
                            scope.launch { prefs.saveBooks(books.filterNot { it.id == book.id }) }
                        }
                    )

                    3 -> BypassSettingsScreen(
                        isVpnActive = isVpnActive,
                        isDohEnabled = isDohEnabled,
                        isDpiBypassEnabled = isDpiBypassEnabled,
                        selectedProvider = dohProvider,
                        themeMode = themeMode,
                        mangaReadMode = mangaReadMode,
                        epubTheme = epubTheme,
                        epubFontSize = epubFontSize,
                        onToggleVpn = { toggleVpn() },
                        onToggleDoh = { enabled -> scope.launch { prefs.setDohEnabled(enabled) } },
                        onToggleDpiBypass = { enabled -> scope.launch { prefs.setDpiBypassEnabled(enabled) } },
                        onSelectProvider = { p -> scope.launch { prefs.setDohProvider(p) } },
                        onSelectThemeMode = { m -> scope.launch { prefs.setThemeMode(m) } },
                        onSelectMangaReadMode = { m -> scope.launch { prefs.setMangaReadMode(m) } },
                        onSelectEpubTheme = { t -> scope.launch { prefs.setEpubTheme(t) } },
                        onChangeEpubFontSize = { s -> scope.launch { prefs.setEpubFontSize(s) } }
                    )
                }

                if (resolvingDetail) {
                    Surface(
                        color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
            }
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
