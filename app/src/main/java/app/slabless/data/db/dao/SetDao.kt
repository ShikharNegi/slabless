package app.slabless.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import app.slabless.data.db.entity.SetEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SetDao {

    @Query("SELECT * FROM sets WHERE id = :id")
    suspend fun getById(id: String): SetEntity?

    // Japanese sets ("ja@…", TcgdexCatalog) are stored too, for their cards: never offered to an English number
    @Query("SELECT * FROM sets WHERE printed_total = :printedTotal AND id NOT LIKE 'ja@%' ORDER BY id")
    suspend fun findByPrintedTotal(printedTotal: Int): List<SetEntity>

    /**
     * The anniversary sets that reprint older cards with their original numbers ("Celebrations Classic Collection",
     * "30th Classic Collection"): TCGdex numbers them 001-030, but the card shows the original's "4/102".
     */
    @Query("SELECT * FROM sets WHERE name LIKE '%Classic Collection' ORDER BY rowid")
    suspend fun classicCollections(): List<SetEntity>

    /** Every set (for names, codes and release dates on the set progress list). */
    @Query("SELECT * FROM sets")
    fun observeAll(): Flow<List<SetEntity>>

    @Query("SELECT * FROM sets WHERE id = :id")
    fun observe(id: String): Flow<SetEntity?>

    /** Set ids in the order they were first listed: TCGdex lists sets oldest first, and new ones are added at the end. */
    @Query("SELECT id FROM sets ORDER BY rowid")
    suspend fun idsInListOrder(): List<String>

    @Query("SELECT COUNT(*) FROM sets")
    suspend fun count(): Int

    @Query("SELECT MAX(listed_at) FROM sets")
    suspend fun lastListedAt(): Long?

    @Upsert
    suspend fun upsert(set: SetEntity)

    /**
     * Updates list fields (name, counts) for every set while keeping details already
     * fetched (series, abbreviation). Upsert alone would overwrite them with nulls.
     */
    @Transaction
    suspend fun mergeListed(sets: List<SetEntity>) {
        sets.forEach { listed ->
            val existing = getById(listed.id)
            upsert(
                existing?.copy(
                    name = listed.name,
                    printedTotal = listed.printedTotal,
                    total = listed.total,
                    listedAt = listed.listedAt,
                ) ?: listed,
            )
        }
    }
}
