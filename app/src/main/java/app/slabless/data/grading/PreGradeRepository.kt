package app.slabless.data.grading

import android.content.Context
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.dao.PreGradeWithCard
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.data.db.entity.FrontLayout
import app.slabless.data.db.entity.PreGradeStatus
import app.slabless.di.IoDispatcher
import app.slabless.grading.CardCorner
import app.slabless.grading.CardFace
import app.slabless.grading.CardGeometry
import app.slabless.grading.DismissedMark
import app.slabless.grading.ECardLayout
import app.slabless.grading.UserFlaw
import app.slabless.grading.Centering
import app.slabless.grading.EdgeLines
import app.slabless.grading.FlawMap
import app.slabless.grading.GradeEstimate
import app.slabless.grading.GradeEstimator
import app.slabless.grading.Confidence
import app.slabless.grading.GradeCategory
import app.slabless.grading.OutlineCheck
import app.slabless.grading.SideInput
import app.slabless.grading.ResultImages
import app.slabless.grading.SurfaceAnswer
import app.slabless.grading.RememberedSpot
import app.slabless.grading.SurfaceResult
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
import org.opencv.core.MatOfInt
import app.slabless.grading.PrintCentering
import org.opencv.core.MatOfByte
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.imgcodecs.Imgcodecs

/**
 * What one side contributes to a saved pre-grade. [image] is a framed warp (card + margin);
 * [outline]: whether the views centering was read from agreed on the card's edges; [surface]: what
 * the surface check found (its crops are saved with the pictures).
 */
class SideResult(val centering: Centering?, val image: Mat?, val outline: OutlineCheck? = null, val surface: SurfaceResult? = null, val views: List<ByteArray> = emptyList())

/** A saved side picture and how many [EdgeLines] units of surroundings it has around the card. */
data class SideImage(val file: File, val margin: Int)

/** A recorded close-up of one quarter, waiting to be analysed in the background. */
data class PendingCloseUp(val face: CardFace, val quarter: CardCorner, val video: File)

