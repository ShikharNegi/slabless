package app.slabless.data.db.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import app.slabless.data.db.entity.CardDetails
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.PriceSource
import kotlinx.coroutines.flow.Flow

/** DAOs are interfaces; Room generates the implementation at build time (like Spring Data repositories). */
/** A cached card plus how many copies the user owns (search results). */
data class LocalCardHit(
    @Embedded val card: CardEntity,
    val ownedQuantity: Int,
    /** The name as printed in another language, when that is what the search matched. */
    val printedName: String? = null,
)

/** A card and one of the pre-grades linked to it. */
data class CardWithPreGrade(val cardId: String, val preGradeId: Long)

/** Copies owned per card. */
data class OwnedQuantity(val cardId: String, val quantity: Int)

@Dao
interface CardDao {

    /** Returns -1 if the card already existed. Deliberately not REPLACE: that would delete and re-insert the row. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(card: CardEntity): Long

    @Update(entity = CardEntity::class)
    suspend fun updateDetails(details: CardDetails)

    @Query("SELECT * FROM cards WHERE id = :id")
    suspend fun getById(id: String): CardEntity?

    @Query("SELECT * FROM cards WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<CardEntity>

    @Query("SELECT * FROM cards WHERE id = :id")
    fun observeById(id: String): Flow<CardEntity?>

    @Query(
        """
        UPDATE cards
        SET latest_price_cents = :priceCents, latest_price_currency = :currency,
            latest_price_source = :source, price_updated_at = :updatedAt
        WHERE id = :cardId
        """,
    )
    suspend fun updateLatestPrice(cardId: String, priceCents: Long, currency: String, source: PriceSource, updatedAt: Long)

    /** Records that prices were checked even though nothing changed (or none exist). */
    @Query("UPDATE cards SET price_updated_at = :checkedAt WHERE id = :cardId")
    suspend fun markPriceChecked(cardId: String, checkedAt: Long)

    /** Owned cards whose prices are missing or were last checked at/before [olderThan], oldest first. */
    @Query(
        """
        SELECT DISTINCT c.* FROM cards c
        JOIN collection_items ci ON ci.card_id = c.id
        WHERE c.price_updated_at IS NULL OR c.price_updated_at <= :olderThan
            -- still holding TCGdex's placeholder printing (TcgdexVariants.PLACEHOLDER_ID), stored by a version that
            -- didn't leave it out: fetched again at once, which drops it and brings the card's own price
            OR EXISTS (SELECT 1 FROM card_variants v WHERE v.card_id = c.id AND v.variant_id = 'generated')
        ORDER BY COALESCE(c.price_updated_at, 0) ASC
        """,
    )
    suspend fun ownedCardsNeedingPrices(olderThan: Long): List<CardEntity>

    /** Most recent price check among owned cards, for "updated today" labels. */
    @Query("SELECT MAX(c.price_updated_at) FROM cards c JOIN collection_items ci ON ci.card_id = c.id")
    fun observeLastOwnedPriceUpdate(): kotlinx.coroutines.flow.Flow<Long?>

    /**
     * Searches cards stored on the phone (scanned, searched or owned) by name fragment and/or
     * collector number; when both are given, a card must match both. [numberInt] is 0 when the
     * query's number isn't purely numeric, [numberRaw] is "" when it is (or there is none).
     */
    @Query(
        """
        SELECT c.*, COALESCE((SELECT SUM(ci.quantity) FROM collection_items ci WHERE ci.card_id = c.id), 0) AS ownedQuantity,
            CASE WHEN :name != '' AND instr(lower(c.name), lower(:name)) = 0 THEN
                (SELECT n.name FROM card_names n WHERE n.card_id = c.id AND instr(lower(n.name), lower(:name)) > 0 LIMIT 1)
            END AS printedName
        FROM cards c
        WHERE (:name != '' OR :numberInt > 0 OR :numberRaw != '')
          AND (:name = '' OR instr(lower(c.name), lower(:name)) > 0
               OR EXISTS (SELECT 1 FROM card_names n WHERE n.card_id = c.id AND instr(lower(n.name), lower(:name)) > 0))
          AND ((:numberInt = 0 AND :numberRaw = '')
               OR (:numberInt > 0 AND CAST(c.number AS INTEGER) = :numberInt
                   AND (:printedTotal IS NULL OR c.set_printed_total = :printedTotal))
               OR (:numberRaw != '' AND upper(c.number) = upper(:numberRaw)))
        ORDER BY ownedQuantity DESC, c.name COLLATE NOCASE ASC
        LIMIT 60
        """,
    )
    fun searchLocal(name: String, numberInt: Int, numberRaw: String, printedTotal: Int?): kotlinx.coroutines.flow.Flow<List<LocalCardHit>>

    @Query("SELECT card_id AS cardId, SUM(quantity) AS quantity FROM collection_items WHERE card_id IN (:ids) GROUP BY card_id")
    suspend fun ownedQuantities(ids: List<String>): List<OwnedQuantity>

    /** Sets (or with null clears) the user's own picture of a card. */
    @Query("UPDATE cards SET own_picture = :fileName WHERE id = :cardId")
    suspend fun setOwnPicture(cardId: String, fileName: String?)

    /** Every own picture a card points at (to clean up files nothing uses, and references to missing files). */
    @Query("SELECT own_picture FROM cards WHERE own_picture IS NOT NULL AND own_picture != ''")
    suspend fun ownPictures(): List<String>

    @Query("UPDATE cards SET own_picture = NULL WHERE own_picture = :fileName")
    suspend fun forgetOwnPicture(fileName: String)

    /**
     * Cards with no picture at all (none from TCGdex, none of the user's, not removed by the user) that a pre-grade
     * is linked to, newest pre-grade first: its front picture becomes the card's. Re-emitted whenever cards or
     * pre-grades change, so a card linked by any route (found, picked, started from its page) is picked up.
     */
    @Query(
        """
        SELECT c.id AS cardId, p.id AS preGradeId FROM cards c JOIN pre_grades p ON p.card_id = c.id
        WHERE c.image_small_url IS NULL AND c.image_large_url IS NULL AND c.own_picture IS NULL
        ORDER BY p.created_at DESC
        """,
    )
    fun observeCardsWantingPreGradePicture(): Flow<List<CardWithPreGrade>>

    @Query("DELETE FROM cards WHERE id = :id")
    suspend fun deleteById(id: String)
}
