package com.bomore.reader.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.bomore.reader.model.AppThemeMode
import com.bomore.reader.model.EbookEtalase
import com.bomore.reader.model.EpubTheme
import com.bomore.reader.model.LocalBook
import com.bomore.reader.model.MangaItem
import com.bomore.reader.model.MangaReadMode
import com.bomore.reader.model.MangaSource
import com.bomore.reader.network.DohProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore by preferencesDataStore(name = "bomo_prefs")

class AppPreferences(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    companion object {
        private val KEY_SOURCES = stringPreferencesKey("manga_sources")
        private val KEY_FAVORITES = stringPreferencesKey("manga_favorites")
        private val KEY_BOOKS = stringPreferencesKey("local_books")
        private val KEY_ETALASES = stringPreferencesKey("ebook_etalases")
        private val KEY_DOH_ENABLED = booleanPreferencesKey("doh_enabled")
        private val KEY_DPI_BYPASS = booleanPreferencesKey("dpi_bypass")
        private val KEY_DOH_PROVIDER = stringPreferencesKey("doh_provider")
        private val KEY_THEME_MODE = stringPreferencesKey("app_theme_mode")
        private val KEY_MANGA_READ_MODE = stringPreferencesKey("manga_read_mode")
        private val KEY_EPUB_THEME = stringPreferencesKey("epub_theme")
        private val KEY_EPUB_FONT_SIZE = intPreferencesKey("epub_font_size")

        val DEFAULT_SOURCES = emptyList<MangaSource>()
    }

    val sourcesFlow: Flow<List<MangaSource>> = context.dataStore.data.map { prefs ->
        val raw = prefs[KEY_SOURCES] ?: return@map DEFAULT_SOURCES
        runCatching { json.decodeFromString<List<MangaSource>>(raw) }
            .getOrDefault(DEFAULT_SOURCES)
    }

    val favoritesFlow: Flow<List<MangaItem>> = context.dataStore.data.map { prefs ->
        val raw = prefs[KEY_FAVORITES] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<MangaItem>>(raw) }.getOrDefault(emptyList())
    }

    val booksFlow: Flow<List<LocalBook>> = context.dataStore.data.map { prefs ->
        val raw = prefs[KEY_BOOKS] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<LocalBook>>(raw) }.getOrDefault(emptyList())
    }

    val etalasesFlow: Flow<List<EbookEtalase>> = context.dataStore.data.map { prefs ->
        val raw = prefs[KEY_ETALASES] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<EbookEtalase>>(raw) }.getOrDefault(emptyList())
    }

    val dohEnabledFlow: Flow<Boolean> = context.dataStore.data.map { it[KEY_DOH_ENABLED] ?: true }
    val dpiBypassFlow: Flow<Boolean> = context.dataStore.data.map { it[KEY_DPI_BYPASS] ?: true }
    val dohProviderFlow: Flow<DohProvider> = context.dataStore.data.map { prefs ->
        val name = prefs[KEY_DOH_PROVIDER] ?: DohProvider.CLOUDFLARE.name
        runCatching { DohProvider.valueOf(name) }.getOrDefault(DohProvider.CLOUDFLARE)
    }

    val themeModeFlow: Flow<AppThemeMode> = context.dataStore.data.map { prefs ->
        val name = prefs[KEY_THEME_MODE] ?: AppThemeMode.SYSTEM.name
        runCatching { AppThemeMode.valueOf(name) }.getOrDefault(AppThemeMode.SYSTEM)
    }

    val mangaReadModeFlow: Flow<MangaReadMode> = context.dataStore.data.map { prefs ->
        val name = prefs[KEY_MANGA_READ_MODE] ?: MangaReadMode.VERTICAL.name
        runCatching { MangaReadMode.valueOf(name) }.getOrDefault(MangaReadMode.VERTICAL)
    }

    val epubThemeFlow: Flow<EpubTheme> = context.dataStore.data.map { prefs ->
        val name = prefs[KEY_EPUB_THEME] ?: EpubTheme.SEPIA.name
        runCatching { EpubTheme.valueOf(name) }.getOrDefault(EpubTheme.SEPIA)
    }

    val epubFontSizeFlow: Flow<Int> = context.dataStore.data.map { it[KEY_EPUB_FONT_SIZE] ?: 18 }

    suspend fun saveSources(sources: List<MangaSource>) {
        context.dataStore.edit { it[KEY_SOURCES] = json.encodeToString(sources) }
    }

    suspend fun saveFavorites(favorites: List<MangaItem>) {
        context.dataStore.edit { it[KEY_FAVORITES] = json.encodeToString(favorites) }
    }

    suspend fun saveBooks(books: List<LocalBook>) {
        context.dataStore.edit { it[KEY_BOOKS] = json.encodeToString(books) }
    }

    suspend fun updateBookProgress(bookId: String, lastPage: Int, lastScrollY: Int) {
        context.dataStore.edit { prefs ->
            val raw = prefs[KEY_BOOKS] ?: return@edit
            val list = runCatching { json.decodeFromString<List<LocalBook>>(raw) }.getOrNull() ?: return@edit
            val updated = list.map {
                if (it.id == bookId) it.copy(lastPage = lastPage, lastScrollY = lastScrollY) else it
            }
            prefs[KEY_BOOKS] = json.encodeToString(updated)
        }
    }

    suspend fun updateBookCover(bookId: String, coverPath: String) {
        context.dataStore.edit { prefs ->
            val raw = prefs[KEY_BOOKS] ?: return@edit
            val list = runCatching { json.decodeFromString<List<LocalBook>>(raw) }.getOrNull() ?: return@edit
            val updated = list.map {
                if (it.id == bookId) it.copy(coverPath = coverPath) else it
            }
            prefs[KEY_BOOKS] = json.encodeToString(updated)
        }
    }

    suspend fun saveEtalases(etalases: List<EbookEtalase>) {
        context.dataStore.edit { it[KEY_ETALASES] = json.encodeToString(etalases) }
    }

    suspend fun setDohEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_DOH_ENABLED] = enabled }
    }

    suspend fun setDpiBypassEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_DPI_BYPASS] = enabled }
    }

    suspend fun setDohProvider(provider: DohProvider) {
        context.dataStore.edit { it[KEY_DOH_PROVIDER] = provider.name }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.dataStore.edit { it[KEY_THEME_MODE] = mode.name }
    }

    suspend fun setMangaReadMode(mode: MangaReadMode) {
        context.dataStore.edit { it[KEY_MANGA_READ_MODE] = mode.name }
    }

    suspend fun setEpubTheme(theme: EpubTheme) {
        context.dataStore.edit { it[KEY_EPUB_THEME] = theme.name }
    }

    suspend fun setEpubFontSize(sizePx: Int) {
        context.dataStore.edit { it[KEY_EPUB_FONT_SIZE] = sizePx }
    }
}
