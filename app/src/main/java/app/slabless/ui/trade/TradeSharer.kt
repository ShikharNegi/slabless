package app.slabless.ui.trade

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import app.slabless.R
import app.slabless.data.cards.OwnCardPictures
import app.slabless.data.db.entity.OwnPictureRef
import app.slabless.di.IoDispatcher
import app.slabless.ui.grades.share.PreGradeSharer
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Makes the trade pictures and hands them to Android's share sheet (as the pre-grade share does: files in
 * `cache/share/`, a FileProvider link each, nothing uploaded by the app). Card pictures come through Coil, the same
 * image loader the screens use, so pictures already seen are read from its cache.
 */
@Singleton
class TradeSharer @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    val fonts: TradeFonts by lazy {
        fun font(id: Int) = ResourcesCompat.getFont(context, id) ?: android.graphics.Typeface.DEFAULT
        TradeFonts(font(R.font.inter_regular), font(R.font.inter_medium), font(R.font.inter_semibold), font(R.font.jetbrains_mono_semibold))
    }

    /** Loads card pictures as software bitmaps (a Canvas can't draw hardware ones); a failed one is null. */
    suspend fun loadPictures(addresses: Collection<String>): Map<String, Bitmap?> = coroutineScope {
        val loader = SingletonImageLoader.get(context)
        addresses.distinct().map { address ->
            async {
                val model: Any = OwnPictureRef.fileName(address)?.let { File(File(context.filesDir, OwnCardPictures.DIR), it) } ?: address
                val request = ImageRequest.Builder(context).data(model).allowHardware(false).build()
                address to (loader.execute(request) as? SuccessResult)?.image?.toBitmap()
            }
        }.awaitAll().toMap()
    }

    suspend fun write(pictures: List<Bitmap>, title: String): List<Uri> = withContext(io) {
        val dir = PreGradeSharer.shareDir(context.cacheDir)
        val base = fileName(title)
        pictures.mapIndexed { i, bmp ->
            val file = File(dir, if (pictures.size > 1) "$base-${i + 1}.jpg" else "$base.jpg")
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
    }

    fun chooser(uris: List<Uri>): Intent {
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.single())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }.apply {
            type = "image/jpeg"
            clipData = ClipData.newRawUri(null, uris.first()).also { clip -> uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "Share trade list")
    }

    companion object {
        /** "trades-<title>", safe for any file system. */
        internal fun fileName(title: String): String =
            "trades-$title".lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-').take(60).trimEnd('-')
    }
}
