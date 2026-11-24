package app.slabless.ui.grades.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import app.slabless.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

enum class ShareFormat(val mime: String, val extension: String) {
    IMAGE("image/jpeg", "jpg"),
    PDF("application/pdf", "pdf"),
}

/** Writes the 3-page report as a PDF (A4, drawn with Android's built-in [PdfDocument]). */
object ReportPdf {
    fun write(report: PreGradeReport, out: OutputStream) {
        val doc = PdfDocument()
        try {
            repeat(ReportPages.COUNT) { i ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(ReportPages.WIDTH, ReportPages.HEIGHT, i + 1).create())
                ReportPages.draw(page.canvas, report, i)
                doc.finishPage(page)
            }
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }
}

/**
 * Makes the share files on the phone and hands them to Android's share sheet. Nothing is
 * uploaded by the app: the file goes only where the user sends it.
 *
 * Android detail: another app can't read our private files directly. A FileProvider (declared
 * in the manifest, limited to `cache/share/`) gives the receiving app a temporary `content://`
 * link with read permission for just this file.
 */
@Singleton
class PreGradeSharer @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    suspend fun write(report: PreGradeReport, format: ShareFormat): Uri = withContext(io) {
        val file = writeFile(shareDir(context.cacheDir), report, format)
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    fun chooser(uri: Uri, format: ShareFormat, title: String): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = format.mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Pre-grade estimate: $title")
            // also lets the share sheet show a preview of the image
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "Share pre-grade")
    }

    companion object {
        private const val KEEP_MS = 24 * 60 * 60 * 1000L

        /** `cache/share/`, with files from earlier shares older than a day removed. */
        internal fun shareDir(cacheDir: File, now: Long = System.currentTimeMillis()): File {
            val dir = File(cacheDir, "share").apply { mkdirs() }
            dir.listFiles()?.filter { now - it.lastModified() > KEEP_MS }?.forEach { it.delete() }
            return dir
        }

        internal fun writeFile(dir: File, report: PreGradeReport, format: ShareFormat): File {
            val file = File(dir, "${fileName(report.title, report.date)}.${format.extension}")
            file.outputStream().use { out ->
                when (format) {
                    ShareFormat.IMAGE -> SummaryImage.render(report).let { bmp ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
                        bmp.recycle()
                    }
                    ShareFormat.PDF -> ReportPdf.write(report, out)
                }
            }
            return file
        }

        /** "pre-grade-<card>-<date>", safe for any file system. */
        internal fun fileName(title: String, date: String): String {
            // an unlinked pre-grade is just titled "Pre-grade"
            val name = if (title.equals("pre-grade", ignoreCase = true)) "" else "$title-"
            val safe = "pre-grade-$name$date".lowercase()
                .replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-')
            return safe.take(80).trimEnd('-')
        }
    }
}
