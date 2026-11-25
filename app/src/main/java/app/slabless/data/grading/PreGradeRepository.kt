package app.slabless.data.grading

import android.content.Context
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.dao.PreGradeWithCard
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.di.IoDispatcher
import app.slabless.grading.CardCorner
import app.slabless.grading.CardFace
import app.slabless.grading.CardGeometry
import app.slabless.grading.DismissedMark
import app.slabless.grading.UserFlaw
import app.slabless.grading.Centering
import app.slabless.grading.EdgeLines
import app.slabless.grading.FlawMap
import app.slabless.grading.GradeEstimate
import app.slabless.grading.GradeEstimator
import app.slabless.grading.OutlineCheck
import app.slabless.grading.SideInput
import app.slabless.grading.ResultImages
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.core.Mat

/**
 * What one side contributes to a saved pre-grade. [image] is a framed warp (card + margin);
 * [outline]: whether the views centering was read from agreed on the card's edges.
 */
class SideResult(val centering: Centering?, val image: Mat?, val outline: OutlineCheck? = null)

/** A saved side picture and how many [EdgeLines] units of surroundings it has around the card. */
data class SideImage(val file: File, val margin: Int)

@Singleton
class PreGradeRepository internal constructor(
    private val db: SlablessDatabase,
    private val baseDir: File,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    private val ensureOpenCv: () -> Unit = {},
) {
    @Inject constructor(
        @ApplicationContext context: Context,
        db: SlablessDatabase,
        clock: Clock,
        @IoDispatcher io: CoroutineDispatcher,
    ) : this(db, File(context.filesDir, DIR), clock, io, { check(OpenCVLoader.initLocal()) { "Couldn't load OpenCV" } })

    private val dao = db.preGradeDao()

    fun observeAll(): Flow<List<PreGradeWithCard>> = dao.observeAll()
    fun observe(id: Long): Flow<PreGradeWithCard?> = dao.observe(id)
    fun observeLatestForCard(cardId: String): Flow<PreGradeWithCard?> = dao.observeLatestForCard(cardId)

    /**
     * Saves a finished pre-grade and its images (kept under 1 MB), with the close-up findings of a
     * detailed check and the estimate worked out from everything. Returns its id.
     */
    suspend fun save(
        front: SideResult,
        back: SideResult?,
        cardId: String? = null,
        /** Null for a quick check; after a detailed check, the close-ups that could be lined up (maybe none). */
        closeUps: Map<Pair<CardFace, CardCorner>, FlawMap>? = null,
    ): Long = withContext(io) {
        val key = UUID.randomUUID().toString()
        val images = buildMap {
            front.image?.let { put(ResultImages.FRONT, it) }
            back?.image?.let { put(ResultImages.BACK, it) }
        }
        if (images.isNotEmpty()) ResultImages().write(File(baseDir, key), images)
        dao.insert(
            PreGradeEntity(
                imageKey = key,
                createdAt = clock.millis(),
                cardId = cardId,
                frontLeft = front.centering?.leftMm?.hundredths(),
                frontRight = front.centering?.rightMm?.hundredths(),
                frontTop = front.centering?.topMm?.hundredths(),
                frontBottom = front.centering?.bottomMm?.hundredths(),
                backLeft = back?.centering?.leftMm?.hundredths(),
                backRight = back?.centering?.rightMm?.hundredths(),
                backTop = back?.centering?.topMm?.hundredths(),
                backBottom = back?.centering?.bottomMm?.hundredths(),
                hasBack = back != null,
                closeUps = closeUps?.let { StoredCloseUps.of(it).encode() },
                frontOutlineViews = front.outline?.compared,
                frontOutlineAgree = front.outline?.agreeing,
                backOutlineViews = back?.outline?.compared,
                backOutlineAgree = back?.outline?.agreeing,
            ).withEstimate(),
        )
    }

    /** Adds a flaw the user marked by hand; the estimate is worked out again. */
    suspend fun addFlaw(id: Long, flaw: UserFlaw) = editUser(id) { it.copy(added = it.added + StoredUserFlaw.of(flaw)) }

    suspend fun removeFlaw(id: Long, flaw: UserFlaw) = editUser(id) { e -> e.copy(added = e.added.filterNot { it.toFlaw() == flaw }) }

    /** The user says a detected mark isn't a flaw: it's left out of the estimate (undo with [restoreMark]). */
    suspend fun dismissMark(id: Long, mark: DismissedMark) = editUser(id) { it.copy(dismissed = it.dismissed + StoredDismissed.of(mark)) }

    suspend fun restoreMark(id: Long, mark: DismissedMark) = editUser(id) { e -> e.copy(dismissed = e.dismissed.filterNot { it.toMark() == mark }) }

    private suspend fun editUser(id: Long, change: (StoredUserEdits) -> StoredUserEdits) = withContext(io) {
        val row = dao.getById(id) ?: return@withContext
        dao.update(row.copy(userEdits = change(StoredUserEdits.decode(row.userEdits)).encode()).withEstimate())
    }

    /** The estimate for a saved pre-grade, worked out from its centering and close-up marks. */
    fun estimate(row: PreGradeEntity): GradeEstimate? = estimateOf(row)

    suspend fun linkCard(id: Long, cardId: String?) {
        val row = dao.getById(id) ?: return
        dao.update(row.copy(cardId = cardId))
    }

    /** Deletes the pre-grade and its images. */
    suspend fun delete(id: Long) = withContext(io) {
        val row = dao.getById(id) ?: return@withContext
        dao.deleteById(id)
        imageDir(row.imageKey).deleteRecursively()
    }

    fun imageFile(row: PreGradeEntity, name: String): File? = File(imageDir(row.imageKey), name).takeIf { it.exists() }

    /** The saved picture of one side (framed, or a first-version picture without margin). */
    fun sideImage(row: PreGradeEntity, back: Boolean): SideImage? {
        imageFile(row, if (back) ResultImages.BACK else ResultImages.FRONT)?.let { return SideImage(it, CardGeometry.MARGIN_PX) }
        imageFile(row, if (back) ResultImages.FRAMED40_BACK else ResultImages.FRAMED40_FRONT)?.let { return SideImage(it, 40) }
        return imageFile(row, if (back) ResultImages.LEGACY_BACK else ResultImages.LEGACY_FRONT)?.let { SideImage(it, 0) }
    }

    /**
     * Saves lines the user adjusted by hand: new border widths, and if the card's edges were
     * moved, the picture is redrawn so they are back at the standard place.
     */
    suspend fun adjust(id: Long, back: Boolean, lines: EdgeLines) = withContext(io) {
        val row = dao.getById(id) ?: return@withContext
        if (lines.edgesMoved) {
            sideImage(row, back)?.let { image ->
                ensureOpenCv()
                ResultImages().recrop(image.file.parentFile!!, image.file.name, lines.recrop(), lines.width, lines.height)
            }
        }
        val c = lines.centering()
        dao.update(
            if (back) {
                // the user has now checked this side's lines: the outline check's doubt no longer applies
                row.copy(
                    backLeft = c.leftMm.hundredths(), backRight = c.rightMm.hundredths(), backTop = c.topMm.hundredths(), backBottom = c.bottomMm.hundredths(),
                    backOutlineViews = null, backOutlineAgree = null,
                )
            } else {
                row.copy(
                    frontLeft = c.leftMm.hundredths(), frontRight = c.rightMm.hundredths(), frontTop = c.topMm.hundredths(), frontBottom = c.bottomMm.hundredths(),
                    frontOutlineViews = null, frontOutlineAgree = null,
                )
            }.withEstimate(), // centering changed, so may the grade
        )
    }

    fun imageDir(key: String) = File(baseDir, key)

    private fun Double.hundredths(): Int = (this * 100).roundToInt()

    companion object {
        const val DIR = "pregrades"
    }
}