@Singleton
class PreGradeRepository internal constructor(
    private val db: SlablessDatabase,
    private val baseDir: File,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
    private val ensureOpenCv: () -> Unit = {},
    /** Spots on card backs the user called Not a flaw: a new back's marks there start as "Seen before". */
    private val rememberedSpots: suspend () -> List<RememberedSpot> = { emptyList() },
    /** Where fronts' views wait for [measureOnPrint]: in the cache, so they're never backed up. */
    private val viewsBase: File = File(baseDir.parentFile, VIEWS_DIR),
) {
    @Inject constructor(
        @ApplicationContext context: Context,
        db: SlablessDatabase,
        clock: Clock,
        @IoDispatcher io: CoroutineDispatcher,
        spots: RememberedSpotsRepository,
    ) : this(db, File(context.filesDir, DIR), clock, io, { check(OpenCVLoader.initLocal()) { "Couldn't load OpenCV" } }, spots::current, File(context.cacheDir, VIEWS_DIR))

    private val dao = db.preGradeDao()

    fun observeAll(): Flow<List<PreGradeWithCard>> = dao.observeAll()
    fun observe(id: Long): Flow<PreGradeWithCard?> = dao.observe(id)
    fun observeLatestForCard(cardId: String): Flow<PreGradeWithCard?> = dao.observeLatestForCard(cardId)
    fun observeLatest(): Flow<PreGradeWithCard?> = dao.observeLatest()
    fun observeForCard(cardId: String): Flow<List<PreGradeWithCard>> = dao.observeForCard(cardId)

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
        /** Measured from gallery photos ("Check a photo"): the estimate is centering only. */
        fromPhoto: Boolean = false,
    ): Long = withContext(io) {
        dao.insert(
            newRow(front, back, cardId, rememberedSpots()).copy(closeUps = closeUps?.let { StoredCloseUps.of(it).encode() }, fromPhoto = fromPhoto).withEstimate(),
        )
    }

    /**
     * Saves a detailed check whose close-ups are still to be analysed (in the background, by
     * [PreGradeAnalysisWorker]): the sides' centering and pictures now, the close-up videos moved out
     * of the cache (the app's start-up clean-up would delete them there) into [videoDir]. No estimate
     * until the analysis finishes. Returns its id.
     */
    suspend fun saveForAnalysis(front: SideResult, back: SideResult?, closeUps: List<PendingCloseUp>, cardId: String? = null): Long =
        withContext(io) {
            val row = newRow(front, back, cardId, rememberedSpots())
            val dir = videoDir(row.imageKey).apply { mkdirs() }
            for (c in closeUps) {
                // the recording's own name (scan_<time>_<side>_q<n>.mp4) is kept: debug copies are named after it
                val name = c.video.name.takeIf { CLOSE_UP_NAME.matches(it) } ?: "scan_${clock.millis()}_${videoSuffix(c.face, c.quarter)}"
                val target = File(dir, name)
                if (!c.video.renameTo(target)) {
                    c.video.copyTo(target, overwrite = true)
                    c.video.delete()
                }
                // debug builds log the phone's tilt next to it: it moves along (kept with the debug copy, deleted with the videos)
                val motion = RecordingFiles.motionFile(c.video)
                if (motion.exists() && !motion.renameTo(RecordingFiles.motionFile(target))) motion.delete()
            }
            dao.insert(
                row.copy(
                    status = PreGradeStatus.ANALYSING, seen = false,
                    analysisTotal = closeUps.size, analysisStartedAt = clock.millis(),
                ).withEstimate(),
            )
        }

    private fun newRow(front: SideResult, back: SideResult?, cardId: String?, spots: List<RememberedSpot>): PreGradeEntity {
        val key = UUID.randomUUID().toString()
        val images = buildMap {
            front.image?.let { put(ResultImages.FRONT, it) }
            back?.image?.let { put(ResultImages.BACK, it) }
        }
        // the possible marks' crops first (small, fixed quality); the pictures get what's left of the budget
        val cropBytes = writeSurfaceCrops(File(baseDir, key), CardFace.FRONT, front.surface) +
            writeSurfaceCrops(File(baseDir, key), CardFace.BACK, back?.surface)
        if (images.isNotEmpty()) ResultImages(budgetBytes = ResultImages.BUDGET_BYTES - cropBytes).write(File(baseDir, key), images)
        if (front.views.isNotEmpty()) {
            val dir = viewsDir(key).apply { mkdirs() }
            front.views.forEachIndexed { i, jpeg -> File(dir, "$i.jpg").writeBytes(jpeg) }
        }
        val surface = StoredSurface.of(front.surface, back?.surface)
        return PreGradeEntity(
            imageKey = key,
            createdAt = clock.millis(),
            cardId = cardId,
            frontLeft = front.centering?.leftMm?.hundredths(),
            frontRight = front.centering?.rightMm?.hundredths(),
            frontTop = front.centering?.topMm?.hundredths(),
            frontBottom = front.centering?.bottomMm?.hundredths(),
            frontLayout = front.centering?.let { c -> front.image?.let { layoutOf(it, c, CardGeometry.MARGIN_PX) } },
            backLeft = back?.centering?.leftMm?.hundredths(),
            backRight = back?.centering?.rightMm?.hundredths(),
            backTop = back?.centering?.topMm?.hundredths(),
            backBottom = back?.centering?.bottomMm?.hundredths(),
            hasBack = back != null,
            frontOutlineViews = front.outline?.compared,
            frontOutlineAgree = front.outline?.agreeing,
            backOutlineViews = back?.outline?.compared,
            backOutlineAgree = back?.outline?.agreeing,
            surface = surface?.encode(),
            userEdits = rememberedAnswers(surface, spots).takeIf { it.isNotEmpty() }?.let { StoredUserEdits(surface = it).encode() },
        )
    }

    private fun layoutOf(framed: Mat, c: Centering, margin: Int): FrontLayout =
        if (ECardLayout.detect(framed, c, margin)) FrontLayout.ECARD else FrontLayout.STANDARD

    /**
     * Looks at the front picture of a pre-grade saved before layouts were recognised ([PreGradeEntity.frontLayout]
     * null) and stores what it shows, with the estimate brought up to date.
     */
    suspend fun checkLayout(id: Long) = withContext(io) {
        val row = dao.getById(id) ?: return@withContext
        if (row.frontLayout != null) return@withContext
        val c = row.frontCentering() ?: return@withContext
        val image = sideImage(row, back = false)
        val layout = if (image == null || !image.file.exists()) {
            FrontLayout.STANDARD
        } else {
            ensureOpenCv()
            val framed = Imgcodecs.imread(image.file.absolutePath)
            try {
                if (framed.empty()) FrontLayout.STANDARD else layoutOf(framed, c, image.margin)
            } finally {
                framed.release()
            }
        }
        dao.update(dao.getById(id)?.copy(frontLayout = layout)?.withEstimate() ?: return@withContext)
    }

    /** The user's choice of front layout (null: as recognised). */
    suspend fun setFrontLayout(id: Long, layout: FrontLayout?) = withContext(io) {
        val row = dao.getById(id) ?: return@withContext
        val edits = StoredUserEdits.decode(row.userEdits).copy(layout = layout?.name)
        dao.update(row.copy(userEdits = edits.encode()).withEstimate())
    }

    /** Saves the crops of one side's possible marks as small JPEGs; returns the bytes written. */
    private fun writeSurfaceCrops(dir: File, face: CardFace, surface: SurfaceResult?): Long {
        if (surface == null || surface.crops.all { it.isEmpty() }) return 0
        dir.mkdirs()
        var total = 0L
        val params = MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, CROP_QUALITY)
        for ((i, crops) in surface.crops.withIndex()) for ((j, crop) in crops.withIndex()) {
            val file = File(dir, StoredSurface.cropName(face, i, j))
            if (Imgcodecs.imwrite(file.absolutePath, crop, params)) total += file.length()
        }
        return total
    }

    suspend fun get(id: Long): PreGradeEntity? = withContext(io) { dao.getById(id) }

    /** Where a pre-grade's close-up videos wait while it's analysed (and for 2 days after it fails). */
    fun videoDir(key: String) = File(baseDir.parentFile, VIDEO_DIR + File.separator + key)

    /**
     * Views of the front kept until the card is known, when [measureOnPrint] uses them. At most [STALE_FAILED_MILLIS]
     * ([expireFailed]), and only until its lines are adjusted by hand.
     */
    private fun viewsDir(key: String) = File(viewsBase, key)

    fun dropViews(row: PreGradeEntity) = viewsDir(row.imageKey).deleteRecursively()

    fun hasViews(row: PreGradeEntity) = viewsDir(row.imageKey).exists()

    /**
     * Measures a full-art front's centering against the linked card's [official] picture ([PrintCentering]) and puts the
     * picture's outline on the card's edge. Nothing changes when it can't be measured surely.
     */
    suspend fun measureOnPrint(id: Long, official: ByteArray) = withContext(io) {
        val row = dao.getById(id) ?: return@withContext
        val image = sideImage(row, back = false)?.takeIf { it.margin == CardGeometry.MARGIN_PX } ?: return@withContext
        val views = viewsDir(row.imageKey).listFiles().orEmpty()
        ensureOpenCv()
        val print = Imgcodecs.imdecode(MatOfByte(*official), Imgcodecs.IMREAD_COLOR)
        val picture = Imgcodecs.imread(image.file.absolutePath)
        try {
            if (print.empty() || picture.empty()) return@withContext
            Imgproc.resize(picture, picture, Size(CardGeometry.FRAMED_WIDTH_PX.toDouble(), CardGeometry.FRAMED_HEIGHT_PX.toDouble()))
            val found = PrintCentering.measure(print, picture, views.map { f -> { Imgcodecs.imread(f.absolutePath) } }) ?: return@withContext
            // unless the user adjusted the lines meanwhile
            if (hasViews(row)) adjust(id, back = false, found.lines)
        } finally {
            print.release(); picture.release()
        }
    }

    /** The close-ups still to analyse, front first, quarters in order. */
    fun pendingCloseUps(row: PreGradeEntity): List<PendingCloseUp> =
        videoDir(row.imageKey).listFiles().orEmpty().mapNotNull { f ->
            val m = CLOSE_UP_NAME.matchEntire(f.name) ?: return@mapNotNull null
            PendingCloseUp(CardFace.valueOf(m.groupValues[1].uppercase()), CardCorner.entries[m.groupValues[2].toInt() - 1], f)
        }.sortedWith(compareBy({ it.face.ordinal }, { it.quarter.ordinal }))

    /** A new attempt at the background analysis starts. */
    suspend fun startAnalysis(id: Long) = withContext(io) {
        val row = dao.getById(id) ?: return@withContext
        dao.update(row.copy(status = PreGradeStatus.ANALYSING, analysisDone = 0, analysisStartedAt = clock.millis()))
    }

    suspend fun setAnalysisProgress(id: Long, done: Int) = withContext(io) { dao.setAnalysisDone(id, done) }

    /**
     * The background analysis finished: its close-up findings are saved, the estimate worked out, the
     * result marked new, and the videos deleted.
     */
    suspend fun finishAnalysis(id: Long, closeUps: Map<Pair<CardFace, CardCorner>, FlawMap>) = withContext(io) {
        val row = dao.getById(id) ?: return@withContext
        dao.update(
            row.copy(
                closeUps = StoredCloseUps.of(closeUps).encode(), status = PreGradeStatus.READY, seen = false,
                analysisDone = row.analysisTotal,
            ).withEstimate(),
        )
        videoDir(row.imageKey).deleteRecursively()
    }

    /** The analysis failed for good: the row says so, and its videos are kept for a retry ([STALE_FAILED_MILLIS]). */
    suspend fun markFailed(id: Long) = withContext(io) {
        val row = dao.getById(id) ?: return@withContext
        dao.update(row.copy(status = PreGradeStatus.FAILED))
    }

    suspend fun markSeen(id: Long) = withContext(io) { dao.markSeen(id) }

    /** Pre-grades still waiting for their analysis (to make sure their work is queued after a restart). */
    suspend fun analysing(): List<PreGradeEntity> = withContext(io) { dao.withStatus(PreGradeStatus.ANALYSING) }

    /**
     * Failed analyses older than 2 days: their videos are deleted and what was measured is kept as a
     * detailed check whose close-ups couldn't be analysed (centering, corners "–").
     */
    suspend fun expireFailed() = withContext(io) {
        val now = clock.millis()
        for (row in dao.withStatus(PreGradeStatus.FAILED)) {
            if (now - (row.analysisStartedAt ?: row.createdAt) < STALE_FAILED_MILLIS) continue
            videoDir(row.imageKey).deleteRecursively()
            dao.update(row.copy(status = PreGradeStatus.READY, closeUps = StoredCloseUps.of(emptyMap()).encode()).withEstimate())
        }
        viewsBase.listFiles().orEmpty().forEach { if (now - it.lastModified() > STALE_FAILED_MILLIS) it.deleteRecursively() }
    }

    private fun videoSuffix(face: CardFace, quarter: CardCorner) = "${face.name.lowercase()}_q${quarter.ordinal + 1}.mp4"

    /** Adds a flaw the user marked by hand; the estimate is worked out again. */
    suspend fun addFlaw(id: Long, flaw: UserFlaw) = editUser(id) { it.copy(added = it.added + StoredUserFlaw.of(flaw)) }

    suspend fun removeFlaw(id: Long, flaw: UserFlaw) = editUser(id) { e -> e.copy(added = e.added.filterNot { it.toFlaw() == flaw }) }

    /**
     * The user's answer about one of the surface check's possible marks (replacing any earlier one): a
     * flaw of [SurfaceAnswer.type]/[SurfaceAnswer.severity] counts like one added by hand.
     */
    suspend fun answerSurfaceMark(id: Long, answer: SurfaceAnswer) = editUser(id) { e ->
        e.copy(surface = e.surface.filterNot { it.face == answer.face.name && it.mark == answer.mark } + StoredSurfaceAnswer.of(answer))
    }

    /** Takes back the answer about a possible mark (Undo): it's waiting to be checked again. */
    suspend fun clearSurfaceAnswer(id: Long, face: CardFace, mark: Int) = editUser(id) { e ->
        e.copy(surface = e.surface.filterNot { it.face == face.name && it.mark == mark })
    }

    /** The crops of a side's [mark]-th possible mark that are on this phone (none after a restore elsewhere). */
    fun surfaceCrops(row: PreGradeEntity, face: CardFace, mark: Int): List<File> {
        val count = StoredSurface.decode(row.surface)?.side(face)?.marks?.getOrNull(mark)?.crops ?: return emptyList()
        return (0 until count).mapNotNull { imageFile(row, StoredSurface.cropName(face, mark, it)) }
    }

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

    /** Deletes the pre-grade, its images and any close-up videos still waiting. */
    suspend fun delete(id: Long) = withContext(io) {
        val row = dao.getById(id) ?: return@withContext
        dao.deleteById(id)
        imageDir(row.imageKey).deleteRecursively()
        videoDir(row.imageKey).deleteRecursively()
        viewsDir(row.imageKey).deleteRecursively()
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
        if (!back) viewsDir(row.imageKey).deleteRecursively()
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
        const val VIDEO_DIR = "pregrade-videos"
        const val VIEWS_DIR = "pregrade-views"
        const val STALE_FAILED_MILLIS = 2L * 24 * 60 * 60 * 1000
        private const val CROP_QUALITY = 80
        /** A close-up recording's name: scan_<time>_<front|back>_q<1-4>.mp4. */
        private val CLOSE_UP_NAME = Regex("scan_\\d+_(front|back)_q([1-4])\\.mp4")
    }
}

