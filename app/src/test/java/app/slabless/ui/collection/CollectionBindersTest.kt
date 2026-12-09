package app.slabless.ui.collection

import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.collection.BinderRepository
import app.slabless.data.collection.CollectionGrouping
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.sets.SetProgressRepository
import app.slabless.data.collection.CollectionSort
import app.slabless.data.collection.OwnedCard
import app.slabless.data.cards.CardLookup
import app.slabless.data.cards.CardMatch
import app.slabless.data.cards.LookupResult
import app.slabless.data.db.entity.BinderEntity
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.pending.PendingScanRepository
import app.slabless.data.prices.PriceRefreshRepository
import app.slabless.data.settings.SettingsRepository
import app.slabless.data.cards.CardCache
import app.slabless.data.cards.SetRepository
import app.slabless.scan.ScanReading
import app.slabless.testing.FakeTcgdex
import app.slabless.testing.MainDispatcherRule
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import app.slabless.testing.testPreferencesDataStore
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import app.slabless.ui.binders.BinderEditing
import app.slabless.ui.binders.BinderRow
import app.slabless.ui.binders.ManageBindersContent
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
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
class CollectionBindersViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()
    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val tcgdex = FakeTcgdex()
    private val collection = CollectionRepository(db, clock)
    private val binders = BinderRepository(db, clock)

    @After fun tearDown() { db.close(); tcgdex.close() }

    private fun vm(scope: kotlinx.coroutines.CoroutineScope): CollectionViewModel {
        val api = tcgdex.api()
        val noLookup = object : CardLookup {
            override suspend fun lookup(reading: ScanReading) = LookupResult.NotFound
            override suspend fun cachedMatches(ids: List<String>) = emptyList<CardMatch>()
        }
        return CollectionViewModel(
            collection,
            PendingScanRepository(db.pendingScanDao(), noLookup, {}, clock),
            SettingsRepository(testPreferencesDataStore(tmp.root, scope)),
            PriceRefreshRepository(api, CardCache(db, SetRepository(api, db.setDao(), clock), clock), db, clock, 0),
            binders,
            SetProgressRepository(api, db, collection, clock),
            app.slabless.data.trade.TradeRepository(db, collection, clock),
        )
    }

    @Test
    fun `filter chips, selection and bulk move`() = runTest {
        val trade = binders.create("Trade", "teal")
        collection.addToCollection(card("a-1", name = "Alpha"), quantity = 2)
        collection.addToCollection(card("b-1", name = "Bravo"), quantity = 1, binderId = trade)
        collection.addToCollection(card("c-1", name = "Charlie"), quantity = 3)
        val vm = vm(backgroundScope)

        val all = vm.state.first { it != null && it.groups.size == 3 }!!
        assertThat(all.chips.map { it.label to it.copies }).containsExactly("All" to 6, "Unsorted" to 5, "Trade" to 1).inOrder()

        vm.setFilter(BinderFilter.Unsorted)
        assertThat(vm.state.first { it?.filter == BinderFilter.Unsorted }!!.groups.map { it.name }).containsExactly("Alpha", "Charlie")

        vm.toggleSelected("a-1"); vm.toggleSelected("c-1")
        assertThat(vm.state.first { it?.selected?.size == 2 }!!.selecting).isTrue()
        vm.moveSelected(trade)
        assertThat(vm.messages.first()).isEqualTo("Moved 2 cards to Trade.")
        val unsorted = vm.state.first { it != null && it.groups.isEmpty() }!!
        assertThat(unsorted.selecting).isFalse()
        assertThat(unsorted.chips.first { it.label == "Trade" }.copies).isEqualTo(6)
    }

    @Test
    fun `a deleted binder's filter falls back to All`() = runTest {
        val trade = binders.create("Trade", "teal")
        collection.addToCollection(card("a-1"), quantity = 1, binderId = trade)
        val vm = vm(backgroundScope)
        vm.setFilter(BinderFilter.Binder(trade))
        vm.state.first { it?.filter == BinderFilter.Binder(trade) }
        binders.delete(trade)
        val after = vm.state.first { it?.filter == BinderFilter.All }!!
        assertThat(after.groups.single().entries.single().binderId).isNull()
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class CollectionBindersScreenTest {

    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    @Before fun pinLocale() = Locale.setDefault(Locale.UK)

    private fun owned(id: Long, cardId: String, name: String, qty: Int, price: Long?, binder: BinderEntity?) = OwnedCard(
        itemId = id, cardId = cardId, name = name, setName = "Set", setCode = "SET", displayNumber = "$id/100", imageUrl = null,
        variantId = "n", variantLabel = "Normal", binderId = binder?.id, binderName = binder?.name, binderColor = binder?.color,
        quantity = qty, condition = CardCondition.NEAR_MINT, purchasePriceCents = null,
        latestPriceCents = price, latestPriceCurrency = price?.let { "EUR" }, dateAdded = id,
    )

    private val trade = BinderEntity(1, "Trade", "teal", 0, 0)
    private val main = BinderEntity(2, "Main", "violet", 1, 0)
    private val cards = listOf(
        owned(1, "a", "Alpha", 2, 150, trade),
        owned(2, "b", "Bravo", 1, 900, main),
        owned(3, "c", "Charlie", 1, null, null),
    )

    private fun state(selected: Set<String> = emptySet(), filter: BinderFilter = BinderFilter.All) = CollectionUiState(
        groups = CollectionGrouping.group(cards.filter(filter::matches), CollectionSort.RECENT),
        pending = emptyList(),
        chips = CollectionViewModel.chips(cards, listOf(trade, main)),
        filter = filter,
        selected = selected,
        binders = listOf(trade, main),
    )

    @Test
    fun `chips filter, long-press selects, move opens`() {
        val events = mutableListOf<String>()
        var current by androidx.compose.runtime.mutableStateOf(state())
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    CollectionContent(
                        state = current,
                        onScan = {}, onSearch = {}, onOpenPending = {}, onOpenCard = { events += "open:$it" },
                        onSort = {}, onRetry = {}, onDiscard = {},
                        onFilter = { events += "filter:$it" },
                        onManageBinders = { events += "manage" },
                        onToggleSelected = { events += "toggle:$it"; current = state(current.selected.let { s -> if (it in s) s - it else s + it }) },
                        onMoveSelected = { events += "move:$it" },
                    )
                }
            }
        }
        compose.onNodeWithText("Trade · 2").performClick()
        compose.onNodeWithText("Binders").performClick()
        compose.onNodeWithText("Charlie").performClick()
        compose.onNodeWithText("Alpha").performTouchInput { longClick() }
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/collection_selecting_light.png")
        compose.onNodeWithText("Bravo").performClick() // toggles while selecting
        compose.onNodeWithText("2 selected").assertIsDisplayed()
        compose.onNodeWithText("Move to binder").performClick()
        compose.onNodeWithText("Move 2 cards").assertIsDisplayed()
        compose.onNode(hasText("Move to Unsorted") and hasClickAction()).performClick()
        assertThat(events).containsExactly(
            "filter:${BinderFilter.Binder(1)}", "manage", "open:c", "toggle:a", "toggle:b", "move:null",
        ).inOrder()
    }

    @Test
    fun `screenshot of binder chips and filtered view`() {
        compose.setContent {
            SlablessTheme(catalog.byId("sprout")!!.dark!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    CollectionContent(
                        state = state(filter = BinderFilter.Binder(1)),
                        onScan = {}, onSearch = {}, onOpenPending = {}, onOpenCard = {}, onSort = {}, onRetry = {}, onDiscard = {},
                    )
                }
            }
        }
        compose.onNodeWithText("2 cards · €3.00", substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/collection_binder_dark.png")
    }

    @Test
    fun `manage binders shows a grid of tiles, reorders and chooses covers from the menu, and confirms delete`() {
        val events = mutableListOf<String>()
        var editing by androidx.compose.runtime.mutableStateOf<BinderEditing>(BinderEditing.None)
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    ManageBindersContent(
                        rows = listOf(BinderRow(trade, 2, 300), BinderRow(main, 1, 900)),
                        editing = editing,
                        error = null,
                        onNew = { events += "new" },
                        onEdit = { events += "edit:$it"; editing = BinderEditing.Existing(it) },
                        onMove = { id, d -> events += "move:$id:$d" },
                        onSave = { n, c -> events += "save:$n:$c" },
                        onDelete = { events += "delete:$it" },
                        onClose = { editing = BinderEditing.None },
                        onChooseCover = { events += "cover:$it" },
                    )
                }
            }
        }
        compose.onNodeWithText("2 cards · €3.00").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/manage_binders_light.png")
        compose.onNodeWithContentDescription("More for Main").performClick()
        compose.onNodeWithText("Move later").assertDoesNotExist() // already last
        compose.onNodeWithText("Move earlier").performClick()
        compose.onNodeWithContentDescription("More for Trade").performClick()
        compose.onNodeWithText("Choose cover card").performClick()
        compose.onNodeWithText("Trade").performClick()
        compose.onNodeWithText("Delete binder (cards move to Unsorted)").performClick()
        compose.onNodeWithText("Its 2 cards move to Unsorted. No cards are deleted.").assertIsDisplayed()
        compose.onNodeWithText("Delete").performClick()
        assertThat(events).containsExactly("move:2:-1", "cover:1", "edit:1", "delete:1").inOrder()
    }
}
