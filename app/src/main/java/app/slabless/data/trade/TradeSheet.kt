package app.slabless.data.trade

import androidx.room.withTransaction
import app.slabless.data.cards.SearchHit
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.SlablessDatabase
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.TradeOfferEntity
import app.slabless.data.db.entity.TradeWantEntity
import app.slabless.data.cards.CollectorNumberFormat
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * The shared picture's colours (mockup approved Dec 2026): a 160° gradient through [stops] (ARGB) and the two sticker
 * colours. White text on every stop and dark text (#16181B) on both stickers pass 4.5:1.
 */
enum class TradeStyle(val label: String, val stops: List<Long>, val have: Long, val want: Long) {
    SUNSET("Sunset", listOf(0xFFC93A17, 0xFFD41C5E, 0xFF7B1FA2), 0xFFFFD23F, 0xFF7CF5FF),
    OCEAN("Ocean", listOf(0xFF0277BD, 0xFF1E50C8, 0xFF4A23A8), 0xFFFFD23F, 0xFFFF9EC7),
    JUNGLE("Jungle", listOf(0xFF2E7D32, 0xFF00796B, 0xFF0D5C7A), 0xFFFFD23F, 0xFFFF9EC7),
    CANDY("Candy", listOf(0xFFD81B7A, 0xFF9C27B0, 0xFF5E35B1), 0xFFB9F227, 0xFF7CF5FF),
    NIGHT("Night", listOf(0xFF1B5488, 0xFF0F3358, 0xFF0C2440), 0xFFFFD23F, 0xFF7CF5FF),
}

/** Picture sizes: a story (9:16) or a feed post (4:5), both 1080 px wide. */
enum class TradeSize(val label: String, val width: Int, val height: Int, val columns: Int, val pad: Int, val titlePx: Int) {
    STORY("Story 9:16", 1080, 1920, 4, 72, 100),
    POST("Post 4:5", 1080, 1350, 5, 56, 84),
}

/** How the picture looks; kept in DataStore so the sheet is the same next time. */
data class TradeLook(
    val title: String = DEFAULT_TITLE,
    val note: String = "",
    val style: TradeStyle = TradeStyle.SUNSET,
    val size: TradeSize = TradeSize.STORY,
    val pictures: Boolean = true,
    val prices: Boolean = false,
) {
    companion object {
        const val DEFAULT_TITLE = "My trades"
    }
}

/** A copy row on the sheet: [quantity] of its [OwnedCard.quantity] copies are offered. */
data class TradeOffer(val card: OwnedCard, val quantity: Int)

data class TradeSheet(val offers: List<TradeOffer> = emptyList(), val wants: List<TradeWantEntity> = emptyList()) {
    val isEmpty: Boolean get() = offers.isEmpty() && wants.isEmpty()
}

@Singleton
class TradeRepository @Inject constructor(
    private val db: SlablessDatabase,
    private val collection: CollectionRepository,
    private val clock: Clock,
) {
    private val dao = db.tradeDao()

    /** Offers in the order they were added, each clamped to what the copy row still holds. */
    fun observeSheet(): Flow<TradeSheet> =
        combine(dao.observeOffers(), collection.observeCollection(), dao.observeWants()) { offers, owned, wants ->
            val byId = owned.associateBy { it.itemId }
            TradeSheet(
                offers = offers.mapNotNull { o -> byId[o.collectionItemId]?.let { TradeOffer(it, o.quantity.coerceIn(1, it.quantity)) } },
                wants = wants,
            )
        }

    /** Puts copy rows on the sheet, one copy each; rows already on it keep their count. */
    suspend fun addOffers(itemIds: Collection<Long>) {
        val now = clock.millis()
        dao.addOffers(itemIds.distinct().mapIndexed { i, id -> TradeOfferEntity(id, 1, now + i) })
    }

    /** 0 takes the row off the sheet. */
    suspend fun setOfferQuantity(itemId: Long, quantity: Int) {
        if (quantity <= 0) dao.removeOffer(itemId) else dao.setOfferQuantity(itemId, quantity)
    }

    suspend fun removeOffer(itemId: Long) = dao.removeOffer(itemId)

    suspend fun addWant(hit: SearchHit) = dao.upsertWant(
        TradeWantEntity(hit.cardId, name = hit.name, setCode = hit.setCode, number = hit.number, picture = hit.imageUrl, addedAt = clock.millis()),
    )

    suspend fun addWant(card: CardEntity) = dao.upsertWant(
        TradeWantEntity(
            card.id, name = card.name, setCode = card.setCode,
            number = CollectorNumberFormat.display(card.number, card.setPrintedTotal), picture = card.smallPicture, addedAt = clock.millis(),
        ),
    )

    suspend fun removeWant(cardId: String, variantId: String = "") = dao.removeWant(cardId, variantId)

    /** Whether the card is on the "Looking for" list (any version). */
    fun observeWanted(cardId: String): Flow<Boolean> = dao.observeWanted(cardId)

    /** Card page: adds the card to "Looking for", or takes it off. */
    suspend fun toggleWant(card: CardEntity) = db.withTransaction {
        val existing = dao.wants().filter { it.cardId == card.id }
        if (existing.isEmpty()) addWant(card) else existing.forEach { dao.removeWant(it.cardId, it.variantId) }
    }
}