/**
 * Works out the estimate from the stored measurements: centering of each side and, after a
 * detailed check, the close-up marks. Null when the front's centering wasn't measured, or when
 * nothing else is left once centering the outline check doubts is left out.
 */
fun estimateOf(row: PreGradeEntity): GradeEstimate? {
    val front = row.frontCenteringGraded() ?: return null
    val maps = StoredCloseUps.decode(row.closeUps)?.toMaps().orEmpty()
    fun quarters(face: CardFace) = maps.filterKeys { it.first == face }.mapKeys { it.key.second }
    val back = row.backCentering()?.takeIf { row.hasBack }
    val edits = StoredUserEdits.decode(row.userEdits)
    val surface = StoredSurface.decode(row.surface)
    val estimate = GradeEstimator.estimateOrNull(
        SideInput(front, quarters(CardFace.FRONT), centeringDoubtful = row.edgesUnclear(CardFace.FRONT) != null),
        back?.let { SideInput(it, quarters(CardFace.BACK), centeringDoubtful = row.edgesUnclear(CardFace.BACK) != null) },
        userFlaws = edits.flaws() + confirmedFlaws(surface, edits.surfaceAnswers()),
        dismissed = edits.dismissedMarks(),
        surfaceChecked = surface?.checked == true,
    )
    return if (row.fromPhoto) estimate?.centeringOnly() else estimate
}

