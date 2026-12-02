package app.slabless.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.cards.CardCache
import app.slabless.data.cards.CardLookupRepository
import app.slabless.data.cards.CardSearchRepository
import app.slabless.data.cards.SearchHit
import app.slabless.data.cards.SetRepository
import app.slabless.testing.FakeTcgdex
import app.slabless.testing.FakeTcgdex.Companion.PRICING
import app.slabless.testing.FakeTcgdex.Companion.brief
import app.slabless.testing.FakeTcgdex.Companion.card
import app.slabless.testing.MainDispatcherRule
import app.slabless.testing.MutableClock
import app.slabless.testing.inMemoryDatabase
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
class SearchViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val tcgdex = FakeTcgdex()
    private val api = tcgdex.api()
    private val sets = SetRepository(api, db.setDao(), clock)
    private val repo = CardSearchRepository(
        api, CardLookupRepository(api, sets, db, CardCache(db, sets, clock)), sets, db,
        app.slabless.data.sets.SetProgressRepository(api, db, app.slabless.data.collection.CollectionRepository(db, clock), clock),
    )
    private val trades = app.slabless.data.trade.TradeRepository(db, app.slabless.data.collection.CollectionRepository(db, clock), clock)

    @Before
    fun routes() {
        tcgdex.routes["sets"] = 200 to """[{"id":"s1","name":"Set One","cardCount":{"total":120,"official":100}}]"""
        tcgdex.routes["sets/s1/7"] = 200 to card("s1-7", "7", "Leafling", "s1", "Set One", 100, pricing = PRICING)
        tcgdex.routes["cards?name=like%3Aleaf&pagination%3AitemsPerPage=60"] = 200 to "[" + brief("s1-7", "7", "Leafling") + "]"
    }

    @After fun tearDown() { db.close(); tcgdex.close() }

    @Test
    fun `typing searches the phone, submitting searches online`() = runTest {
        val vm = SearchViewModel(repo, SavedStateHandle(), trades)
        vm.onQueryChange("leaf")
        assertThat(vm.state.first { it.query == "leaf" }.showingOnline).isFalse()
        vm.submit()
        val done = vm.state.first { it.remote is RemoteSearch.Done }
        assertThat(done.showingOnline).isTrue()
        assertThat((done.remote as RemoteSearch.Done).hits.single().setName).isEqualTo("Set One")

        // Editing the text falls back to local results until the next submit.
        vm.onQueryChange("leafl")
        assertThat(vm.state.first { it.query == "leafl" }.showingOnline).isFalse()
    }

    @Test
    fun `number search, then the card is found offline on the phone`() = runTest {
        val vm = SearchViewModel(repo, SavedStateHandle(), trades)
        vm.onQueryChange("7/100")
        vm.submit()
        vm.state.first { it.remote is RemoteSearch.Done }
        tcgdex.server.close()
        vm.onQueryChange("leaf")
        assertThat(vm.state.first { it.query == "leaf" && it.local.isNotEmpty() }.local.single().cardId).isEqualTo("s1-7")
        vm.submit()
        assertThat(vm.state.first { it.remote is RemoteSearch.Offline }.remote).isEqualTo(RemoteSearch.Offline("leaf"))
    }

    @Test
    fun `opened with a query, it searches for it straight away`() = runTest {
        val vm = SearchViewModel(repo, SavedStateHandle(mapOf("query" to "leaf")), trades)
        assertThat(vm.currentQuery.value).isEqualTo("leaf")
        val done = vm.state.first { it.remote is RemoteSearch.Done }
        assertThat((done.remote as RemoteSearch.Done).hits.single().cardId).isEqualTo("s1-7")
    }

    @Test
    fun `from the trade sheet, a tapped result goes on Looking for`() = runTest {
        val vm = SearchViewModel(repo, SavedStateHandle(mapOf("query" to "leaf", "forTrade" to true)), trades)
        assertThat(vm.forTrade).isTrue()
        vm.state.first { it.remote is RemoteSearch.Done }
        var back = false
        vm.wantCard("s1-7") { back = true }
        val want = trades.observeSheet().first { it.wants.isNotEmpty() }.wants.single()
        assertThat(want.name to want.number).isEqualTo("Leafling" to "7/100")
        assertThat(back).isTrue()
    }

    @Test
    fun `blank submit does nothing`() = runTest {
        val vm = SearchViewModel(repo, SavedStateHandle(), trades)
        vm.submit()
        assertThat(vm.state.value.remote).isEqualTo(RemoteSearch.Idle)
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class SearchScreenTest {

    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    @Before fun pinLocale() = Locale.setDefault(Locale.UK)

    private val hits = listOf(
        SearchHit("s1-7", "Leafling", "Set One", "ONE", "7/100", null, 285, "EUR", 2),
        SearchHit("s2-9", "Leafling ex", "Set Two", null, "9/120", null, null, null, 0),
    )

    @Test
    fun `local results offer an online search and results open the card`() {
        var submitted = 0
        val opened = mutableListOf<String>()
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    SearchContent("leaf", SearchUiState("leaf", hits.take(1), RemoteSearch.Idle), {}, { submitted++ }, { opened += it }, autoFocus = false)
                }
            }
        }
        compose.onNodeWithText("On your phone").assertIsDisplayed()
        compose.onNodeWithText("Owned ×2").assertIsDisplayed()
        compose.onNodeWithText("Search all cards for \"leaf\"").performClick()
        compose.onNodeWithText("Leafling").performClick()
        assertThat(submitted).isEqualTo(1)
        assertThat(opened).containsExactly("s1-7")
    }

    @Test
    fun `screenshot of online results`() {
        compose.setContent {
            SlablessTheme(catalog.default.dark!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    SearchContent("leaf", SearchUiState("leaf", emptyList(), RemoteSearch.Done("leaf", hits)), {}, {}, {}, autoFocus = false)
                }
            }
        }
        compose.onNodeWithText("2 cards found").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/search_dark.png")
    }
}
