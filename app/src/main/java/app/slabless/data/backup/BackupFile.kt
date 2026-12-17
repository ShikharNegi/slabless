package app.slabless.data.backup

import kotlinx.serialization.Serializable

/**
 * The backup file format (JSON). Deliberately separate from the Room entities so the
 * database can change without breaking old backups: bump [CURRENT_VERSION] and map old
 * versions when that happens. Money is in cents, times are epoch millis.
 */
@Serializable
data class BackupFile(
    val format: String = FORMAT,
    val version: Int = CURRENT_VERSION,
    val exportedAt: Long,
    val appVersion: String,
    val cards: List<BackupCard>,
    val variants: List<BackupVariant>,
    val copies: List<BackupCopy>,
    val history: List<BackupPrice>,
    val pending: List<BackupPending> = emptyList(),
    /** Added in version 2; version-1 files have none (all copies Unsorted). */
    val binders: List<BackupBinder> = emptyList(),
    /** Added in version 3: pre-grade results (not their images). */
    val preGrades: List<BackupPreGrade> = emptyList(),
    /** Added in version 11: the trade sheet (copies offered, cards looked for). */
    val tradeOffers: List<BackupTradeOffer> = emptyList(),
    val tradeWants: List<BackupTradeWant> = emptyList(),
    /** Added in version 14: names as printed in other languages, for owned copies. */
    val cardNames: List<BackupCardName> = emptyList(),
) {
    companion object {
        const val FORMAT = "slabless-backup"
        /** 2: binders. 3: pre-grades. 4: pre-grade close-up marks. 5: hand edits. 6: outline checks. 7: surface check. 8: card link and copy. 9: photo checks. 10: own card pictures. 11: trade sheet. 12: front layout. 13: binder covers. 14: languages. Older versions still restore (missing fields default). */
        const val CURRENT_VERSION = 14
    }
}

/** A card's name as printed in another language (version 14); [language] is a `CardLanguage` name. */
@Serializable
data class BackupCardName(val cardId: String, val language: String, val name: String)

/** A copy on the trade sheet (version 11): a [BackupCopy.id] and how many of it are offered. */
@Serializable
data class BackupTradeOffer(val copyId: Long, val quantity: Int, val addedAt: Long)

/** A card on the trade sheet's "Looking for" list (version 11). */
@Serializable
data class BackupTradeWant(
    val cardId: String,
    val variantId: String = "",
    val variantLabel: String? = null,
    val name: String,
    val setCode: String? = null,
    val number: String,
    val picture: String? = null,
    val addedAt: Long,
)

/** Border widths in hundredths of a mm, as stored in the database. */
@Serializable
data class BackupPreGrade(
    val imageKey: String,
    val createdAt: Long,
    val cardId: String? = null,
    val front: List<Int?> = emptyList(),
    val back: List<Int?> = emptyList(),
    val hasBack: Boolean = false,
    val gradeLow: Int? = null,
    val gradeHigh: Int? = null,
    /** Version 4: most likely grade and the detailed check's close-up marks (JSON, as stored). */
    val gradeLikely: Int? = null,
    val closeUps: String? = null,
    /** Version 5: flaws added by hand and dismissed marks (JSON, as stored). */
    val userEdits: String? = null,
    /** Version 6: the outline check per side: views compared and how many agreed (null = not doubted). */
    val frontOutline: List<Int>? = null,
    val backOutline: List<Int>? = null,
    /** Version 7: the surface check's possible marks (JSON, as stored; their crop pictures stay on the phone). */
    val surface: String? = null,
    /** Version 8: which copy it is (a [BackupCopy.id]), and how the card was linked (status, what was read, candidates). */
    val copyId: Long? = null,
    val link: BackupCardLink? = null,
    /** Version 9: measured from gallery photos (centering only). */
    val fromPhoto: Boolean = false,
    /** Version 12: the front's layout as recognised (`FrontLayout` name; null = looked at when the result is opened). */
    val frontLayout: String? = null,
)

/** A pre-grade's card link (version 8): `CardLinkStatus` name, the reading, and the cards to pick from. */
@Serializable
data class BackupCardLink(
    val status: String,
    val number: String? = null,
    val total: String? = null,
    val name: String? = null,
    val candidates: String? = null,
)

@Serializable
data class BackupBinder(
    val id: Long,
    val name: String,
    val color: String,
    val sortOrder: Int,
    val createdAt: Long,
    /** Version 13: the card shown on the binder's tile; null = automatic (and in older files). */
    val coverCardId: String? = null,
)

@Serializable
data class BackupCard(
    val id: String,
    val name: String,
    val setId: String,
    val setName: String,
    val setCode: String? = null,
    val number: String,
    val setPrintedTotal: Int? = null,
    val rarity: String? = null,
    val imageSmallUrl: String? = null,
    val imageLargeUrl: String? = null,
    val latestPriceCents: Long? = null,
    val latestPriceCurrency: String? = null,
    val latestPriceSource: String? = null,
    val priceUpdatedAt: Long? = null,
    /** Version 10: the user's own picture's file name ("" = removed by the user); the file is in zip backups only. */
    val ownPicture: String? = null,
)

@Serializable
data class BackupVariant(
    val cardId: String,
    val variantId: String,
    val type: String,
    val label: String,
    val sortOrder: Int,
    val cardmarketEurCents: Long? = null,
    val tcgplayerUsdCents: Long? = null,
    val pricesUpdatedAt: Long? = null,
    val cardmarketAvg7Cents: Long? = null,
    val cardmarketAvg30Cents: Long? = null,
)

@Serializable
data class BackupCopy(
    val id: Long,
    val cardId: String,
    val variantId: String = "",
    val quantity: Int,
    val condition: String,
    val purchasePriceCents: Long? = null,
    val purchaseCurrency: String = "EUR",
    val dateAdded: Long,
    /** null = Unsorted (and always null in version-1 files). */
    val binderId: Long? = null,
    /** Version 14: the language it's printed in (a `CardLanguage` name); older files are all English. */
    val language: String = "ENGLISH",
)

@Serializable
data class BackupPrice(
    val cardId: String,
    val variantId: String = "",
    val source: String,
    val priceCents: Long,
    val currency: String,
    val recordedDay: Long,
)

@Serializable
data class BackupPending(
    val collectorNumber: String? = null,
    val printedTotal: String? = null,
    val nameGuess: String? = null,
    val createdAt: Long,
    val status: String,
    val candidateIds: String? = null,
    /** Version 14. */
    val language: String = "ENGLISH",
)

/** What a backup file contains, shown before restoring. */
data class BackupSummary(
    val exportedAt: Long,
    val distinctCards: Int,
    val totalCopies: Int,
    val pendingScans: Int,
    val preGrades: Int = 0,
    /** Pre-grades whose pictures come with the file (zip backups only). */
    val preGradesWithPictures: Int = 0,
)

/** A backup read from a file: the data, and the pictures that came with it (a zip), staged until the restore. */
data class ReadBackup(val file: BackupFile, val pictures: java.io.File? = null) {
    val preGradesWithPictures: Int get() = pictures?.list()?.size ?: 0
}

/** Sizes shown on the export choice, in bytes: the data alone, and the pre-grade pictures. */
data class ExportSizes(val dataBytes: Long, val pictureBytes: Long, val preGradesWithPictures: Int)

class InvalidBackupException(message: String, cause: Throwable? = null) : Exception(message, cause)
