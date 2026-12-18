package app.slabless.data.cards

import android.content.Context
import android.net.Uri
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.grading.PhotoLoader
import app.slabless.data.grading.PreGradeRepository
import app.slabless.di.IoDispatcher
import app.slabless.grading.CardGeometry
import app.slabless.grading.CardPictureCrop
import app.slabless.grading.SideAnalyzer
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import app.slabless.scan.GrayFrame
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.imgcodecs.Imgcodecs

/** A photo turned into a card picture, waiting for "Use this picture". */
sealed interface PreparedPicture {
    data class Ready(val file: File) : PreparedPicture
    /** The card's edges weren't found in the photo. */
    data object CardNotFound : PreparedPicture
    /** The photo couldn't be opened. */
    data object Unreadable : PreparedPicture
}

/**
 * The user's own pictures of cards TCGdex has no picture for (all MEP promos, Dec 2026). One per card (a
 * printing, not a copy), a JPEG of just the card under `filesDir/card-pictures/`, named in `cards.own_picture`.
 * - A pre-grade's front picture is taken automatically for a card linked to it ([adoptPreGradePictures]).
 * - A photo goes through the pre-grade's card finder, which straightens it ([prepare], then [use]).
 * - When TCGdex adds a picture, `CardCache` clears the column and [cleanUp] deletes the file at the next start.
 * Nothing is uploaded; backups with pictures carry them.
 */
