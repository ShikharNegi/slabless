package app.slabless.data.grading

import android.content.Context
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.dao.PreGradeWithCard
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.di.IoDispatcher
import app.slabless.grading.Centering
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
import org.opencv.core.Mat

/** What one side contributes to a saved pre-grade. */
class SideResult(val centering: Centering?, val image: Mat?)

@Singleton
class PreGradeRepository internal constructor(
    private val db: SlablessDatabase,
    private val baseDir: File,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
) {
    @Inject constructor(
        @ApplicationContext context: Context,
        db: SlablessDatabase,
        clock: Clock,
        @IoDispatcher io: CoroutineDispatcher,
    ) : this(db, File(context.filesDir, DIR), clock, io)

    private val dao = db.preGradeDao()

    fun observeAll(): Flow<List<PreGradeWithCard>> = dao.observeAll()
    fun observe(id: Long): Flow<PreGradeWithCard?> = dao.observe(id)
    fun observeLatestForCard(cardId: String): Flow<PreGradeWithCard?> = dao.observeLatestForCard(cardId)

    /** Saves a finished pre-grade and its images (kept under 1 MB). Returns its id. */
    suspend fun save(front: SideResult, back: SideResult?, cardId: String? = null): Long = withContext(io) {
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
            ),
        )
    }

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

    fun imageDir(key: String) = File(baseDir, key)

    private fun Double.hundredths(): Int = (this * 100).roundToInt()

    companion object {
        const val DIR = "pregrades"
    }
}

/** mm from hundredths stored in the database. */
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