/**
 * A photo check's estimate: the centering grade alone (no overall grade: corners, edges and surface can't be graded
 * from a photo), low confidence. Lists and the slab label show that one number.
 */
fun GradeEstimate.centeringOnly(): GradeEstimate? {
    val c = categories[GradeCategory.CENTERING] ?: return null
    return copy(
        low = c, high = c, likely = c, confidence = Confidence.LOW,
        categories = mapOf(GradeCategory.CENTERING to c), corners = emptyList(), edges = emptyList(),
        reasons = reasons.filter { it.category == GradeCategory.CENTERING },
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

/** The row with its stored range brought up to date (lists and Home read these columns); none while analysing. */
fun PreGradeEntity.withEstimate(): PreGradeEntity {
    val e = estimateOf(this)?.takeIf { status == PreGradeStatus.READY } ?: return copy(gradeLow = null, gradeHigh = null, gradeLikely = null)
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

/** The front's layout in use: the user's choice, else what its picture showed (null: not looked at yet). */
fun PreGradeEntity.frontLayoutInUse(): FrontLayout? =
    StoredUserEdits.decode(userEdits).layout?.let { enumValueOrNull<FrontLayout>(it) } ?: frontLayout

/** The front's centering as graded: against the e-Card template ([ECardLayout.allowFor]) when that layout is in use. */
fun PreGradeEntity.frontCenteringGraded(): Centering? =
    frontCentering()?.let { if (frontLayoutInUse() == FrontLayout.ECARD) ECardLayout.allowFor(it) else it }

fun PreGradeEntity.backCentering(): Centering? =
    centering(backLeft, backRight, backTop, backBottom)

private fun centering(l: Int?, r: Int?, t: Int?, b: Int?): Centering? {
    if (l == null || r == null || t == null || b == null) return null
    return Centering(l.mmFromHundredths(), r.mmFromHundredths(), t.mmFromHundredths(), b.mmFromHundredths(), confidence = 1.0)
}
