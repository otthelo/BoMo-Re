package com.bomore.reader.ui.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.bomore.reader.model.BookFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.util.zip.ZipFile

object CoverExtractor {

    suspend fun extractCover(
        context: Context,
        uriString: String,
        bookId: String,
        format: BookFormat
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val coverDir = File(context.filesDir, "book_covers").apply { mkdirs() }
            val outFile = File(coverDir, "$bookId.jpg")
            if (outFile.exists() && outFile.length() > 0) {
                return@runCatching outFile.absolutePath
            }

            when (format) {
                BookFormat.PDF -> extractPdfCover(context, Uri.parse(uriString), outFile)
                BookFormat.EPUB -> extractEpubCover(context, Uri.parse(uriString), outFile)
            }
        }.getOrNull()
    }

    private fun extractPdfCover(context: Context, uri: Uri, outFile: File): String? {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return null
        return pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                if (renderer.pageCount <= 0) return null
                renderer.openPage(0).use { page ->
                    val width = 480
                    val height = (width.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    outFile.outputStream().use { out ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
                    }
                    bmp.recycle()
                    outFile.absolutePath
                }
            }
        }
    }

    private fun extractEpubCover(context: Context, uri: Uri, outFile: File): String? {
        val tempZip = File(context.cacheDir, "tmp_cover_${uri.toString().hashCode()}.epub")
        context.contentResolver.openInputStream(uri)?.use { input ->
            tempZip.outputStream().use { output -> input.copyTo(output) }
        } ?: return null

        return try {
            ZipFile(tempZip).use { zip ->
                val containerEntry = zip.getEntry("META-INF/container.xml") ?: return null
                val containerXml = zip.getInputStream(containerEntry).bufferedReader().readText()
                val opfPath = Jsoup.parse(containerXml, "", Parser.xmlParser())
                    .selectFirst("rootfile")?.attr("full-path") ?: return null
                val opfEntry = zip.getEntry(opfPath) ?: return null
                val opfDir = opfPath.substringBeforeLast("/", "")
                val opfDoc = Jsoup.parse(
                    zip.getInputStream(opfEntry).bufferedReader().readText(),
                    "",
                    Parser.xmlParser()
                )

                val coverId = opfDoc.selectFirst("meta[name=cover]")?.attr("content")
                val manifestItems = opfDoc.select("manifest item")
                val coverHref = manifestItems.firstOrNull {
                    it.attr("properties").contains("cover-image", ignoreCase = true)
                }?.attr("href")
                    ?: coverId?.let { cid ->
                        manifestItems.firstOrNull { it.attr("id") == cid }?.attr("href")
                    }
                    ?: manifestItems.firstOrNull {
                        it.attr("media-type").startsWith("image/") &&
                            it.attr("href").contains("cover", ignoreCase = true)
                    }?.attr("href")
                    ?: manifestItems.firstOrNull {
                        it.attr("media-type").startsWith("image/")
                    }?.attr("href")

                if (coverHref.isNullOrBlank()) return null
                val fullEntryPath = if (opfDir.isBlank()) coverHref else "$opfDir/$coverHref"
                val imgEntry = zip.getEntry(fullEntryPath) ?: return null
                zip.getInputStream(imgEntry).use { input ->
                    outFile.outputStream().use { output -> input.copyTo(output) }
                }
                outFile.absolutePath
            }
        } finally {
            runCatching { tempZip.delete() }
        }
    }
}
