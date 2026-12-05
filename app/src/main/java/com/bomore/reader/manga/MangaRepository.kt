package com.bomore.reader.manga

import com.bomore.reader.BoMoApp
import com.bomore.reader.model.MangaChapter
import com.bomore.reader.model.MangaDetail
import com.bomore.reader.model.MangaItem
import com.bomore.reader.model.MangaPage
import com.bomore.reader.network.BypassNetworkClient
import com.bomore.reader.network.WebViewDomFetcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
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

    fun parseMangaListFromHtml(html: String, baseUrl: String): List<MangaItem> {
        val host = runCatching { URI(baseUrl).host.orEmpty() }.getOrDefault("")
        val doc = Jsoup.parse(html, baseUrl)
        return when {
            host.contains("e-hentai.org") || host.contains("exhentai.org") -> parseEHentaiList(doc)
            host.contains("mangatown.com") -> parseMangaTownList(doc)
            host.contains("comix.to") -> parseComixList(doc)
            host.contains("mangadot.net") -> parseMangaDotList(doc)
            host.contains("mangafire.to") -> parseMangaFireList(doc)
            else -> parseGenericList(doc)
        }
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

                var lastError: Throwable? = null
                val doc = runCatching { fetchDocument(targetUrl) }
                    .onFailure { lastError = it }
                    .getOrNull()

                var result = if (doc != null) {
                    when {
                        host.contains("e-hentai.org") || host.contains("exhentai.org") -> parseEHentaiList(doc)
                        host.contains("mangatown.com") -> parseMangaTownList(doc)
                        host.contains("comix.to") -> parseComixList(doc)
                        host.contains("mangadot.net") -> parseMangaDotList(doc)
                        host.contains("mangafire.to") -> parseMangaFireList(doc)
                        else -> parseGenericList(doc)
                    }
                } else {
                    emptyList()
                }

                if (result.isEmpty()) {
                    val waitSel = when {
                        host.contains("mangafire.to") -> ".unit img, a[href*=/title/] img, a[href*=/manga/] img"
                        host.contains("comix.to") -> "a[href*=/title/] img"
                        host.contains("mangadot.net") -> "a[href*=/manga/] img"
                        else -> "a img"
                    }
                    val rendered = WebViewDomFetcher.fetchRenderedHtml(BoMoApp.appContext, targetUrl, waitSel, minMatches = 3)
                    if (!rendered.isNullOrBlank()) {
                        val renderedDoc = Jsoup.parse(rendered, targetUrl)
                        result = when {
                            host.contains("mangatown.com") -> parseMangaTownList(renderedDoc)
                            host.contains("comix.to") -> parseComixList(renderedDoc)
                            host.contains("mangadot.net") -> parseMangaDotList(renderedDoc)
                            host.contains("mangafire.to") -> parseMangaFireList(renderedDoc)
                            else -> parseGenericList(renderedDoc)
                        }
                    } else if (doc == null && lastError != null) {
                        throw lastError!!
                    }
                }
                result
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

                val doc = runCatching { fetchDocument(item.detailUrl) }.getOrNull()
                if (host.contains("mangatown.com") && doc != null) {
                    val chapters = parseMangaTownChapters(doc)
                    return@runCatching if (chapters.isNotEmpty()) {
                        MangaDetail(item = item, chapters = chapters)
                    } else {
                        MangaDetail(item = item, directPages = parseMangaTownReaderPages(doc))
                    }
                }
                if (host.contains("comix.to")) {
                    val titlePath = runCatching { URI(item.detailUrl).path.trimEnd('/') }.getOrDefault("")
                    var chapters = if (doc != null) parseComixChapters(doc) else emptyList()
                    if (chapters.isEmpty()) {
                        val chapterSelector = if (titlePath.isNotBlank()) {
                            "a[href^='$titlePath/']"
                        } else {
                            "a[href*='chapter']"
                        }
                        val rendered = WebViewDomFetcher.fetchRenderedHtml(
                            BoMoApp.appContext,
                            item.detailUrl,
                            chapterSelector
                        )
                        if (!rendered.isNullOrBlank()) {
                            chapters = parseComixDomChapters(Jsoup.parse(rendered, item.detailUrl), item.detailUrl)
                        }
                    }
                    return@runCatching MangaDetail(item = item, chapters = chapters)
                }
                if (host.contains("mangadot.net")) {
                    var chapters = if (doc != null) parseMangaDotChapters(doc) else emptyList()
                    if (chapters.isEmpty()) {
                        val rendered = WebViewDomFetcher.fetchRenderedHtml(
                            BoMoApp.appContext,
                            item.detailUrl,
                            "a[href*=/chapter]"
                        )
                        if (!rendered.isNullOrBlank()) {
                            chapters = parseMangaDotChapters(Jsoup.parse(rendered, item.detailUrl))
                        }
                    }
                    return@runCatching if (chapters.isNotEmpty()) {
                        MangaDetail(item = item, chapters = chapters)
                    } else {
                        MangaDetail(item = item, directPages = if (doc != null) parseGenericReaderPages(doc) else emptyList())
                    }
                }
                if (host.contains("mangafire.to")) {
                    var chapters = if (doc != null) parseMangaFireChapters(doc) else emptyList()
                    if (chapters.isEmpty()) {
                        val rendered = WebViewDomFetcher.fetchRenderedHtml(
                            BoMoApp.appContext,
                            item.detailUrl,
                            "a[href*='/chapter/'], a[href*='/read/'], [data-lang] a",
                            minMatches = 1
                        )
                        if (!rendered.isNullOrBlank()) {
                            chapters = parseMangaFireChapters(Jsoup.parse(rendered, item.detailUrl))
                        }
                    }
                    return@runCatching MangaDetail(item = item, chapters = chapters)
                }

                val chapters = if (doc != null) parseGenericChapters(doc) else emptyList()
                if (chapters.isNotEmpty()) {
                    MangaDetail(item = item, chapters = chapters)
                } else {
                    MangaDetail(item = item, directPages = if (doc != null) parseGenericReaderPages(doc) else emptyList())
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

                val doc = runCatching { fetchDocument(detailUrl) }.getOrNull()
                var pages = if (doc != null) {
                    when {
                        host.contains("e-hentai.org") || host.contains("exhentai.org") -> parseEHentaiGalleryPages(doc)
                        host.contains("mangatown.com") -> parseMangaTownReaderPages(doc)
                        host.contains("comix.to") -> parseComixReaderPages(doc)
                        else -> parseGenericReaderPages(doc)
                    }
                } else {
                    emptyList()
                }

                val isSpaSite = host.contains("comix.to") || host.contains("mangafire.to") || host.contains("mangadot.net")
                if ((pages.isEmpty() || (isSpaSite && pages.size < 5)) &&
                    !host.contains("e-hentai.org") && !host.contains("exhentai.org")
                ) {
                    val waitSelector = if (isSpaSite) {
                        "main img, .reader img, #viewer img, img"
                    } else {
                        "img"
                    }
                    val rendered = WebViewDomFetcher.fetchRenderedHtml(
                        BoMoApp.appContext,
                        detailUrl,
                        waitSelector,
                        minMatches = if (isSpaSite) 5 else 2
                    )
                    if (!rendered.isNullOrBlank()) {
                        val renderedDoc = Jsoup.parse(rendered, detailUrl)
                        val renderedPages = when {
                            host.contains("comix.to") -> parseComixReaderPages(renderedDoc)
                            else -> parseGenericReaderPages(renderedDoc)
                        }
                        if (renderedPages.size > pages.size) {
                            pages = renderedPages
                        }
                    }
                }
                pages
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
                    ?: doc.selectFirst("#image")?.let {
                        it.absUrl("data-src").ifBlank { it.absUrl("src") }
                    }
                    ?: doc.selectFirst("#viewer img, .read_img img")?.let {
                        it.absUrl("data-src").ifBlank { it.absUrl("src") }
                    }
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
        val isMangaTown = baseUrl.contains("mangatown.com")
        val isComix = baseUrl.contains("comix.to")
        val isMangaDot = baseUrl.contains("mangadot.net")
        val isMangaFire = baseUrl.contains("mangafire.to")

        if (isComix) {
            return if (query.isNotBlank()) {
                val encoded = java.net.URLEncoder.encode(query, "UTF-8")
                "https://comix.to/browser?keyword=$encoded&page=${page + 1}"
            } else {
                if (page > 0) "https://comix.to/browser?page=${page + 1}" else baseUrl
            }
        }

        if (isMangaDot) {
            return if (query.isNotBlank()) {
                val encoded = java.net.URLEncoder.encode(query, "UTF-8")
                "https://mangadot.net/search?q=$encoded&page=${page + 1}"
            } else {
                if (page > 0) "https://mangadot.net/browse?page=${page + 1}" else baseUrl
            }
        }

        if (isMangaFire) {
            return if (query.isNotBlank()) {
                val encoded = java.net.URLEncoder.encode(query, "UTF-8")
                "https://mangafire.to/browse?keyword=$encoded&page=${page + 1}"
            } else {
                val cleanBase = if (baseUrl.contains("/browse") || baseUrl.contains("/filter")) {
                    baseUrl
                } else {
                    "https://mangafire.to/browse?sort=chapter_updated_at:desc"
                }
                if (page == 0) {
                    cleanBase
                } else {
                    val sep = if (cleanBase.contains("?")) "&" else "?"
                    "$cleanBase${sep}page=${page + 1}"
                }
            }
        }

        if (isMangaTown) {
            return if (query.isNotBlank()) {
                val encoded = java.net.URLEncoder.encode(query, "UTF-8")
                "https://www.mangatown.com/search?name=$encoded&page=${page + 1}"
            } else {
                val clean = baseUrl.trimEnd('/')
                if (page == 0) {
                    if (clean.endsWith("/directory")) "$clean/" else baseUrl
                } else {
                    if (clean.contains("/directory")) {
                        "https://www.mangatown.com/directory/${page + 1}.htm"
                    } else {
                        "$clean/${page + 1}.htm"
                    }
                }
            }
        }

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

    private fun parseMangaTownList(doc: Document): List<MangaItem> {
        val cards = doc.select("ul.manga_pic_list > li, ul.manga_list > li, ul.line_list > li")
        val items = mutableListOf<MangaItem>()
        for (card in cards) {
            val linkEl = card.selectFirst("a.manga_cover, p.title a, h3.title a, a[href*=/manga/]") ?: continue
            val detailUrl = linkEl.absUrl("href")
            if (detailUrl.isBlank()) continue

            val imgEl = card.selectFirst("img")
            val coverUrl = imgEl?.let {
                it.absUrl("data-src").ifBlank { it.absUrl("src") }
            }.orEmpty()

            val title = card.selectFirst("p.title a, h3.title a")?.text()
                ?.ifBlank { linkEl.attr("title") }
                ?.ifBlank { imgEl?.attr("alt").orEmpty() }
                ?.trim()
                .orEmpty()
                .ifBlank { "Manga" }

            items.add(
                MangaItem(
                    title = title,
                    coverUrl = coverUrl,
                    detailUrl = detailUrl,
                    category = "MangaTown"
                )
            )
        }
        return if (items.isNotEmpty()) items else parseGenericList(doc)
    }

    private fun parseMangaTownChapters(doc: Document): List<MangaChapter> {
        val links = doc.select("ul.chapter_list li a, .detail_list ul li a")
        return links.mapIndexedNotNull { idx, el ->
            val href = el.absUrl("href")
            if (href.isBlank()) return@mapIndexedNotNull null
            val title = el.text().trim().ifBlank { "Chapter ${idx + 1}" }
            MangaChapter(index = idx, title = title, url = href)
        }
    }

    private fun parseMangaTownReaderPages(doc: Document): List<MangaPage> {
        val options = doc.select("div.page_select select option, select.page_select option")
            .filter { opt ->
                val v = opt.attr("value")
                v.isNotBlank() && !v.contains("featured", ignoreCase = true)
            }
        if (options.isNotEmpty()) {
            return options.mapIndexed { idx, opt ->
                val pageUrl = opt.absUrl("value").ifBlank {
                    val raw = opt.attr("value")
                    if (raw.startsWith("//")) "https:$raw" else raw
                }
                MangaPage(index = idx, pageUrl = pageUrl, directImageUrl = null)
            }
        }
        val direct = doc.selectFirst("#image, #viewer img, .read_img img")?.absUrl("src")
        return if (!direct.isNullOrBlank()) {
            listOf(MangaPage(index = 0, pageUrl = doc.location(), directImageUrl = direct))
        } else {
            emptyList()
        }
    }

    private fun parseComixList(doc: Document): List<MangaItem> {
        val items = mutableListOf<MangaItem>()
        val seen = HashSet<String>()
        val rawJson = doc.selectFirst("script#initial-data")?.data()
        if (!rawJson.isNullOrBlank()) {
            runCatching {
                val root = JSONObject(rawJson)
                collectComixMangaObjects(root, items, seen)
            }
        }
        return if (items.isNotEmpty()) items else parseGenericList(doc)
    }

    private fun collectComixMangaObjects(node: Any?, out: MutableList<MangaItem>, seen: MutableSet<String>) {
        when (node) {
            is JSONObject -> {
                val title = node.optString("title")
                val url = node.optString("url")
                val poster = node.optJSONObject("poster")
                if (title.isNotBlank() && url.contains("/title/") && poster != null) {
                    val fullUrl = if (url.startsWith("http")) url else "https://comix.to$url"
                    if (seen.add(fullUrl)) {
                        val rawCover = poster.optString("medium").ifBlank { poster.optString("large") }
                        val coverUrl = when {
                            rawCover.startsWith("http") -> rawCover
                            rawCover.startsWith("/") -> "https://comix.to$rawCover"
                            else -> ""
                        }
                        val lang = node.optString("originalLanguage").uppercase()
                        out.add(
                            MangaItem(
                                title = title,
                                coverUrl = coverUrl,
                                detailUrl = fullUrl,
                                category = if (lang.isNotBlank()) "Comix • $lang" else "Comix"
                            )
                        )
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    collectComixMangaObjects(node.opt(keys.next()), out, seen)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectComixMangaObjects(node.opt(i), out, seen)
                }
            }
        }
    }

    private fun parseComixChapters(doc: Document): List<MangaChapter> {
        val chapters = mutableListOf<MangaChapter>()
        val seen = HashSet<String>()
        val rawJson = doc.selectFirst("script#initial-data")?.data()
        if (!rawJson.isNullOrBlank()) {
            runCatching {
                val root = JSONObject(rawJson)
                collectComixChapterObjects(root, doc.location(), chapters, seen)
            }
        }
        if (chapters.isNotEmpty()) return chapters
        return parseComixDomChapters(doc, doc.location())
    }

    private fun parseComixDomChapters(doc: Document, mangaDetailUrl: String): List<MangaChapter> {
        val chapters = mutableListOf<MangaChapter>()
        val seen = HashSet<String>()
        val titlePath = runCatching { URI(mangaDetailUrl).path.trimEnd('/') }.getOrDefault("")

        for (a in doc.select("a[href*=/title/]")) {
            val href = a.absUrl("href")
            val path = runCatching { URI(href).path.trimEnd('/') }.getOrDefault("")
            // A chapter link under /title/<slug>/<chapter> has an extra path segment beyond titlePath
            if (titlePath.isNotBlank() && path.startsWith("$titlePath/") && path.length > titlePath.length + 1) {
                if (!seen.add(href)) continue
                val lang = a.attr("data-lang")
                    .ifBlank { a.closest("[data-lang]")?.attr("data-lang").orEmpty() }
                    .uppercase()
                val chTitle = a.text().trim().ifBlank { "Chapter ${chapters.size + 1}" }
                chapters.add(
                    MangaChapter(
                        index = chapters.size,
                        title = chTitle,
                        url = href,
                        language = lang
                    )
                )
            }
        }
        return if (chapters.isNotEmpty()) chapters else parseGenericChapters(doc)
    }

    private fun collectComixChapterObjects(
        node: Any?,
        baseUrl: String,
        out: MutableList<MangaChapter>,
        seen: MutableSet<String>
    ) {
        when (node) {
            is JSONObject -> {
                val url = node.optString("url")
                val number = node.optString("number")
                val name = node.optString("name").ifBlank { node.optString("title") }
                if (url.contains("/title/") && (number.isNotBlank() || node.has("chapter_id") || url.contains("chapter", true))) {
                    val fullUrl = if (url.startsWith("http")) url else "https://comix.to$url"
                    if (seen.add(fullUrl)) {
                        val lang = node.optString("language").ifBlank { node.optString("lang") }.uppercase()
                        val chTitle = buildString {
                            if (number.isNotBlank()) append("Ch. $number")
                            if (name.isNotBlank() && name != "null") {
                                if (isNotEmpty()) append(" - ")
                                append(name)
                            }
                            if (isEmpty()) append("Chapter ${out.size + 1}")
                        }
                        out.add(MangaChapter(index = out.size, title = chTitle, url = fullUrl, language = lang))
                    }
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    collectComixChapterObjects(node.opt(keys.next()), baseUrl, out, seen)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectComixChapterObjects(node.opt(i), baseUrl, out, seen)
                }
            }
        }
    }

    private fun parseComixReaderPages(doc: Document): List<MangaPage> {
        val pages = mutableListOf<MangaPage>()
        val seen = HashSet<String>()
        val rawJson = doc.selectFirst("script#initial-data")?.data()
        if (!rawJson.isNullOrBlank()) {
            runCatching {
                val root = JSONObject(rawJson)
                collectImageUrlsFromJson(root, "https://comix.to", pages, seen)
            }
        }
        return if (pages.isNotEmpty()) pages else parseGenericReaderPages(doc)
    }

    private fun collectImageUrlsFromJson(
        node: Any?,
        origin: String,
        out: MutableList<MangaPage>,
        seen: MutableSet<String>
    ) {
        when (node) {
            is String -> {
                val lower = node.lowercase()
                val isImage = lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
                    lower.endsWith(".png") || lower.endsWith(".webp")
                val isUiAsset = lower.contains("avatar") || lower.contains("cover") ||
                    lower.contains("thumb") || lower.contains("icon") ||
                    lower.contains("logo") || lower.contains("banner") ||
                    lower.contains("favicon")
                if (isImage && !isUiAsset) {
                    val full = when {
                        node.startsWith("http") -> node
                        node.startsWith("/") -> "$origin$node"
                        else -> ""
                    }
                    if (full.isNotBlank() && seen.add(full)) {
                        out.add(MangaPage(index = out.size, pageUrl = origin, directImageUrl = full))
                    }
                }
            }
            is JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    collectImageUrlsFromJson(node.opt(keys.next()), origin, out, seen)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectImageUrlsFromJson(node.opt(i), origin, out, seen)
                }
            }
        }
    }

    private fun parseMangaDotList(doc: Document): List<MangaItem> {
        val items = mutableListOf<MangaItem>()
        val seen = HashSet<String>()
        for (a in doc.select("a[href*=/manga/]")) {
            val href = a.absUrl("href")
            if (href.contains("/chapter-")) continue
            if (href.isBlank() || !seen.add(href)) continue
            val img = a.selectFirst("img") ?: a.parent()?.selectFirst("img")
            val cover = img?.let { it.absUrl("data-src").ifBlank { it.absUrl("src") } }.orEmpty()
            val title = a.attr("title")
                .ifBlank { img?.attr("alt").orEmpty() }
                .ifBlank { a.text() }
                .trim()
                .ifBlank { "Manga" }
            items.add(MangaItem(title = title, coverUrl = cover, detailUrl = href, category = "MangaDot"))
        }
        return if (items.isNotEmpty()) items else parseGenericList(doc)
    }

    private fun parseMangaDotChapters(doc: Document): List<MangaChapter> {
        val seen = HashSet<String>()
        val chapters = mutableListOf<MangaChapter>()
        for (a in doc.select("a[href*=/chapter-], a[href*=/chapter/]")) {
            val href = a.absUrl("href")
            if (href.isBlank() || !seen.add(href)) continue
            val lang = a.attr("data-lang")
                .ifBlank { a.closest("[data-lang]")?.attr("data-lang").orEmpty() }
                .uppercase()
            val title = a.text().trim().ifBlank { "Chapter ${chapters.size + 1}" }
            chapters.add(MangaChapter(index = chapters.size, title = title, url = href, language = lang))
        }
        return if (chapters.isNotEmpty()) chapters else parseGenericChapters(doc)
    }

    private fun parseMangaFireList(doc: Document): List<MangaItem> {
        val items = mutableListOf<MangaItem>()
        val cards = doc.select(".unit, .original.card-lg .unit, .manga-list .item")
        for (card in cards) {
            val linkEl = card.selectFirst(".info > a, a.poster, a[href*=/manga/]") ?: continue
            val detailUrl = linkEl.absUrl("href")
            if (detailUrl.isBlank()) continue
            val img = card.selectFirst("img")
            val coverUrl = img?.let { it.absUrl("data-src").ifBlank { it.absUrl("src") } }.orEmpty()
            val title = card.selectFirst(".info > a, .title")?.text()
                ?.ifBlank { linkEl.attr("title") }
                ?.ifBlank { img?.attr("alt").orEmpty() }
                ?.trim()
                .orEmpty()
                .ifBlank { "Manga" }
            items.add(MangaItem(title = title, coverUrl = coverUrl, detailUrl = detailUrl, category = "MangaFire"))
        }
        if (items.isNotEmpty()) return items

        // Fallback: check embedded JSON (if SPA/SSR embeds initial-data)
        val rawJson = doc.selectFirst("script#initial-data")?.data()
        if (!rawJson.isNullOrBlank()) {
            val seen = HashSet<String>()
            runCatching {
                val root = JSONObject(rawJson)
                collectComixMangaObjects(root, items, seen)
            }
            if (items.isNotEmpty()) return items
        }

        // Fallback: direct /title/ or /manga/ links
        val seen = HashSet<String>()
        for (a in doc.select("a[href*=/title/], a[href*=/manga/]")) {
            val href = a.absUrl("href")
            if (href.isBlank() || href.contains("/chapter/") || !seen.add(href)) continue
            val img = a.selectFirst("img") ?: a.parent()?.selectFirst("img") ?: continue
            val cover = img.absUrl("data-src").ifBlank { img.absUrl("src") }
            if (cover.isBlank()) continue
            val title = a.attr("title").ifBlank { img.attr("alt") }.ifBlank { a.text() }.trim().ifBlank { "Manga" }
            items.add(MangaItem(title = title, coverUrl = cover, detailUrl = href, category = "MangaFire"))
        }
        return if (items.isNotEmpty()) items else parseGenericList(doc)
    }

    private fun parseMangaFireChapters(doc: Document): List<MangaChapter> {
        val chapters = mutableListOf<MangaChapter>()
        val seen = HashSet<String>()
        val langContainers = doc.select("[data-lang], .tab-content[data-name=chapter] .list-body")
        if (langContainers.isNotEmpty()) {
            for (container in langContainers) {
                val lang = container.attr("data-lang").uppercase()
                for (a in container.select("a[href]")) {
                    val href = a.absUrl("href")
                    if (href.isBlank() || !seen.add("${href}_$lang")) continue
                    val title = a.text().trim().ifBlank { "Chapter ${chapters.size + 1}" }
                    chapters.add(MangaChapter(index = chapters.size, title = title, url = href, language = lang))
                }
            }
        }
        return if (chapters.isNotEmpty()) chapters else parseGenericChapters(doc)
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
        val scopedImgs = doc.select("#viewer img, .reader img, .page-img img, .chapter-content img, main img")
        val targetImgs = if (scopedImgs.isNotEmpty()) scopedImgs else doc.select("img")

        val images = targetImgs
            .mapNotNull { img ->
                val src = img.absUrl("data-src")
                    .ifBlank { img.absUrl("data-lazy-src") }
                    .ifBlank { img.absUrl("src") }
                val lower = src.lowercase()
                val excluded = lower.isBlank() ||
                    lower.startsWith("data:") ||
                    lower.endsWith(".svg") ||
                    lower.endsWith(".gif") ||
                    lower.contains("logo") ||
                    lower.contains("avatar") ||
                    lower.contains("icon") ||
                    lower.contains("favicon") ||
                    lower.contains("badge")
                if (excluded) null else src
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
