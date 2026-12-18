package app.slabless.testing

import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.remote.PrefixedTcgdexApi
import app.slabless.data.remote.RoutingTcgdexApi
import app.slabless.data.remote.TcgdexApi
import app.slabless.data.remote.TcgdexCatalog
import app.slabless.data.remote.TcgdexLanguages
import app.slabless.di.NetworkModule
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest

/**
 * A local HTTP server that answers like TCGdex, so the real Retrofit/OkHttp/JSON stack
 * is exercised without touching the internet. Card names are invented.
 */
class FakeTcgdex : AutoCloseable {
    val server = MockWebServer()
    /** path+query → (status, body). Anything unmapped is a 404. */
    val routes = mutableMapOf<String, Pair<Int, String>>()
    var failAll: Int? = null
    /** Searches without a route find nothing, as on TCGdex, instead of answering 404. */
    var emptySearches = false
    /** Every path+query asked for that has no route (answered 404), to see what a test still needs. */
    val unmapped: MutableList<String> = java.util.Collections.synchronizedList(ArrayList())

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                failAll?.let { return MockResponse.Builder().code(it).body("{}").build() }
                val target = request.target.removePrefix("/v2/en/")
                val (code, body) = routes[target] ?: ("[]".takeIf { emptySearches && '?' in target }?.let { 200 to it }) ?: (404 to """{"status":404}""").also { unmapped += target }
                return MockResponse.Builder().code(code).body(body).build()
            }
        }
        server.start()
    }


    /** As the app has it: English, with cards and sets of Japanese ids ("ja@…") asked of the Japanese catalogue. */
    fun api(): TcgdexApi = RoutingTcgdexApi(raw("en"), japanese())

    /** The other languages; their routes are keyed by the whole path ("/v2/de/cards/s1-7", "/v2/ja/sets/Q1L"). */
    fun languages() = TcgdexLanguages { language ->
        if (language == CardLanguage.JAPANESE) japanese() else raw(language.code)
    }

    private fun japanese(): TcgdexApi = PrefixedTcgdexApi(raw("ja"), TcgdexCatalog.JAPANESE_PREFIX)

    private fun raw(code: String): TcgdexApi =
        NetworkModule.createTcgdexApi(NetworkModule.createOkHttp(cacheDir = null), server.url("/v2/$code/").toString())

    override fun close() = server.close()

    companion object {
        fun card(
            id: String,
            localId: String,
            name: String,
            setId: String,
            setName: String,
            official: Int?,
            rarity: String = "Common",
            pricing: String = "null",
            image: String? = "https://assets.example/en/x/$setId/$localId",
        ) = """{"category":"Pokemon","id":"$id","localId":"$localId","name":"$name",
            ${image?.let { "\"image\":\"$it\"," } ?: ""}"rarity":"$rarity",
            "set":{"cardCount":{"official":$official,"total":${(official ?: 0) + 20}},"id":"$setId","name":"$setName"},
            "pricing":$pricing,"newField":"ignored"}"""

        fun brief(id: String, localId: String, name: String, image: String? = "https://assets.example/en/x/s/$localId") =
            """{"id":"$id","localId":"$localId","name":"$name"${image?.let { ",\"image\":\"$it\"" } ?: ""}}"""

        const val PRICING = """{"cardmarket":{"updated":"2026-11-21T22:16:19.036Z","unit":"EUR","avg":3.1,"trend":2.85,
            "avg-holo":9.5},"tcgplayer":{"unit":"USD","normal":{"lowPrice":1,"marketPrice":3.4,"midPrice":3.9}}}"""
    }
}
