package com.bomore.reader.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.bomore.reader.model.LocalBook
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
        private val KEY_ACTIVE_SOURCE = stringPreferencesKey("active_source_url")
        private val KEY_BOOKS = stringPreferencesKey("local_books")
        private val KEY_DOH_ENABLED = booleanPreferencesKey("doh_enabled")
        private val KEY_DPI_BYPASS = booleanPreferencesKey("dpi_bypass")
        private val KEY_DOH_PROVIDER = stringPreferencesKey("doh_provider")

        val DEFAULT_SOURCES = listOf(
            MangaSource(id = "ehentai", name = "E-Hentai", url = "https://e-hentai.org/"),
            MangaSource(id = "nhentai", name = "nhentai", url = "https://nhentai.net/")
        )
    }

    val sourcesFlow: Flow<List<MangaSource>> = context.dataStore.data.map { prefs ->
        val raw = prefs[KEY_SOURCES] ?: return@map DEFAULT_SOURCES
        runCatching { json.decodeFromString<List<MangaSource>>(raw) }
            .getOrDefault(DEFAULT_SOURCES)
            .ifEmpty { DEFAULT_SOURCES }
    }

    val activeSourceUrlFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_ACTIVE_SOURCE] ?: DEFAULT_SOURCES.first().url
    }

    val booksFlow: Flow<List<LocalBook>> = context.dataStore.data.map { prefs ->
        val raw = prefs[KEY_BOOKS] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<LocalBook>>(raw) }.getOrDefault(emptyList())
    }

    val dohEnabledFlow: Flow<Boolean> = context.dataStore.data.map { it[KEY_DOH_ENABLED] ?: true }
    val dpiBypassFlow: Flow<Boolean> = context.dataStore.data.map { it[KEY_DPI_BYPASS] ?: true }
    val dohProviderFlow: Flow<DohProvider> = context.dataStore.data.map { prefs ->
        val name = prefs[KEY_DOH_PROVIDER] ?: DohProvider.CLOUDFLARE.name
        runCatching { DohProvider.valueOf(name) }.getOrDefault(DohProvider.CLOUDFLARE)
    }

    suspend fun setActiveSourceUrl(url: String) {
        context.dataStore.edit { it[KEY_ACTIVE_SOURCE] = url }
    }

    suspend fun saveSources(sources: List<MangaSource>) {
        context.dataStore.edit { it[KEY_SOURCES] = json.encodeToString(sources) }
    }

    suspend fun saveBooks(books: List<LocalBook>) {
        context.dataStore.edit { it[KEY_BOOKS] = json.encodeToString(books) }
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
}