@Singleton
class OwnCardPictures internal constructor(
    private val db: SlablessDatabase,
    /** Where the pictures live. */
    val dir: File,
    /** Where photos wait for "Use this picture" (in the cache). */
    private val previewDir: File,
    private val preGrades: PreGradeRepository,
    private val loader: PhotoLoader,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    private val ensureOpenCv: () -> Unit = {},
) {
    @Inject constructor(
        @ApplicationContext context: Context,
        db: SlablessDatabase,
        preGrades: PreGradeRepository,
        loader: PhotoLoader,
        clock: Clock,
        @IoDispatcher io: CoroutineDispatcher,
    ) : this(
        db, File(context.filesDir, DIR), File(context.cacheDir, PREVIEW_DIR), preGrades, loader, clock, io,
        { check(OpenCVLoader.initLocal()) { "Couldn't load OpenCV" } },
    )

    private val cards = db.cardDao()

    fun file(name: String) = File(dir, name)

    /**
     * Keeps giving cards without any picture their newest linked pre-grade's front picture, however the pre-grade
     * got linked. Runs for the app's lifetime (started at app start).
     */
    suspend fun adoptPreGradePictures() {
        cards.observeCardsWantingPreGradePicture().collect { rows ->
            for ((cardId, preGradeIds) in rows.groupBy({ it.cardId }, { it.preGradeId })) {
                // a picture that can't be read is skipped, not the end of the watching
                preGradeIds.firstOrNull { runCatching { fromPreGrade(cardId, it) }.getOrDefault(false) }
            }
        }
    }

    /**
     * Makes pre-grade [preGradeId]'s front picture the picture of [cardId], if the card has none at all. False when
     * it has one, or the pre-grade has no picture.
     */
    suspend fun fromPreGrade(cardId: String, preGradeId: Long): Boolean = withContext(io) {
        val card = cards.getById(cardId) ?: return@withContext false
        if (card.imageSmallUrl != null || card.imageLargeUrl != null || card.ownPicture != null) return@withContext false
        val row = db.preGradeDao().getById(preGradeId) ?: return@withContext false
        val side = preGrades.sideImage(row, back = false) ?: return@withContext false
        ensureOpenCv()
        val framed = Imgcodecs.imread(side.file.path)
        if (framed.empty()) return@withContext false
        val bytes = try {
            CardPictureCrop.card(framed, side.margin).let { c -> try { CardPictureCrop.jpeg(c) } finally { c.release() } }
        } finally {
            framed.release()
        }
        val name = newName(cardId)
        dir.mkdirs()
        file(name).writeBytes(bytes)
        // the user may have added or removed one meanwhile: only set it if there's still none
        if (cards.getById(cardId)?.ownPicture == null) {
            cards.setOwnPicture(cardId, name)
            true
        } else {
            file(name).delete()
            false
        }
    }

    /**
     * The scan's camera frame as the picture of [cardId], when the card has no picture at all (TCGdex's, one of the
     * user's, or an English printing's standing in): the card found in the frame and straightened, as from a photo.
     * Named [SCAN_PREFIX]…: a picture found later (`JapanesePictures`) replaces it, one the user chose never. False
     * when the card has a picture or wasn't found in the frame.
     */
    suspend fun fromScan(cardId: String, frame: GrayFrame): Boolean {
        val card = cards.getById(cardId) ?: return false
        if (card.imageSmallUrl != null || card.imageLargeUrl != null || card.ownPicture != null || card.standInPicture != null) return false
        val bytes = withContext(Dispatchers.Default) {
            ensureOpenCv()
            val bgr = frame.toBgr() ?: return@withContext null
            val upright = Mat()
            try {
                when (frame.rotationDegrees) {
                    90 -> Core.rotate(bgr, upright, Core.ROTATE_90_CLOCKWISE)
                    180 -> Core.rotate(bgr, upright, Core.ROTATE_180)
                    270 -> Core.rotate(bgr, upright, Core.ROTATE_90_COUNTERCLOCKWISE)
                    else -> bgr.copyTo(upright)
                }
                val side = SideAnalyzer().apply { offer(upright) }.finish()
                try {
                    side.bestWarps.firstOrNull()?.let { warp ->
                        CardPictureCrop.card(warp, CardGeometry.MARGIN_PX).let { c -> try { CardPictureCrop.jpeg(c) } finally { c.release() } }
                    }
                } finally {
                    side.release()
                }
            } finally {
                bgr.release()
                upright.release()
            }
        } ?: return false
        return withContext(io) {
            val name = SCAN_PREFIX + newName(cardId)
            dir.mkdirs()
            file(name).writeBytes(bytes)
            // the user may have added one meanwhile
            if (cards.getById(cardId)?.ownPicture == null) {
                cards.setOwnPicture(cardId, name)
                true
            } else {
                file(name).delete()
                false
            }
        }
    }

    /** Finds the card in a photo and straightens it, like Check a photo does; the result waits in the cache. */
    suspend fun prepare(photo: Uri): PreparedPicture {
        val picture = loader.load(photo) ?: return PreparedPicture.Unreadable
        val bytes = withContext(Dispatchers.Default) {
            try {
                val side = SideAnalyzer().apply { offer(picture) }.finish()
                try {
                    side.bestWarps.firstOrNull()?.let { warp ->
                        CardPictureCrop.card(warp, CardGeometry.MARGIN_PX).let { c -> try { CardPictureCrop.jpeg(c) } finally { c.release() } }
                    }
                } finally {
                    side.release()
                }
            } finally {
                picture.release()
            }
        } ?: return PreparedPicture.CardNotFound
        return withContext(io) {
            previewDir.deleteRecursively()
            previewDir.mkdirs()
            // a new name each time, so the picture shown is never an earlier one remembered by the image loader
            PreparedPicture.Ready(File(previewDir, "preview-${clock.millis()}.jpg").apply { writeBytes(bytes) })
        }
    }

    /** "Use this picture": [prepared] (from [prepare]) becomes [cardId]'s picture, replacing any it had. */
    suspend fun use(cardId: String, prepared: File) = withContext(io) {
        val name = newName(cardId)
        dir.mkdirs()
        prepared.copyTo(file(name), overwrite = true)
        prepared.delete()
        val old = cards.getById(cardId)?.ownPictureFile
        cards.setOwnPicture(cardId, name)
        old?.let { file(it).delete() }
    }

    /** "Use your pre-grade picture" on the card page: replaces any picture of the user's. */
    suspend fun useFromPreGrade(cardId: String, preGradeId: Long): Boolean {
        val old = withContext(io) { cards.getById(cardId)?.ownPictureFile }
        cards.setOwnPicture(cardId, null)
        if (!fromPreGrade(cardId, preGradeId)) {
            cards.setOwnPicture(cardId, old)
            return false
        }
        withContext(io) { old?.let { file(it).delete() } }
        return true
    }

    /** "Remove your picture": none again, and a pre-grade's picture isn't taken for it again. */
    suspend fun remove(cardId: String) = withContext(io) {
        val old = cards.getById(cardId)?.ownPictureFile
        cards.setOwnPicture(cardId, REMOVED)
        old?.let { file(it).delete() }
    }

    /**
     * App start: deletes pictures no card points at any more (TCGdex added its own, the card was dropped) and
     * forgets pictures whose file is gone (a backup restored without pictures). Empties the photo previews.
     */
    suspend fun cleanUp() = withContext(io) {
        previewDir.deleteRecursively()
        val named = cards.ownPictures().toSet()
        dir.listFiles()?.filter { it.isFile && it.name !in named }?.forEach { it.delete() }
        named.filterNot { file(it).exists() }.forEach { cards.forgetOwnPicture(it) }
    }

    private fun newName(cardId: String) = cardId.replace(Regex("[^A-Za-z0-9._-]"), "_") + "-" + clock.millis() + ".jpg"

    companion object {
        const val DIR = "card-pictures"
        private const val PREVIEW_DIR = "card-picture-preview"
        /** `cards.own_picture` when the user removed their picture. */
        const val REMOVED = ""
        /** A picture taken from a scan's camera frame ([fromScan]): a better one found later replaces it. */
        const val SCAN_PREFIX = "scan-"
    }
}
