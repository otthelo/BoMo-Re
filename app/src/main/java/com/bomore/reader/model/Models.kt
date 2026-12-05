package com.bomore.reader.model

import kotlinx.serialization.Serializable

@Serializable
data class MangaSource(
    val id: String,
    val name: String,
    val url: String,
    val logoUrl: String = ""
)

@Serializable
data class MangaItem(
    val title: String,
    val coverUrl: String,
    val detailUrl: String,
    val category: String = ""
)

data class MangaChapter(
    val index: Int,
    val title: String,
    val url: String,
    val language: String = ""
)

data class MangaDetail(
    val item: MangaItem,
    val chapters: List<MangaChapter> = emptyList(),
    val directPages: List<MangaPage> = emptyList()
)

data class MangaPage(
    val index: Int,
    val pageUrl: String,
    val directImageUrl: String? = null
)

@Serializable
enum class BookFormat {
    PDF,
    EPUB
}

@Serializable
data class EbookEtalase(
    val id: String,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class LocalBook(
    val id: String,
    val title: String,
    val uriString: String,
    val format: BookFormat,
    val lastPage: Int = 0,
    val lastScrollY: Int = 0,
    val etalaseId: String? = null,
    val coverPath: String? = null,
    val addedAt: Long = System.currentTimeMillis()
)

@Serializable
enum class AppThemeMode(val label: String) {
    SYSTEM("Ikuti Sistem"),
    LIGHT("Mode Terang"),
    DARK("Mode Gelap")
}

@Serializable
enum class MangaReadMode(val label: String) {
    VERTICAL("Vertikal (Scroll)"),
    HORIZONTAL("Horizontal (Geser)")
}

@Serializable
enum class EpubTheme(val label: String, val bgHex: String, val fgHex: String) {
    LIGHT("Terang", "#FFFFFF", "#1B1B1F"),
    SEPIA("Sepia", "#F5ECD9", "#3B2F20"),
    DARK("Gelap", "#121216", "#E3E2E6")
}
