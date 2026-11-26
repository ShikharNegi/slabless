package app.slabless.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import app.slabless.BuildConfig
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.BinderColors
import app.slabless.data.db.entity.BinderEntity
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.db.entity.PendingScanStatus
import app.slabless.data.db.entity.CardLinkStatus
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.data.db.entity.PreGradeStatus
import app.slabless.data.grading.candidateIds
import app.slabless.data.grading.withEstimate
import app.slabless.data.db.entity.PriceHistoryEntity
import app.slabless.data.db.entity.PriceSource
import app.slabless.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Export and restore of the whole collection.
 *
 * Files are read/written through [Uri]s from Android's file picker (Storage Access
 * Framework), so the app needs no storage permission and the user decides where the
 * file lives (Downloads, Google Drive, ...).
 */
@Singleton
class BackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: SlablessDatabase,
    private val clock: Clock,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val dao = db.backupDao()

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true // files from newer app versions still load if compatible
        encodeDefaults = true
    }

    // ---- Build / encode / decode ------------------------------------------------------

    suspend fun build(): BackupFile = withContext(io) {
        db.withTransaction {
            val copies = dao.allCopies()
            val pending = dao.allPending()
            // only finished pre-grades: one still analysing (or failed) depends on videos on this phone
            val preGrades = db.preGradeDao().all().filter { it.status == PreGradeStatus.READY }
            val cardIds = (copies.map { it.cardId } + pending.flatMap { it.candidates } + preGrades.flatMap { listOfNotNull(it.cardId) + it.candidateIds() }).distinct()
            BackupFile(
                exportedAt = clock.millis(),
                appVersion = BuildConfig.VERSION_NAME,
                cards = cardIds.chunked(CHUNK).flatMap { dao.cards(it) }.map { it.toBackup() },
                variants = cardIds.chunked(CHUNK).flatMap { dao.variants(it) }.map { it.toBackup() },
                copies = copies.map { it.toBackup() },
                history = copies.map { it.cardId }.distinct().chunked(CHUNK).flatMap { dao.history(it) }.map { it.toBackup() },
                pending = pending.map { it.toBackup() },
                binders = dao.allBinders().map { BackupBinder(it.id, it.name, it.color, it.sortOrder, it.createdAt) },
                preGrades = preGrades.map {
                    BackupPreGrade(
                        it.imageKey, it.createdAt, it.cardId,
                        listOf(it.frontLeft, it.frontRight, it.frontTop, it.frontBottom),
                        listOf(it.backLeft, it.backRight, it.backTop, it.backBottom),
                        it.hasBack, it.gradeLow, it.gradeHigh, it.gradeLikely, it.closeUps, it.userEdits,
                        frontOutline = outline(it.frontOutlineViews, it.frontOutlineAgree),
                        backOutline = outline(it.backOutlineViews, it.backOutlineAgree),
                        surface = it.surface,
                        copyId = it.collectionItemId,
                        link = it.linkStatus?.let { status ->
                            BackupCardLink(status.name, it.linkNumber, it.linkTotal, it.linkName, it.linkCandidates)
                        },
                    )
                },
            )
        }
    }

    fun encode(backup: BackupFile): String = json.encodeToString(BackupFile.serializer(), backup)

    fun decode(text: String): BackupFile {
        val file = try {
            json.decodeFromString(BackupFile.serializer(), text)
        } catch (e: SerializationException) {
            throw InvalidBackupException("This isn't a Slabless backup file.", e)
        } catch (e: IllegalArgumentException) {
            throw InvalidBackupException("This isn't a Slabless backup file.", e)
        }
        if (file.format != BackupFile.FORMAT) throw InvalidBackupException("This isn't a Slabless backup file.")
        if (file.version > BackupFile.CURRENT_VERSION) {
            throw InvalidBackupException("This backup was made by a newer version of Slabless. Update the app first.")
        }
        val knownCards = file.cards.map { it.id }.toSet()
        file.copies.firstOrNull { it.cardId !in knownCards }?.let {
            throw InvalidBackupException("The backup is incomplete (card ${it.cardId} is missing).")
        }
        file.copies.forEach { copy ->
            runCatching { CardCondition.valueOf(copy.condition) }.getOrElse {
                throw InvalidBackupException("The backup contains an unknown condition \"${copy.condition}\".")
            }
            if (copy.quantity < 1) throw InvalidBackupException("The backup contains a copy with quantity ${copy.quantity}.")
        }
        // A copy pointing at a binder that isn't in the file goes to Unsorted rather than failing.
        val binderIds = file.binders.map { it.id }.toSet()
        return file.copy(copies = file.copies.map { if (it.binderId != null && it.binderId !in binderIds) it.copy(binderId = null) else it })
    }

    fun summarize(file: BackupFile) = BackupSummary(
        exportedAt = file.exportedAt,
        distinctCards = file.copies.map { it.cardId }.distinct().size,
        totalCopies = file.copies.sumOf { it.quantity },
        pendingScans = file.pending.size,
        preGrades = file.preGrades.size,
    )

    // ---- Files -------------------------------------------------------------------------

    suspend fun exportTo(uri: Uri): BackupSummary {
        val backup = build()
        withContext(io) {
            context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(encode(backup)) }
                ?: error("Couldn't open the file for writing")
        }
        return summarize(backup)
    }

    suspend fun read(uri: Uri): BackupFile = withContext(io) {
        val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: throw InvalidBackupException("Couldn't open the file.")
        decode(text)
    }

    /** Spreadsheet export (one row per owned copy). Not restorable; use the JSON backup for that. */
    suspend fun exportCsvTo(uri: Uri): Int {
        val backup = build()
        val csv = toCsv(backup)
        withContext(io) {
            context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(csv) }
                ?: error("Couldn't open the file for writing")
        }
        return backup.copies.size
    }

    // ---- Restore -----------------------------------------------------------------------

    /**
     * Replaces the collection (copies and waiting scans) with the backup's. The current
     * collection is saved first as a safety copy, so [undoLastRestore] can bring it back.
     * Cached cards, variants and price history from the file are merged in.
     */
    suspend fun restore(backup: BackupFile) {
        saveSafetyCopy(build())
        apply(backup)
    }

    fun hasSafetyCopy(): Boolean = latestSafetyCopy() != null

    /** Brings back the collection as it was right before the last restore. */
    suspend fun undoLastRestore(): Boolean {
        val file = latestSafetyCopy() ?: return false
        val backup = withContext(io) { decode(file.readText()) }
        apply(backup)
        withContext(io) { file.delete() }
        return true
    }

    private suspend fun apply(backup: BackupFile) = withContext(io) {
        db.withTransaction {
            dao.deleteAllCopies()
            dao.deleteAllPending()
            dao.deleteAllBinders()
            dao.insertBinders(
                backup.binders.map {
                    BinderEntity(it.id, it.name, it.color.takeIf(BinderColors::isValid) ?: BinderColors.DEFAULT, it.sortOrder, it.createdAt)
                },
            )
            dao.upsertCards(backup.cards.map { it.toEntity() })
            dao.upsertVariants(backup.variants.map { it.toEntity() })
            dao.insertCopies(backup.copies.map { it.toEntity() })
            dao.insertHistory(backup.history.map { it.toEntity() })
            dao.insertPending(backup.pending.map { it.toEntity() })
            // Images stay on the phone (keyed by imageKey): a restore on the same phone shows
            // them again; on another phone the results appear without pictures.
            // (pre-grades still analysing stay: they aren't in backups, and their videos are still here)
            db.preGradeDao().deleteFinished()
            val knownCards = backup.cards.map { it.id }.toSet()
            val knownCopies = backup.copies.map { it.id }.toSet()
            db.preGradeDao().insertAll(
                backup.preGrades.map { p ->
                    fun side(v: List<Int?>, i: Int) = v.getOrNull(i)
                    PreGradeEntity(
                        imageKey = p.imageKey, createdAt = p.createdAt, cardId = p.cardId?.takeIf { it in knownCards },
                        frontLeft = side(p.front, 0), frontRight = side(p.front, 1), frontTop = side(p.front, 2), frontBottom = side(p.front, 3),
                        backLeft = side(p.back, 0), backRight = side(p.back, 1), backTop = side(p.back, 2), backBottom = side(p.back, 3),
                        hasBack = p.hasBack, gradeLow = p.gradeLow, gradeHigh = p.gradeHigh,
                        gradeLikely = p.gradeLikely, closeUps = p.closeUps, userEdits = p.userEdits,
                        frontOutlineViews = p.frontOutline?.getOrNull(0), frontOutlineAgree = p.frontOutline?.getOrNull(1),
                        backOutlineViews = p.backOutline?.getOrNull(0), backOutlineAgree = p.backOutline?.getOrNull(1),
                        surface = p.surface,
                        collectionItemId = p.copyId?.takeIf { it in knownCopies },
                        linkStatus = p.link?.status?.let { s -> CardLinkStatus.entries.firstOrNull { it.name == s } },
                        linkNumber = p.link?.number, linkTotal = p.link?.total, linkName = p.link?.name,
                        linkCandidates = p.link?.candidates
                            ?.split(',')?.filter { it in knownCards }?.joinToString(",")?.takeIf { it.isNotEmpty() },
                    ).withEstimate() // older backups have no stored range: work it out
                },
            )
        }
    }

    private fun safetyDir() = File(context.filesDir, "backups").apply { mkdirs() }

    private fun latestSafetyCopy(): File? =
        safetyDir().listFiles { f -> f.name.startsWith(SAFETY_PREFIX) }?.maxByOrNull { it.name }

    private suspend fun saveSafetyCopy(current: BackupFile) = withContext(io) {
        val dir = safetyDir()
        File(dir, "$SAFETY_PREFIX${clock.millis()}.json").writeText(encode(current))
        // Keep only the most recent few.
        dir.listFiles { f -> f.name.startsWith(SAFETY_PREFIX) }
            ?.sortedByDescending { it.name }
            ?.drop(KEEP_SAFETY_COPIES)
            ?.forEach { it.delete() }
    }

    companion object {
        private const val CHUNK = 500 // SQLite limits the number of query parameters
        private const val SAFETY_PREFIX = "before-restore-"
        private const val KEEP_SAFETY_COPIES = 3

        fun toCsv(backup: BackupFile): String {
            val cards = backup.cards.associateBy { it.id }
            val variants = backup.variants.associateBy { it.cardId to it.variantId }
            fun cents(c: Long?) = c?.let { "%d.%02d".format(it / 100, it % 100) }.orEmpty()
            fun cell(s: String?): String {
                val v = s.orEmpty()
                return if (v.any { it == ',' || it == '"' || it == '\n' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
            }
            val binders = backup.binders.associateBy { it.id }
            val header = "name,set,set_code,number,rarity,variant,condition,quantity,price_paid_eur,market_price,market_currency,date_added,binder"
            val rows = backup.copies.map { copy ->
                val card = cards.getValue(copy.cardId)
                val variant = variants[copy.cardId to copy.variantId]
                val (price, currency) = when {
                    variant?.cardmarketEurCents != null -> variant.cardmarketEurCents to "EUR"
                    variant?.tcgplayerUsdCents != null -> variant.tcgplayerUsdCents to "USD"
                    copy.variantId.isEmpty() -> card.latestPriceCents to card.latestPriceCurrency
                    else -> null to null
                }
                val number = card.setPrintedTotal?.let { "${card.number}/${card.number.takeWhile(Char::isLetter)}$it" } ?: card.number
                listOf(
                    cell(card.name), cell(card.setName), cell(card.setCode), cell(number), cell(card.rarity),
                    cell(variant?.label), copy.condition, copy.quantity.toString(), cents(copy.purchasePriceCents),
                    cents(price), currency.orEmpty(),
                    java.time.Instant.ofEpochMilli(copy.dateAdded).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString(),
                    cell(copy.binderId?.let { binders[it]?.name } ?: "Unsorted"),
                ).joinToString(",")
            }
            return (listOf(header) + rows).joinToString("\n", postfix = "\n")
        }
    }
}

// ---- Mapping (entities <-> file) ---------------------------------------------------------

private fun CardEntity.toBackup() = BackupCard(
    id, name, setId, setName, setCode, number, setPrintedTotal, rarity, imageSmallUrl, imageLargeUrl,
    latestPriceCents, latestPriceCurrency, latestPriceSource?.name, priceUpdatedAt,
)

private fun BackupCard.toEntity() = CardEntity(
    id = id, name = name, setId = setId, setName = setName, setCode = setCode, number = number,
    setPrintedTotal = setPrintedTotal, rarity = rarity, imageSmallUrl = imageSmallUrl, imageLargeUrl = imageLargeUrl,
    latestPriceCents = latestPriceCents, latestPriceCurrency = latestPriceCurrency,
    latestPriceSource = latestPriceSource?.let { s -> PriceSource.entries.firstOrNull { it.name == s } },
    priceUpdatedAt = priceUpdatedAt,
)

private fun CardVariantEntity.toBackup() = BackupVariant(
    cardId, variantId, type, label, sortOrder, cardmarketEurCents, tcgplayerUsdCents, pricesUpdatedAt,
    cardmarketAvg7Cents, cardmarketAvg30Cents,
)

private fun BackupVariant.toEntity() = CardVariantEntity(
    cardId, variantId, type, label, sortOrder, cardmarketEurCents, tcgplayerUsdCents, pricesUpdatedAt,
    cardmarketAvg7Cents, cardmarketAvg30Cents,
)

private fun CollectionItemEntity.toBackup() =
    BackupCopy(id, cardId, variantId, quantity, condition.name, purchasePriceCents, purchaseCurrency, dateAdded, binderId)

private fun BackupCopy.toEntity() = CollectionItemEntity(
    id = id, cardId = cardId, variantId = variantId, quantity = quantity, condition = CardCondition.valueOf(condition),
    purchasePriceCents = purchasePriceCents, purchaseCurrency = purchaseCurrency, dateAdded = dateAdded,
    binderId = binderId,
)

private fun PriceHistoryEntity.toBackup() = BackupPrice(cardId, variantId, source.name, priceCents, currency, recordedDay)

private fun BackupPrice.toEntity() = PriceHistoryEntity(
    cardId = cardId, variantId = variantId, source = PriceSource.valueOf(source),
    priceCents = priceCents, currency = currency, recordedDay = recordedDay,
)

private fun PendingScanEntity.toBackup() =
    BackupPending(collectorNumber, printedTotal, nameGuess, createdAt, status.name, candidateIds)

private fun BackupPending.toEntity() = PendingScanEntity(
    collectorNumber = collectorNumber, printedTotal = printedTotal, nameGuess = nameGuess, createdAt = createdAt,
    status = PendingScanStatus.entries.firstOrNull { it.name == status } ?: PendingScanStatus.PENDING,
    candidateIds = candidateIds,
)

/** An outline check as [views, agreeing], or null when not stored. */
private fun outline(views: Int?, agree: Int?): List<Int>? = if (views != null && agree != null) listOf(views, agree) else null
