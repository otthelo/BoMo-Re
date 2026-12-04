package com.bomore.reader.manga

import com.bomore.reader.model.MangaItem
import com.bomore.reader.model.MangaPage
import com.bomore.reader.network.BypassNetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URI

class MangaRepository {

    fun normalizeUrl(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return "https://e-hentai.org/"
        var url = if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            "https://$trimmed"
        } else {
            trimmed
        }
        // Normalize common aliases
        url = url.replace("http://ehentai.net", "https://e-hentai.org", ignoreCase = true)
            .replace("https://ehentai.net", "https://e-hentai.org", ignoreCase = true)
            .replace("http://www.ehentai.net", "https://e-hentai.org", ignoreCase = true)
            .replace("http://e-hentai.org", "https://e-hentai.org", ignoreCase = true)
            .replace("http://nhentai.net", "https://nhentai.net", ignoreCase = true)
        return url
    }

    suspend fun fetchMangaList(rawUrl: String, query: String = "", page: Int = 0): Result<List<MangaItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val baseUrl = normalizeUrl(rawUrl)
                val targetUrl = buildPageUrl(baseUrl, query, page)
                val doc = fetchDocument(targetUrl)

                val host = runCatching { URI(targetUrl).host.orEmpty() }.getOrDefault("")
                when {
                    host.contains("e-hentai.org") || host.contains("exhentai.org") -> parseEHentaiList(doc)
                    host.contains("nhentai.net") -> parseNHentaiList(doc)
                    else -> parseGenericList(doc)
                }
            }
        }

    suspend fun fetchMangaPages(detailUrl: String): Result<List<MangaPage>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val doc = fetchDocument(detailUrl)
                val host = runCatching { URI(detailUrl).host.orEmpty() }.getOrDefault("")
                when {
                    host.contains("e-hentai.org") || host.contains("exhentai.org") -> parseEHentaiGalleryPages(doc)
                    host.contains("nhentai.net") -> parseNHentaiGalleryPages(doc)
                    else -> parseGenericReaderPages(doc)
                }
            }
        }

    suspend fun resolvePageImageUrl(page: MangaPage): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!page.directImageUrl.isNullOrBlank()) {
                    return@runCatching page.directImageUrl
                }
                val doc = fetchDocument(page.pageUrl)
                val img = doc.selectFirst("#img")?.absUrl("src")
                    ?: doc.selectFirst("#image-container img")?.let {
                        it.absUrl("data-src").ifBlank { it.absUrl("src") }
                    }
                    ?: doc.selectFirst("img#image, .reader img, main img")?.let {
                        it.absUrl("data-src").ifBlank { it.absUrl("src") }
                    }
                    ?: error("Gambar halaman tidak ditemukan")
                img
            }
        }

    private fun buildPageUrl(baseUrl: String, query: String, page: Int): String {
        val isEHentai = baseUrl.contains("e-hentai.org") || baseUrl.contains("exhentai.org")
        val isNHentai = baseUrl.contains("nhentai.net")

        if (isNHentai) {
            val cleanBase = baseUrl.trimEnd('/')
            return if (query.isNotBlank()) {
                val encoded = java.net.URLEncoder.encode(query, "UTF-8")
                if (page > 0) "$cleanBase/search/?q=$encoded&page=${page + 1}" else "$cleanBase/search/?q=$encoded"
            } else {
                if (page > 0) "$cleanBase/?page=${page + 1}" else "$cleanBase/"
            }
        }

        if (!isEHentai) {
            if (query.isBlank() && page == 0) return baseUrl
            val sep = if (baseUrl.contains("?")) "&" else "?"
            val params = buildList {
                if (query.isNotBlank()) add("q=${java.net.URLEncoder.encode(query, "UTF-8")}")
                if (page > 0) add("page=${page + 1}")
            }.joinToString("&")
            return if (params.isEmpty()) baseUrl else "$baseUrl$sep$params"
        }

        val cleanBase = baseUrl.trimEnd('/')
        val params = buildList {
            if (page > 0) add("page=$page")
            if (query.isNotBlank()) add("f_search=${java.net.URLEncoder.encode(query, "UTF-8")}")
        }.joinToString("&")
        return if (params.isEmpty()) "$cleanBase/" else "$cleanBase/?$params"
    }

    private fun fetchDocument(url: String): Document {
        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        BypassNetworkClient.okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("HTTP ${response.code}: Gagal membuka $url")
            }
            val html = response.body?.string().orEmpty()
            return Jsoup.parse(html, url)
        }
    }

    private fun parseEHentaiList(doc: Document): List<MangaItem> {
        val items = mutableListOf<MangaItem>()

        // Thumbnail mode (.gl1t)
        val thumbCards = doc.select(".gl1t")
        if (thumbCards.isNotEmpty()) {
            for (card in thumbCards) {
                val linkEl = card.selectFirst("a[href*=/g/]") ?: continue
                val titleEl = card.selectFirst(".glink") ?: linkEl
                val imgEl = card.selectFirst("img")
                val coverUrl = imgEl?.let {
                    it.absUrl("data-src").ifBlank { it.absUrl("src") }
                }.orEmpty()
                val category = card.selectFirst(".cs, .cn")?.text().orEmpty()

                items.add(
                    MangaItem(
                        title = titleEl.text().ifBlank { "Tanpa Judul" },
                        coverUrl = coverUrl,
                        detailUrl = linkEl.absUrl("href"),
                        category = category
                    )
                )
            }
            return items
        }

        // Compact / Extended table mode (table.itg tr)
        val rows = doc.select("table.itg tr")
        for (row in rows) {
            val linkEl = row.selectFirst("a[href*=/g/]") ?: continue
            val titleEl = row.selectFirst(".glink") ?: linkEl
            val imgEl = row.selectFirst(".glthumb img, img")
            val coverUrl = imgEl?.let {
                it.absUrl("data-src").ifBlank { it.absUrl("src") }
            }.orEmpty()
            val category = row.selectFirst(".cn, .cs")?.text().orEmpty()

            items.add(
                MangaItem(
                    title = titleEl.text().ifBlank { "Tanpa Judul" },
                    coverUrl = coverUrl,
                    detailUrl = linkEl.absUrl("href"),
                    category = category
                )
            )
        }
        return items
    }

    private fun parseEHentaiGalleryPages(doc: Document): List<MangaPage> {
        val links = doc.select("#gdt a[href*=/s/]")
        return links.mapIndexed { index, el ->
            MangaPage(
                index = index,
                pageUrl = el.absUrl("href"),
                directImageUrl = null
            )
        }
    }

    private fun parseNHentaiList(doc: Document): List<MangaItem> {
        val cards = doc.select(".gallery")
        return cards.mapNotNull { card ->
            val linkEl = card.selectFirst("a.cover") ?: return@mapNotNull null
            val detailUrl = linkEl.absUrl("href")
            if (detailUrl.isBlank()) return@mapNotNull null

            val imgEl = card.selectFirst("img")
            val coverUrl = imgEl?.let {
                it.absUrl("data-src").ifBlank { it.absUrl("src") }
            }.orEmpty()
            val title = card.selectFirst(".caption")?.text().orEmpty().ifBlank { "Tanpa Judul" }

            MangaItem(
                title = title,
                coverUrl = coverUrl,
                detailUrl = detailUrl,
                category = "nhentai"
            )
        }
    }

    private fun parseNHentaiGalleryPages(doc: Document): List<MangaPage> {
        val links = doc.select("#thumbnail-container a.gallerythumb")
        return links.mapIndexed { index, el ->
            MangaPage(
                index = index,
                pageUrl = el.absUrl("href"),
                directImageUrl = null
            )
        }
    }

    private fun parseGenericList(doc: Document): List<MangaItem> {
        val seen = HashSet<String>()
        val items = mutableListOf<MangaItem>()
        val anchors = doc.select("a:has(img)")

        for (a in anchors) {
            val href = a.absUrl("href")
            if (href.isBlank() || href.startsWith("javascript:") || !seen.add(href)) continue

            val img = a.selectFirst("img") ?: continue
            val cover = img.absUrl("data-src")
                .ifBlank { img.absUrl("data-lazy-src") }
                .ifBlank { img.absUrl("src") }
            if (cover.isBlank() || cover.startsWith("data:image/gif")) continue

            val title = a.attr("title")
                .ifBlank { img.attr("alt") }
                .ifBlank { a.text() }
                .ifBlank { a.parent()?.selectFirst("h1, h2, h3, h4, .title, .name")?.text().orEmpty() }
                .trim()
                .ifBlank { "Manga" }

            items.add(
                MangaItem(
                    title = title,
                    coverUrl = cover,
                    detailUrl = href
                )
            )
            if (items.size >= 80) break
        }
        return items
    }

    private fun parseGenericReaderPages(doc: Document): List<MangaPage> {
        // First look for direct manga page images
        val images = doc.select("img")
            .mapNotNull { img ->
                val src = img.absUrl("data-src")
                    .ifBlank { img.absUrl("data-lazy-src") }
                    .ifBlank { img.absUrl("src") }
                src.takeIf { it.isNotBlank() && !it.contains("logo", true) && !it.contains("avatar", true) }
            }
            .distinct()

        return images.mapIndexed { index, url ->
            MangaPage(
                index = index,
                pageUrl = doc.location(),
                directImageUrl = url
            )
        }
    }
}
