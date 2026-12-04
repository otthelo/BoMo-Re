package com.bomore.reader.model

import kotlinx.serialization.Serializable

@Serializable
data class MangaSource(
    val id: String,
    val name: String,
    val url: String
)

data class MangaItem(
    val title: String,
    val coverUrl: String,
    val detailUrl: String,
    val category: String = ""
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
data class LocalBook(
    val id: String,
    val title: String,
    val uriString: String,
    val format: BookFormat,
    val lastPage: Int = 0,
    val addedAt: Long = System.currentTimeMillis()
)
