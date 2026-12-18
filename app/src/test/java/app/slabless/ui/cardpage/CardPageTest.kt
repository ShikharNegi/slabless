package app.slabless.ui.cardpage

import app.slabless.data.db.entity.CardLanguage
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.cards.CardCache
import app.slabless.data.cards.SetRepository
import app.slabless.data.collection.CardPageData
import app.slabless.data.collection.CardPageRepository
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.collection.RecentlyRemoved
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.data.db.entity.PriceSource
import app.slabless.data.grading.PreGradeRepository
import app.slabless.data.prices.PricePoint
import app.slabless.data.prices.PriceRefreshRepository
import app.slabless.testing.FakeTcgdex
import app.slabless.testing.MainDispatcherRule
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val leafling = card("s1-7", name = "Leafling", number = "7", total = 100).copy(
    setName = "Set One", setCode = "ONE", imageSmallUrl = null, imageLargeUrl = null,
    latestPriceCents = 3, latestPriceCurrency = "EUR", latestPriceSource = PriceSource.CARDMARKET,
)
private val variants = listOf(
    CardVariantEntity("s1-7", "n", "normal", "Normal", 0, 3, 6),
    CardVariantEntity("s1-7", "r", "reverse", "Reverse holo", 2, 80, 120, cardmarketAvg7Cents = 75),
    CardVariantEntity("s1-7", "sb", "reverse", "Reverse holo · Starburst pattern", 12, 190, 97),
)

class CardPageRowsTest {
    private fun data(copies: List<CollectionItemEntity>, vars: List<CardVariantEntity> = variants) =
        CardPageData(leafling, vars, copies, emptyMap())

    @Test
    fun `every variant gets a row, owned ones per condition`() {
        val rows = CardPageViewModel.buildRows(
            data(
                listOf(
                    CollectionItemEntity(id = 1, cardId = "s1-7", variantId = "r", quantity = 2, dateAdded = 0),
                    CollectionItemEntity(id = 2, cardId = "s1-7", variantId = "r", quantity = 1, condition = CardCondition.PLAYED, dateAdded = 0),
                ),
            ),
        )
        assertThat(rows.map { Triple(it.variantLabel, it.itemId, it.quantity) }).containsExactly(
            Triple("Normal", null, 0),
            Triple("Reverse holo", 1L, 2),
            Triple("Reverse holo", 2L, 1),
            Triple("Reverse holo · Starburst pattern", null, 0),
        ).inOrder()
        assertThat(rows[1].eurCents).isEqualTo(80)
    }

    @Test
    fun `copies without a known variant and cards without variant data`() {
        val rows = CardPageViewModel.buildRows(data(listOf(CollectionItemEntity(id = 3, cardId = "s1-7", variantId = "", dateAdded = 0))))
        assertThat(rows.last().variantLabel).isEqualTo(CardPageViewModel.NO_VARIANT_LABEL)
        assertThat(rows.last().eurCents).isEqualTo(3)

        val bare = CardPageViewModel.buildRows(data(emptyList(), vars = emptyList()))
        assertThat(bare.single().variantLabel).isEqualTo("Standard")
        assertThat(bare.single().itemId).isNull()
    }
}

