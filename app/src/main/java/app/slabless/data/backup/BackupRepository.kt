package app.slabless.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import app.slabless.data.db.entity.TradeOfferEntity
import app.slabless.data.db.entity.TradeWantEntity
import app.slabless.BuildConfig
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.BinderColors
import app.slabless.data.db.entity.BinderEntity
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.db.entity.CardNameEntity
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.db.entity.PendingScanStatus
import app.slabless.data.db.entity.CardLinkStatus
import app.slabless.data.db.entity.FrontLayout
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
import app.slabless.data.cards.OwnCardPictures
import app.slabless.data.grading.PreGradeRepository
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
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
                binders = dao.allBinders().map { BackupBinder(it.id, it.name, it.color, it.sortOrder, it.createdAt, it.coverCardId) },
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
                        fromPhoto = it.fromPhoto,
                        frontLayout = it.frontLayout?.name,
                        link = it.linkStatus?.let { status ->
                            BackupCardLink(status.name, it.linkNumber, it.linkTotal, it.linkName, it.linkCandidates)
                        },
                    )
                },
                tradeOffers = db.tradeDao().offers().map { BackupTradeOffer(it.collectionItemId, it.quantity, it.addedAt) },
                tradeWants = db.tradeDao().wants().map {
                    BackupTradeWant(it.cardId, it.variantId, it.variantLabel, it.name, it.setCode, it.number, it.picture, it.addedAt)
                },
                cardNames = db.cardNameDao().owned().map { BackupCardName(it.cardId, it.language.name, it.name) },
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

    fun summarize(file: BackupFile, preGradesWithPictures: Int = 0) = BackupSummary(
        exportedAt = file.exportedAt,
        distinctCards = file.copies.map { it.cardId }.distinct().size,
        totalCopies = file.copies.sumOf { it.quantity },
        pendingScans = file.pending.size,
        preGrades = file.preGrades.size,
        preGradesWithPictures = preGradesWithPictures,
    )

    /** What each kind of export would weigh, worked out when the export choice opens. */
    suspend fun exportSizes(): ExportSizes = withContext(io) {
        val backup = build()
        val withPictures = backup.preGrades.map { pictureFiles(it.imageKey) }.filter { it.isNotEmpty() }
        ExportSizes(
            dataBytes = encode(backup).toByteArray().size.toLong(),
            pictureBytes = withPictures.sumOf { files -> files.sumOf { it.length() } } + cardPictureFiles(backup).sumOf { it.length() },
            preGradesWithPictures = withPictures.size,
        )
    }

    // ---- Files -------------------------------------------------------------------------

    /**
     * [withPictures]: a zip holding the same JSON plus each pre-grade's picture folder, so a restore after a
     * reinstall or on a new phone brings the pictures back. Without: the plain JSON file, as before.
     */
    suspend fun exportTo(uri: Uri, withPictures: Boolean = false): BackupSummary {
        val backup = build()
        val pictures = withContext(io) {
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("Couldn't open the file for writing")
            if (withPictures) {
                writeZip(backup, out)
            } else {
                out.bufferedWriter().use { it.write(encode(backup)) }
                0
            }
        }
        return summarize(backup, pictures)
    }

    /** Reads a backup: the plain JSON file, or a zip with pictures (staged in the cache until the restore is confirmed). */
    suspend fun read(uri: Uri): ReadBackup = withContext(io) {
        val input = context.contentResolver.openInputStream(uri) ?: throw InvalidBackupException("Couldn't open the file.")
        BufferedInputStream(input).use { stream ->
            stream.mark(ZIP_MAGIC.size)
            val head = ByteArray(ZIP_MAGIC.size).also { stream.read(it) }
            stream.reset()
            if (head.contentEquals(ZIP_MAGIC)) readZip(stream) else ReadBackup(decode(stream.bufferedReader().readText()))
        }
    }

    private fun writeZip(backup: BackupFile, out: OutputStream): Int = ZipOutputStream(BufferedOutputStream(out)).use { zip ->
        zip.putNextEntry(ZipEntry(ZIP_JSON))
        zip.write(encode(backup).toByteArray())
        zip.closeEntry()
        for (f in cardPictureFiles(backup)) {
            zip.putNextEntry(ZipEntry("$ZIP_CARD_PICTURES/${f.name}"))
            f.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
        var count = 0
        for (p in backup.preGrades) {
            val files = pictureFiles(p.imageKey)
            if (files.isEmpty()) continue
            count++
            for (f in files) {
                zip.putNextEntry(ZipEntry("$ZIP_PICTURES/${p.imageKey}/${f.name}"))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        count
    }

    private fun readZip(stream: InputStream): ReadBackup {
        val staged = File(context.cacheDir, STAGED_PICTURES).apply { deleteRecursively(); mkdirs() }
        var text: String? = null
        ZipInputStream(stream).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                val picture = PICTURE_ENTRY.matchEntire(name)
                val cardPicture = CARD_PICTURE_ENTRY.matchEntire(name)
                when {
                    name == ZIP_JSON -> text = String(zip.readCapped(MAX_JSON_BYTES), Charsets.UTF_8)
                    // only "pictures/<key>/<file>" with plain names: nothing can be written outside the staging folder
                    picture != null && picture.groupValues.drop(1).none { it == "." || it == ".." } -> {
                        val (key, fileName) = picture.destructured
                        File(staged, key).apply { mkdirs() }.resolve(fileName).writeBytes(zip.readCapped(MAX_PICTURE_BYTES))
                    }
                    cardPicture != null && cardPicture.groupValues[1].let { it != "." && it != ".." } ->
                        File(staged, STAGED_CARD_PICTURES).apply { mkdirs() }.resolve(cardPicture.groupValues[1])
                            .writeBytes(zip.readCapped(MAX_PICTURE_BYTES))
                }
            }
        }
        val json = text ?: throw InvalidBackupException("This zip file isn't a Slabless backup.")
        return ReadBackup(decode(json), staged.takeIf { it.list()?.isNotEmpty() == true })
    }

    /** The user's own pictures of the backup's cards. */
    private fun cardPictureFiles(backup: BackupFile): List<File> =
        backup.cards.mapNotNull { c -> c.ownPicture?.takeIf { it.isNotEmpty() }?.let { File(ownPictureDir(), it) }?.takeIf { it.isFile } }

    private fun ownPictureDir() = File(context.filesDir, OwnCardPictures.DIR)

    /** Cards whose own picture's file isn't on the phone (restored without pictures) go back to having none. */
    private suspend fun forgetMissingOwnPictures() = withContext(io) {
        db.cardDao().ownPictures().filterNot { File(ownPictureDir(), it).exists() }.forEach { db.cardDao().forgetOwnPicture(it) }
    }

    private fun pictureFiles(key: String): List<File> =
        File(File(context.filesDir, PreGradeRepository.DIR), key).listFiles()?.filter { it.isFile }.orEmpty()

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
    suspend fun restore(backup: BackupFile, pictures: File? = null) {
        saveSafetyCopy(build())
        apply(backup)
        if (pictures != null) withContext(io) { putPicturesBack(backup, pictures) }
        forgetMissingOwnPictures()
    }

    /** Pictures from a backup go back where pre-grades look for them (by image key), for the pre-grades it holds. */
    private fun putPicturesBack(backup: BackupFile, staged: File) {
        val ownPictures = backup.cards.mapNotNull { it.ownPicture?.takeIf(String::isNotEmpty) }.toSet()
        File(staged, STAGED_CARD_PICTURES).listFiles()?.filter { it.isFile && it.name in ownPictures }?.forEach {
            it.copyTo(File(ownPictureDir(), it.name), overwrite = true)
        }
        val keys = backup.preGrades.map { it.imageKey }.toSet()
        staged.listFiles()?.filter { it.isDirectory && it.name in keys }?.forEach { dir ->
            dir.copyRecursively(File(File(context.filesDir, PreGradeRepository.DIR), dir.name), overwrite = true)
        }
        staged.deleteRecursively()
    }

    fun hasSafetyCopy(): Boolean = latestSafetyCopy() != null

    /** Brings back the collection as it was right before the last restore. */
    suspend fun undoLastRestore(): Boolean {
        val file = latestSafetyCopy() ?: return false
        val backup = withContext(io) { decode(file.readText()) }
        apply(backup)
        forgetMissingOwnPictures()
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
                    BinderEntity(it.id, it.name, it.color.takeIf(BinderColors::isValid) ?: BinderColors.DEFAULT, it.sortOrder, it.createdAt, it.coverCardId)
                },
            )
            // a backup made before own pictures (or without one for a card) keeps the picture the phone has
            val ownPictures = db.cardDao().getByIds(backup.cards.map { it.id }).associate { it.id to it.ownPicture }
            dao.upsertCards(backup.cards.map { it.toEntity().let { e -> e.copy(ownPicture = e.ownPicture ?: ownPictures[e.id]) } })
            dao.upsertVariants(backup.variants.map { it.toEntity() })
            dao.insertCopies(backup.copies.map { it.toEntity() })
            db.cardNameDao().upsertAll(
                backup.cardNames.mapNotNull { n -> CardLanguage.entries.firstOrNull { it.name == n.language }?.let { CardNameEntity(n.cardId, it, n.name) } },
            )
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
                        fromPhoto = p.fromPhoto,
                        frontLayout = p.frontLayout?.let { l -> FrontLayout.entries.firstOrNull { it.name == l } },
                        linkStatus = p.link?.status?.let { s -> CardLinkStatus.entries.firstOrNull { it.name == s } },
                        linkNumber = p.link?.number, linkTotal = p.link?.total, linkName = p.link?.name,
                        linkCandidates = p.link?.candidates
                            ?.split(',')?.filter { it in knownCards }?.joinToString(",")?.takeIf { it.isNotEmpty() },
                    ).withEstimate() // older backups have no stored range: work it out
                },
            )
            // the sheet's offers went with the copies (CASCADE); a backup from before the trade sheet keeps what's looked for
            db.tradeDao().addOffers(
                backup.tradeOffers.filter { it.copyId in knownCopies && it.quantity > 0 }
                    .map { TradeOfferEntity(it.copyId, it.quantity, it.addedAt) },
            )
            if (backup.version >= 11) {
                db.tradeDao().deleteAllWants()
                db.tradeDao().insertWants(
                    backup.tradeWants.map { TradeWantEntity(it.cardId, it.variantId, it.variantLabel, it.name, it.setCode, it.number, it.picture, it.addedAt) },
                )
            }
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
        private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        private const val ZIP_JSON = "backup.json"
        private const val ZIP_PICTURES = "pictures"
        private val PICTURE_ENTRY = Regex("$ZIP_PICTURES/([A-Za-z0-9._-]+)/([A-Za-z0-9._-]+)")
        /** The user's own card pictures: "card-pictures/<file>". */
        private const val ZIP_CARD_PICTURES = "card-pictures"
        private val CARD_PICTURE_ENTRY = Regex("$ZIP_CARD_PICTURES/([A-Za-z0-9._-]+)")
        /** Inside the staging folder, beside the pre-grades' folders (named by image key, never this). */
        private const val STAGED_CARD_PICTURES = "_card-pictures"
        private const val STAGED_PICTURES = "restore-pictures"
        // a pre-grade's pictures stay under 1 MB; these only stop a broken or hostile file filling the phone
        private const val MAX_PICTURE_BYTES = 8L * 1024 * 1024
        private const val MAX_JSON_BYTES = 64L * 1024 * 1024

        private fun InputStream.readCapped(limit: Long): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = read(buffer)
                if (n < 0) break
                total += n
                if (total > limit) throw InvalidBackupException("This backup has a file that's too large.")
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        }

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
            val header = "name,set,set_code,number,rarity,variant,condition,quantity,price_paid_eur,market_price,market_currency,date_added,binder,language"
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
                    cell(copy.binderId?.let { binders[it]?.name } ?: "Unsorted"), CardLanguage.of(copy.language).label,
                ).joinToString(",")
            }
            return (listOf(header) + rows).joinToString("\n", postfix = "\n")
        }
    }
}

