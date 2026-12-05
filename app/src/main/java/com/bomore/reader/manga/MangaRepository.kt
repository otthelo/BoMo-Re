package com.bomore.reader.manga

import com.bomore.reader.model.MangaChapter
import com.bomore.reader.model.MangaDetail
import com.bomore.reader.model.MangaItem
import com.bomore.reader.model.MangaPage
import com.bomore.reader.network.BypassNetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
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
                val host = runCatching { URI(targetUrl).host.orEmpty() }.getOrDefault("")

                if (host.contains("nhentai.net")) {
                    return@runCatching fetchNHentaiApiList(query, page)
                }

                val doc = fetchDocument(targetUrl)
                when {
                    host.contains("e-hentai.org") || host.contains("exhentai.org") -> parseEHentaiList(doc)
                    else -> parseGenericList(doc)
                }
            }
        }

    fun resolveLogoUrl(rawUrl: String): String {
        val normalized = normalizeUrl(rawUrl)
        val host = runCatching { URI(normalized).host }.getOrNull().orEmpty()
        return if (host.isNotBlank()) "https://$host/favicon.ico" else ""
    }

    suspend fun fetchMangaDetail(item: MangaItem): Result<MangaDetail> =
        withContext(Dispatchers.IO) {
            runCatching {
                val host = runCatching { URI(item.detailUrl).host.orEmpty() }.getOrDefault("")
                if (host.contains("nhentai.net")) {
                    val pages = fetchNHentaiApiPages(item.detailUrl)
                    return@runCatching MangaDetail(item = item, directPages = pages)
                }
                if (host.contains("e-hentai.org") || host.contains("exhentai.org")) {
                    val doc = fetchDocument(item.detailUrl)
                    val pages = parseEHentaiGalleryPages(doc)
                    return@runCatching MangaDetail(item = item, directPages = pages)
                }

                val doc = fetchDocument(item.detailUrl)
                val chapters = parseGenericChapters(doc)
                if (chapters.isNotEmpty()) {
                    MangaDetail(item = item, chapters = chapters)
                } else {
                    MangaDetail(item = item, directPages = parseGenericReaderPages(doc))
                }
            }
        }

    suspend fun fetchMangaPages(detailUrl: String): Result<List<MangaPage>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val host = runCatching { URI(detailUrl).host.orEmpty() }.getOrDefault("")
                if (host.contains("nhentai.net")) {
                    return@runCatching fetchNHentaiApiPages(detailUrl)
                }

                val doc = fetchDocument(detailUrl)
                when {
                    host.contains("e-hentai.org") || host.contains("exhentai.org") -> parseEHentaiGalleryPages(doc)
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

    private fun fetchJson(url: String): JSONObject {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()

        BypassNetworkClient.okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("HTTP ${response.code}: Gagal mengambil API $url")
            }
            val body = response.body?.string().orEmpty()
            return JSONObject(body)
        }
    }

    private fun fetchNHentaiApiList(query: String, page: Int): List<MangaItem> {
        val apiPage = page + 1
        val apiUrl = if (query.isNotBlank()) {
            val encoded = java.net.URLEncoder.encode(query, "UTF-8")
            "https://nhentai.net/api/v2/search?query=$encoded&page=$apiPage"
        } else {
            "https://nhentai.net/api/v2/galleries?page=$apiPage"
        }

        val json = fetchJson(apiUrl)
        val results = json.optJSONArray("result") ?: return emptyList()
        val items = mutableListOf<MangaItem>()

        for (i in 0 until results.length()) {
            val obj = results.optJSONObject(i) ?: continue
            val id = obj.optInt("id", 0)
            if (id <= 0) continue

            val title = obj.optString("english_title")
                .takeIf { it.isNotBlank() && it != "null" }
                ?: obj.optString("japanese_title").takeIf { it.isNotBlank() && it != "null" }
                ?: "Gallery #$id"

            val thumbPath = obj.optString("thumbnail").trimStart('/')
            val coverUrl = if (thumbPath.isNotBlank()) "https://t1.nhentai.net/$thumbPath" else ""
            val numPages = obj.optInt("num_pages", 0)

            items.add(
                MangaItem(
                    title = title,
                    coverUrl = coverUrl,
                    detailUrl = "https://nhentai.net/g/$id/",
                    category = if (numPages > 0) "$numPages hal" else "nhentai"
                )
            )
        }
        return items
    }

    private fun fetchNHentaiApiPages(detailUrl: String): List<MangaPage> {
        val idMatch = Regex("/g/(\\d+)").find(detailUrl)
            ?: error("ID galeri nhentai tidak valid: $detailUrl")
        val galleryId = idMatch.groupValues[1]
        val json = fetchJson("https://nhentai.net/api/v2/galleries/$galleryId")
        val pagesArr = json.optJSONArray("pages") ?: return emptyList()

        val pages = mutableListOf<MangaPage>()
        for (i in 0 until pagesArr.length()) {
            val pObj = pagesArr.optJSONObject(i) ?: continue
            val path = pObj.optString("path").trimStart('/')
            if (path.isBlank()) continue
            val fullUrl = "https://i1.nhentai.net/$path"
            pages.add(
                MangaPage(
                    index = i,
                    pageUrl = "${detailUrl.trimEnd('/')}/${i + 1}/",
                    directImageUrl = fullUrl
                )
            )
        }
        return pages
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

    private fun parseGenericChapters(doc: Document): List<MangaChapter> {
        val selectors = listOf(
            ".wp-manga-chapter a",
            ".chapter-list a",
            ".chapters a",
            "#chapterlist a",
            ".eplister a",
            "a[href*=chapter]",
            "a[href*=episode]",
            "a[href*=/ch-]",
            "a[href*=/ep-]"
        )
        val seen = HashSet<String>()
        val chapters = mutableListOf<MangaChapter>()
        for (selector in selectors) {
            val els = doc.select(selector)
            if (els.isNotEmpty()) {
                for (el in els) {
                    val href = el.absUrl("href")
                    if (href.isBlank() || href.startsWith("javascript:") || !seen.add(href)) continue
                    val title = el.text().trim().ifBlank { "Episode ${chapters.size + 1}" }
                    chapters.add(
                        MangaChapter(
                            index = chapters.size,
                            title = title,
                            url = href
                        )
                    )
                }
                if (chapters.isNotEmpty()) break
            }
        }
        return chapters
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
