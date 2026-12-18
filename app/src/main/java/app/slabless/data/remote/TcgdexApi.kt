package app.slabless.data.remote

import app.slabless.data.db.entity.CardLanguage
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * TCGdex REST API, in one language (English unless it comes from [TcgdexLanguages]). Retrofit generates the HTTP client from this interface,
 * much like a Spring `@HttpExchange` / Feign client.
 */
interface TcgdexApi {

    @GET("sets")
    suspend fun sets(): List<TcgdexSetBrief>

    @GET("sets/{id}")
    suspend fun set(@Path("id") id: String): TcgdexSet

    /** Accepts the number with or without leading zeros ("25" and "025" both work). */
    @GET("sets/{setId}/{localId}")
    suspend fun cardInSet(@Path("setId") setId: String, @Path("localId") localId: String): TcgdexCard

    @GET("cards/{id}")
    suspend fun card(@Path("id") id: String): TcgdexCard

    /** [filter] uses TCGdex filter syntax, e.g. "eq:TG12". */
    @GET("cards")
    suspend fun searchByLocalId(
        @Query("localId") filter: String,
        @Query("pagination:itemsPerPage") perPage: Int = 30,
    ): List<TcgdexCardBrief>

    /**
     * [filter] e.g. "like:research" (case-insensitive contains); [localId], if given, narrows
     * by collector number too (e.g. "like:100"). Retrofit leaves a null parameter out.
     */
    @GET("cards")
    suspend fun searchByName(
        @Query("name") filter: String,
        @Query("pagination:itemsPerPage") perPage: Int = 30,
        @Query("localId") localId: String? = null,
        @Query("hp") hp: String? = null,
        /** Only cards in sets with this printed total ("eq:64", the "/64" on the card). */
        @Query("set.cardCount.official") setTotal: String? = null,
        /** Only cards drawn by this artist ("eq:Mitsuhiro Arita"). */
        @Query("illustrator") illustrator: String? = null,
    ): List<TcgdexCardBrief>

    /**
     * Cards with the same art as another catalogue's card: same creature ([dexId] "eq:303"), artist and HP. Used to
     * borrow a picture for a Japanese card TCGdex has none of (see `JapanesePictures`).
     */
    @GET("cards")
    suspend fun searchByArt(
        @Query("dexId") dexId: String,
        @Query("illustrator") illustrator: String,
        @Query("hp") hp: String? = null,
        @Query("pagination:itemsPerPage") perPage: Int = 20,
    ): List<TcgdexCardBrief>

    /** Sets by the code printed on their cards ([filter] e.g. "eq:CRI"). */
    @GET("sets")
    suspend fun setsByCode(@Query("abbreviation.official") filter: String): List<TcgdexSetBrief>

    /** Cards of one set whose number contains [localId] (e.g. "like:19" also finds 119). */
    @GET("cards")
    suspend fun searchInSet(
        @Query("set.id") setFilter: String,
        @Query("localId") localId: String,
        @Query("pagination:itemsPerPage") perPage: Int = 30,
    ): List<TcgdexCardBrief>

    companion object {
        const val BASE_URL = "https://api.tcgdex.net/v2/en/"
        fun baseUrl(language: CardLanguage) = "https://api.tcgdex.net/v2/${language.code}/"
    }
}

/**
 * TCGdex in each language a card can be printed in: the same card ids, numbers, set ids and prices, with names and
 * texts translated. Not every card is listed in every language (404 then).
 */
fun interface TcgdexLanguages {
    fun of(language: CardLanguage): TcgdexApi
}

@Serializable
data class TcgdexCardCount(val total: Int? = null, val official: Int? = null)

@Serializable
data class TcgdexSetBrief(
    val id: String,
    val name: String,
    val cardCount: TcgdexCardCount = TcgdexCardCount(),
)

@Serializable
data class TcgdexSerie(val id: String, val name: String)

@Serializable
data class TcgdexAbbreviation(val official: String? = null)

@Serializable
data class TcgdexSet(
    val id: String,
    val name: String,
    val cardCount: TcgdexCardCount = TcgdexCardCount(),
    val serie: TcgdexSerie? = null,
    val abbreviation: TcgdexAbbreviation? = null,
    val releaseDate: String? = null,
    /** Every card of the set, by number (used for the set page). */
    val cards: List<TcgdexCardBrief> = emptyList(),
)

@Serializable
data class TcgdexCardBrief(
    val id: String,
    val localId: String,
    val name: String,
    /** Base URL; append "/low.webp" or "/high.webp". Missing for some cards. */
    val image: String? = null,
)

@Serializable
data class TcgdexCardSetRef(
    val id: String,
    val name: String,
    val cardCount: TcgdexCardCount = TcgdexCardCount(),
)

/**
 * One printing variant of a card (TCGdex `variants_detailed`), each with its own prices.
 * [variantId] identifies the variant *kind* (it repeats across cards), so a variant is
 * unique per (card id, variantId).
 */
@Serializable
data class TcgdexVariant(
    /** "normal", "reverse" or "holo". */
    val type: String,
    /** e.g. "unlimited", "shadowless". */
    val subtype: String? = null,
    /** "standard" or "jumbo". */
    val size: String? = null,
    /** Special reverse-holo pattern, as an API identifier. */
    val foil: String? = null,
    /** e.g. "1st-edition" or event stamps, as API identifiers. */
    val stamp: List<String> = emptyList(),
    val variantId: String,
    val pricing: JsonObject? = null,
    /** The marketplaces' own product numbers for this printing (for links to their listings). */
    val thirdParty: TcgdexThirdParty? = null,
)

@Serializable
data class TcgdexThirdParty(val cardmarket: Long? = null, val tcgplayer: Long? = null)

@Serializable
data class TcgdexCard(
    val id: String,
    val localId: String,
    val name: String,
    val image: String? = null,
    val rarity: String? = null,
    val set: TcgdexCardSetRef,
    /** Kept as raw JSON: prices are read as exact decimals, never via Double (see [TcgdexPrices]). */
    val pricing: JsonObject? = null,
    @SerialName("variants_detailed") val variantsDetailed: List<TcgdexVariant> = emptyList(),
    // What the card says, to tell a reprint of the same card from another card of that name (see [ClassicReprints])
    val category: String? = null,
    val illustrator: String? = null,
    val hp: Int? = null,
    val attacks: List<TcgdexAttack> = emptyList(),
    val abilities: List<TcgdexAttack> = emptyList(),
    /** A trainer's or energy's text. */
    val effect: String? = null,
    /** The creatures' national numbers (empty for trainers and energies): the same in every catalogue. */
    val dexId: List<Int> = emptyList(),
)

@Serializable
data class TcgdexAttack(val name: String? = null)