// ---- Mapping (entities <-> file) ---------------------------------------------------------

private fun CardEntity.toBackup() = BackupCard(
    id, name, setId, setName, setCode, number, setPrintedTotal, rarity, imageSmallUrl, imageLargeUrl,
    latestPriceCents, latestPriceCurrency, latestPriceSource?.name, priceUpdatedAt, ownPicture,
)

private fun BackupCard.toEntity() = CardEntity(
    id = id, name = name, setId = setId, setName = setName, setCode = setCode, number = number,
    setPrintedTotal = setPrintedTotal, rarity = rarity, imageSmallUrl = imageSmallUrl, imageLargeUrl = imageLargeUrl,
    latestPriceCents = latestPriceCents, latestPriceCurrency = latestPriceCurrency,
    latestPriceSource = latestPriceSource?.let { s -> PriceSource.entries.firstOrNull { it.name == s } },
    priceUpdatedAt = priceUpdatedAt,
    ownPicture = ownPicture,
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
    BackupCopy(id, cardId, variantId, quantity, condition.name, purchasePriceCents, purchaseCurrency, dateAdded, binderId, language.name)

private fun BackupCopy.toEntity() = CollectionItemEntity(
    id = id, cardId = cardId, variantId = variantId, quantity = quantity, condition = CardCondition.valueOf(condition),
    purchasePriceCents = purchasePriceCents, purchaseCurrency = purchaseCurrency, dateAdded = dateAdded,
    binderId = binderId, language = CardLanguage.of(language),
)

private fun PriceHistoryEntity.toBackup() = BackupPrice(cardId, variantId, source.name, priceCents, currency, recordedDay)

private fun BackupPrice.toEntity() = PriceHistoryEntity(
    cardId = cardId, variantId = variantId, source = PriceSource.valueOf(source),
    priceCents = priceCents, currency = currency, recordedDay = recordedDay,
)

private fun PendingScanEntity.toBackup() =
    BackupPending(collectorNumber, printedTotal, nameGuess, createdAt, status.name, candidateIds, language.name)

private fun BackupPending.toEntity() = PendingScanEntity(
    collectorNumber = collectorNumber, printedTotal = printedTotal, nameGuess = nameGuess, createdAt = createdAt,
    status = PendingScanStatus.entries.firstOrNull { it.name == status } ?: PendingScanStatus.PENDING,
    candidateIds = candidateIds, language = CardLanguage.of(language),
)

/** An outline check as [views, agreeing], or null when not stored. */
private fun outline(views: Int?, agree: Int?): List<Int>? = if (views != null && agree != null) listOf(views, agree) else null
