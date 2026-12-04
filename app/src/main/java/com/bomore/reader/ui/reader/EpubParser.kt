package com.bomore.reader.ui.reader

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.util.zip.ZipFile

data class EpubChapter(
    val index: Int,
    val title: String,
    val htmlContent: String
)

data class EpubBook(
    val title: String,
    val chapters: List<EpubChapter>
)

object EpubParser {

    suspend fun parse(context: Context, uriString: String): Result<EpubBook> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(uriString)
            val tempFile = File(context.cacheDir, "active_epub_${uriString.hashCode()}.epub")
            context.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: error("File EPUB tidak dapat dibaca")

            ZipFile(tempFile).use { zip ->
                val containerEntry = zip.getEntry("META-INF/container.xml")
                    ?: error("container.xml tidak ditemukan di EPUB")
                val containerXml = zip.getInputStream(containerEntry).bufferedReader().readText()
                val containerDoc = Jsoup.parse(containerXml, "", Parser.xmlParser())
                val opfPath = containerDoc.selectFirst("rootfile")?.attr("full-path")
                    ?: error("Path OPF tidak ditemukan")

                val opfEntry = zip.getEntry(opfPath) ?: error("File OPF tidak ditemukan: $opfPath")
                val opfDir = opfPath.substringBeforeLast("/", "")
                val opfXml = zip.getInputStream(opfEntry).bufferedReader().readText()
                val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())

                val bookTitle = opfDoc.selectFirst("metadata title, dc\\:title")?.text()
                    ?.ifBlank { "Ebook EPUB" } ?: "Ebook EPUB"

                val manifest = mutableMapOf<String, String>()
                for (item in opfDoc.select("manifest item")) {
                    val id = item.attr("id")
                    val href = item.attr("href")
                    if (id.isNotBlank() && href.isNotBlank()) {
                        manifest[id] = resolveZipPath(opfDir, href)
                    }
                }

                val spineIds = opfDoc.select("spine itemref").mapNotNull {
                    it.attr("idref").takeIf { id -> id.isNotBlank() }
                }

                val chapters = spineIds.mapIndexedNotNull { idx, idRef ->
                    val chapterPath = manifest[idRef] ?: return@mapIndexedNotNull null
                    val entry = zip.getEntry(chapterPath) ?: return@mapIndexedNotNull null
                    val rawHtml = zip.getInputStream(entry).bufferedReader().readText()
                    val doc = Jsoup.parse(rawHtml)
                    val chapterTitle = doc.selectFirst("h1, h2, h3, title")?.text()
                        ?.takeIf { it.isNotBlank() } ?: "Bab ${idx + 1}"

                    // Strip external scripts for safety
                    doc.select("script").remove()
                    EpubChapter(
                        index = idx,
                        title = chapterTitle,
                        htmlContent = doc.body()?.html() ?: rawHtml
                    )
                }

                EpubBook(title = bookTitle, chapters = chapters)
            }
        }
    }

    private fun resolveZipPath(baseDir: String, relativeHref: String): String {
        val cleanHref = relativeHref.substringBefore("#")
        return if (baseDir.isBlank()) cleanHref else "$baseDir/$cleanHref"
    }
}