/**
 * Works out the estimate from the stored measurements: centering of each side and, after a
 * detailed check, the close-up marks. Null when the front's centering wasn't measured, or when
 * nothing else is left once centering the outline check doubts is left out.
 */
fun estimateOf(row: PreGradeEntity): GradeEstimate? {
    val front = row.frontCentering() ?: return null
    val maps = StoredCloseUps.decode(row.closeUps)?.toMaps().orEmpty()
    fun quarters(face: CardFace) = maps.filterKeys { it.first == face }.mapKeys { it.key.second }
    val back = row.backCentering()?.takeIf { row.hasBack }
    val edits = StoredUserEdits.decode(row.userEdits)
    return GradeEstimator.estimateOrNull(
        SideInput(front, quarters(CardFace.FRONT), centeringDoubtful = row.edgesUnclear(CardFace.FRONT) != null),
        back?.let { SideInput(it, quarters(CardFace.BACK), centeringDoubtful = row.edgesUnclear(CardFace.BACK) != null) },
        userFlaws = edits.flaws(),
        dismissed = edits.dismissedMarks(),
    )
}

/**
 * The outline check of one side when it found the card's edges unclear (so its centering isn't
 * trusted), else null: also null for older rows and once the user adjusted that side's lines.
 */
fun PreGradeEntity.edgesUnclear(face: CardFace): OutlineCheck? {
    val views = if (face == CardFace.FRONT) frontOutlineViews else backOutlineViews
    val agree = if (face == CardFace.FRONT) frontOutlineAgree else backOutlineAgree
    if (views == null || agree == null) return null
    return OutlineCheck(views, agree).takeIf { it.unreliable }
}

/** The row with its stored range brought up to date (lists and Home read these columns). */
fun PreGradeEntity.withEstimate(): PreGradeEntity {
    val e = estimateOf(this) ?: return copy(gradeLow = null, gradeHigh = null, gradeLikely = null)
    return copy(gradeLow = e.low, gradeHigh = e.high, gradeLikely = e.likely)
}

/** mm from hundredths stored in the database. */
/**
 * The corners measured up close: null after a quick check, else the close-ups that could be lined
 * up (empty when a detailed check's close-ups all failed).
 */
fun PreGradeEntity.closeUpCorners(): Set<Pair<CardFace, CardCorner>>? = StoredCloseUps.decode(closeUps)?.toMaps()?.keys

fun Int.mmFromHundredths(): Double = this / 100.0

/** Centering of one side from the stored columns, or null if not measured. */
fun PreGradeEntity.frontCentering(): Centering? =
    centering(frontLeft, frontRight, frontTop, frontBottom)

fun PreGradeEntity.backCentering(): Centering? =
    centering(backLeft, backRight, backTop, backBottom)

private fun centering(l: Int?, r: Int?, t: Int?, b: Int?): Centering? {
    if (l == null || r == null || t == null || b == null) return null
    return Centering(l.mmFromHundredths(), r.mmFromHundredths(), t.mmFromHundredths(), b.mmFromHundredths(), confidence = 1.0)
}
