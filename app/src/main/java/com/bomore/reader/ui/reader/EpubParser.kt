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
    val htmlContent: String,
    val baseUrl: String
)

data class EpubBook(
    val title: String,
    val chapters: List<EpubChapter>
)

object EpubParser {

    suspend fun parse(context: Context, uriString: String): Result<EpubBook> = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(uriString)
            val hash = uriString.hashCode()
            val tempFile = File(context.cacheDir, "active_epub_$hash.epub")
            context.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: error("File EPUB tidak dapat dibaca")

            val extractDir = File(context.cacheDir, "epub_extracted_$hash")
            if (!extractDir.exists()) {
                extractDir.mkdirs()
            }

            ZipFile(tempFile).use { zip ->
                // Extract all assets (images, fonts, CSS) so WebView can resolve relative paths
                val canonicalRoot = extractDir.canonicalPath
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val outFile = File(extractDir, entry.name)
                    // Prevent Zip Slip
                    if (!outFile.canonicalPath.startsWith(canonicalRoot + File.separator)) continue
                    outFile.parentFile?.mkdirs()
                    if (!outFile.exists() || outFile.length() != entry.size) {
                        zip.getInputStream(entry).use { input ->
                            outFile.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                    }
                }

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

                    val chapterDir = File(extractDir, chapterPath).parentFile ?: extractDir
                    val baseUrl = "file://${chapterDir.absolutePath}/"

                    EpubChapter(
                        index = idx,
                        title = chapterTitle,
                        htmlContent = doc.body()?.html() ?: rawHtml,
                        baseUrl = baseUrl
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