@RunWith(AndroidJUnit4::class)
class CardPageViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val tcgdex = FakeTcgdex()
    private val api = tcgdex.api()
    private val collection = CollectionRepository(db, clock)
    private val removed = RecentlyRemoved()
    private val refresh = PriceRefreshRepository(api, CardCache(db, SetRepository(api, db.setDao(), clock), clock), db, clock, pacingMillis = 0)

    @Before
    fun seed() = runBlocking {
        db.cardDao().insertIfAbsent(leafling.copy(priceUpdatedAt = clock.millis()))
        db.cardVariantDao().upsertAll(variants)
    }

    @After fun tearDown() { db.close(); tcgdex.close() }

    private fun vm(cardId: String = "s1-7") =
        CardPageViewModel(SavedStateHandle(mapOf("cardId" to cardId)), CardPageRepository(db), collection, refresh, removed, preGrades,
            app.slabless.data.cards.OwnCardPictures(
                db, java.io.File("build/tmp/cardpage-own"), java.io.File("build/tmp/cardpage-preview"), preGrades, { null }, clock,
                kotlinx.coroutines.Dispatchers.Unconfined,
            ),
            app.slabless.data.trade.TradeRepository(db, collection, clock),
            app.slabless.data.cards.ReprintPictures(api, db, clock),
            app.slabless.data.cards.JapanesePictures(api, db, clock),
            app.slabless.data.cards.CardNames(db, tcgdex.languages()),
        )

    private val preGrades = PreGradeRepository(db, java.io.File("build/tmp/cardpage-pregrades"), clock, kotlinx.coroutines.Dispatchers.Unconfined)

    @Test
    fun `each language is its own row, with the printed name looked up when a copy's language changes`() = runTest {
        tcgdex.routes["/v2/de/cards/s1-7"] = 200 to FakeTcgdex.card("s1-7", "7", "Blattling", "s1", "Set", 100)
        val english = collection.addOneOfVariant("s1-7", "n")
        val other = collection.addToCollection(leafling, variantId = "n", language = CardLanguage.FRENCH)
        assertThat(other).isNotEqualTo(english)
        val vm = vm()
        vm.save(other, "n", 1, CardCondition.NEAR_MINT, null, CardLanguage.GERMAN)
        val loaded = vm.state.first { (it as? CardPageUiState.Loaded)?.data?.printedNames?.isNotEmpty() == true } as CardPageUiState.Loaded
        assertThat(loaded.data.printedNames).containsExactly(CardLanguage.GERMAN, "Blattling")
        assertThat(loaded.rows.filter { it.variantId == "n" }.map { it.language }).containsExactly(CardLanguage.ENGLISH, CardLanguage.GERMAN)
    }

    @Test
    fun `lists the card's pre-grades and puts the latest on its copy`() = runTest {
        val copy = collection.addOneOfVariant("s1-7", "n")
        fun row(at: Long, low: Int, item: Long?) = PreGradeEntity(
            imageKey = "k$at", createdAt = at, cardId = "s1-7", frontLeft = 250, frontRight = 250, frontTop = 250, frontBottom = 250,
            gradeLow = low, gradeHigh = low + 1, gradeLikely = low, collectionItemId = item,
        )
        db.preGradeDao().insert(row(1_000, 7, copy))
        val latest = db.preGradeDao().insert(row(3_000, 8, copy))
        db.preGradeDao().insert(row(2_000, 9, null))
        val loaded = vm().loaded { it.preGrades.size == 3 }
        assertThat(loaded.preGrades.map { it.copy }).containsExactly("Your copy in Unsorted", "Copy not chosen", "Earlier check of your copy in Unsorted").inOrder()
        assertThat(loaded.preGrades.map { it.earlier }).containsExactly(false, false, true).inOrder()
        val owned = loaded.rows.single { it.itemId == copy }
        assertThat(owned.preGradeId).isEqualTo(latest)
        assertThat(owned.preGradeRange).isEqualTo(loaded.preGrades.first().summary.gradeRange)
    }

    private suspend fun CardPageViewModel.loaded(predicate: (CardPageUiState.Loaded) -> Boolean = { true }) =
        state.first { it is CardPageUiState.Loaded && predicate(it) } as CardPageUiState.Loaded

    @Test
    fun `plus adds a variant, minus to zero removes it with undo`() = runTest {
        val vm = vm()
        val initial = vm.loaded()
        assertThat(initial.fetch).isEqualTo(PriceRefreshRepository.CardFetch.FRESH) // no request needed
        vm.plus(initial.rows.first { it.variantId == "sb" })
        val owned = vm.loaded { s -> s.rows.any { it.variantId == "sb" && it.itemId != null } }.rows.first { it.variantId == "sb" }
        assertThat(owned.quantity).isEqualTo(1)
        assertThat(owned.condition).isEqualTo(CardCondition.NEAR_MINT)

        vm.plus(owned)
        val two = vm.loaded { s -> s.rows.first { it.variantId == "sb" }.quantity == 2 }
        assertThat(two.data.totalEurCents).isEqualTo(380)

        val row = two.rows.first { it.variantId == "sb" }
        vm.minus(row); vm.loaded { s -> s.rows.first { it.variantId == "sb" }.quantity == 1 }
        vm.minus(vm.loaded().rows.first { it.variantId == "sb" })
        vm.loaded { s -> s.rows.first { it.variantId == "sb" }.itemId == null }
        assertThat(removed.removed.first { it != null }!!.cardName).isEqualTo("Leafling")
    }

    @Test
    fun `an uncached card that can't be fetched offline says so`() = runTest {
        tcgdex.server.close()
        val vm = vm("unknown-1")
        val state = vm.state.first { it is CardPageUiState.Unavailable }
        assertThat(state).isEqualTo(CardPageUiState.Unavailable(offline = true))
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class CardPageScreenTest {

    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())
    private val now = 1_800_000_000_000L
    private val today = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay()
    private val copies = listOf(
        CollectionItemEntity(id = 1, cardId = "s1-7", variantId = "n", quantity = 3, dateAdded = 0),
        CollectionItemEntity(id = 2, cardId = "s1-7", variantId = "r", quantity = 1, purchasePriceCents = 50, dateAdded = 0),
    )
    private val history = mapOf(
        "n" to listOf(4L, 3L, 3L, 2L, 3L).mapIndexed { i, c -> PricePoint(today - 20 + i * 5, c) },
        "r" to listOf(60L, 70L, 65L, 90L, 80L).mapIndexed { i, c -> PricePoint(today - 20 + i * 5, c) },
    )
    private val binders = listOf(app.slabless.data.db.entity.BinderEntity(id = 9, name = "Trade", color = "teal", sortOrder = 0, createdAt = 0))
    private val data = CardPageData(leafling.copy(priceUpdatedAt = now), variants, copies.map { if (it.id == 1L) it.copy(binderId = 9) else it }, history, binders)

    @Before fun pinLocale() = Locale.setDefault(Locale.UK)

    private val plus = mutableListOf<String>()
    private val minus = mutableListOf<Long?>()
    private var saved: List<Any?>? = null
    private var moved: Triple<Long, Int, Long?>? = null

    private fun show(dark: Boolean = false) {
        compose.setContent {
            SlablessTheme(if (dark) catalog.byId("ribbon")!!.dark!! else catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    CardPageContent(
                        data = data,
                        rows = CardPageViewModel.buildRows(data),
                        fetch = PriceRefreshRepository.CardFetch.FRESH,
                        onPlus = { plus += it.variantId },
                        onMinus = { minus += it.itemId },
                        onSave = { id, v, q, c, p, _ -> saved = listOf(id, v, q, c, p) },
                        onRemove = {},
                        onMove = { id, q, b -> moved = Triple(id, q, b) },
                        now = now,
                    )
                }
            }
        }
    }

    @Test
    fun `lists pre-grades with the copy each one is, and a chip on that copy`() {
        val summary = app.slabless.ui.home.PreGradeUi(42, "8–9", 0.9f, "Estimated range", null, flaggedIssue = "Light whitening, back top-left corner")
        val grades = listOf(
            CardPreGrade(summary, now, detailed = true, copy = "Your copy in Trade", earlier = false, photo = null),
            CardPreGrade(summary.copy(id = 41, gradeRange = "7–8", flaggedIssue = null), now - 86_400_000L * 50, false, "Earlier check of your copy in Trade", true, null),
        )
        val rows = CardPageViewModel.buildRows(data).map { if (it.itemId == 1L) it.copy(preGradeRange = "8–9", preGradeId = 42) else it }
        val opened = mutableListOf<Long>()
        var again = 0
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    CardPageContent(
                        data = data, rows = rows, fetch = PriceRefreshRepository.CardFetch.FRESH,
                        onPlus = {}, onMinus = {}, onSave = { _, _, _, _, _, _ -> }, onRemove = {}, onMove = { _, _, _ -> }, now = now,
                        preGrades = grades, onOpenPreGrade = { id, _ -> opened += id }, onPreGrade = { again++ },
                    )
                }
            }
        }
        // the Prices card sits above the pre-grades
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Light whitening, back top-left corner"))
        compose.onNodeWithText("Your copy in Trade").assertIsDisplayed()
        compose.onNodeWithText("Light whitening, back top-left corner").assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Earlier check of your copy in Trade"))
        compose.onNodeWithText("Earlier check of your copy in Trade").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Pre-grade it again"))
        compose.onNodeWithText("Pre-grade it again").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Pre-graded 8–9"))
        compose.onNodeWithText("Pre-graded 8–9").performClick()
        assertThat(opened).containsExactly(41L, 42L).inOrder()
        assertThat(again).isEqualTo(1)
    }

    @Test
    fun `shows total, rows with steppers, and adds an unowned variant`() {
        show()
        compose.onNodeWithText("4 copies").assertIsDisplayed()
        compose.onNodeWithText("€0.89").assertIsDisplayed() // 3 × 0.03 + 0.80
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasContentDescription("Add one Reverse holo · Starburst pattern"))
        compose.onNodeWithContentDescription("Add one Reverse holo · Starburst pattern").performClick()
        compose.onNodeWithContentDescription("Remove one Reverse holo · Starburst pattern").assertIsNotEnabled()
        list.performScrollToNode(hasText("Near mint · paid €0.50"))
        compose.onNodeWithContentDescription("Remove one Normal").performClick()
        assertThat(plus).containsExactly("sb")
        assertThat(minus).containsExactly(1L)
    }

    @Test
    fun `edit sheet changes condition and saves`() {
        show()
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasContentDescription("Edit Reverse holo"))
        compose.onNodeWithContentDescription("Edit Reverse holo").performClick()
        compose.onNodeWithText("7-day avg €0.75 · TCGplayer US$1.20").assertIsDisplayed()
        compose.onNodeWithText("Condition: Near mint").performClick()
        compose.onNodeWithText("Played").performClick()
        compose.onNodeWithText("Save changes").performClick()
        assertThat(saved).containsExactly(2L, "r", 1, CardCondition.PLAYED, 50L).inOrder()
    }

    @Test
    fun `rows show their binder and some copies can be moved`() {
        show()
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasContentDescription("Edit Normal"))
        compose.onNodeWithText("Trade").assertIsDisplayed()
        compose.onNodeWithContentDescription("Edit Normal").performClick()
        compose.onNodeWithText("Move to binder… (now in Trade)").performClick()
        compose.onNodeWithText("Choose another binder").assertIsNotEnabled()
        compose.onNodeWithText("Move to: Trade").performClick()
        compose.onNode(hasText("Unsorted") and hasClickAction()).performClick()
        compose.onNodeWithContentDescription("Move fewer").performClick()
        compose.onNodeWithText("Move 2 to Unsorted").performClick()
        assertThat(moved).isEqualTo(Triple(1L, 2, null))
    }

    @Test
    fun `screenshots`() {
        show(dark = true)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/card_page_ribbon_dark.png")
        compose.onNode(hasScrollAction()).performScrollToNode(hasContentDescription("Add one Reverse holo · Starburst pattern"))
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/card_page_ribbon_dark_rows.png")
    }
}
