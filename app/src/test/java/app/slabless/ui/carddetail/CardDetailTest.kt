package app.slabless.ui.carddetail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.collection.RecentlyRemoved
import app.slabless.data.db.dao.CollectionItemWithCard
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.testing.MainDispatcherRule
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import app.slabless.ui.navigation.ShellViewModel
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
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class CardDetailTest {

    @get:Rule val compose = createComposeRule()
    @get:Rule val main = MainDispatcherRule()

    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())
    private val now = 1_800_000_000_000L
    private val variants = listOf(
        CardVariantEntity("s1-7", "n", "normal", "Normal", 0, 3, 6, now - 86_400_000),
        CardVariantEntity("s1-7", "r", "reverse", "Reverse holo", 2, 80, 120, now - 86_400_000),
    )
    private val copy = CollectionItemWithCard(
        item = CollectionItemEntity(id = 5, cardId = "s1-7", variantId = "r", quantity = 2, condition = CardCondition.NEAR_MINT, purchasePriceCents = 150, dateAdded = now),
        card = card("s1-7", name = "Leafling", number = "7", total = 100).copy(setName = "Set One", setCode = "ONE", imageSmallUrl = null),
        variants = variants,
    )

    private val today = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay()
    private val history = listOf(60L, 64L, 61L, 70L, 75L, 72L, 80L).mapIndexed { i, cents ->
        app.slabless.data.prices.PricePoint(today - 24 + i * 4, cents)
    }

    @Before fun pinLocale() = Locale.setDefault(Locale.UK)

    @Test
    fun `shows prices for the owned variant and saves only real changes`() {
        var saved: List<Any?>? = null
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    CardDetailContent(copy, onSave = { v, q, c, p -> saved = listOf(v, q, c, p) }, onRemove = {}, now = now)
                }
            }
        }
        compose.onNodeWithText("Market price · Reverse holo").assertIsDisplayed()
        compose.onAllNodesWithText("€0.80").assertCountEquals(2) // price card + variant list
        compose.onNodeWithText("Updated yesterday").assertIsDisplayed()
        compose.onNodeWithText("Your 2 copies: €1.60").assertIsDisplayed()
        compose.onNodeWithText("No changes").assertIsNotEnabled()

        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("Normal"))
        compose.onNodeWithText("Normal").performClick()
        list.performScrollToNode(hasContentDescription("Increase quantity"))
        compose.onNodeWithContentDescription("Increase quantity").performClick()
        list.performScrollToNode(hasText("Market price · Normal"))
        compose.onNodeWithText("Market price · Normal").assertIsDisplayed()
        compose.onNodeWithText("Save changes").assertIsEnabled().performClick()
        assertThat(saved).containsExactly("n", 3, CardCondition.NEAR_MINT, 150L).inOrder()
    }

    @Test
    fun `screenshot of card detail`() {
        compose.setContent {
            SlablessTheme(catalog.byId("ember")!!.dark!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    CardDetailContent(copy, history = history, onSave = { _, _, _, _ -> }, onRemove = {}, now = now)
                }
            }
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Price history (Cardmarket)"))
        compose.onNodeWithContentDescription("Price went from", substring = true).assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/card_detail_ember_dark.png")
    }
}

@RunWith(AndroidJUnit4::class)
class CardDetailViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    private val db = inMemoryDatabase()
    private val repo = CollectionRepository(db, MutableClock())
    private val removed = RecentlyRemoved()

    @After fun tearDown() = db.close()

    @Test
    fun `remove offers undo and undo restores the copy`() = runTest {
        val id = repo.addToCollection(card(name = "Leafling"), quantity = 2)
        val vm = CardDetailViewModel(SavedStateHandle(mapOf("itemId" to id)), repo, removed)
        vm.state.first { it is CardDetailUiState.Loaded }
        vm.remove()
        assertThat(vm.events.first()).isEqualTo(CardDetailEvent.Removed)
        assertThat(db.collectionDao().getById(id)).isNull()
        val pending = removed.removed.value!!
        assertThat(pending.cardName).isEqualTo("Leafling")

        val shell = ShellViewModel(removed, repo)
        shell.undo(pending)
        assertThat(removed.removed.value).isNull()
        assertThat(repo.observeCollection().first { it.isNotEmpty() }.single().quantity).isEqualTo(2)
    }

    @Test
    fun `save updates the copy`() = runTest {
        val id = repo.addToCollection(card(), quantity = 1)
        val vm = CardDetailViewModel(SavedStateHandle(mapOf("itemId" to id)), repo, removed)
        vm.save("", 4, CardCondition.PLAYED, 99)
        assertThat(vm.events.first()).isEqualTo(CardDetailEvent.Saved)
        assertThat(db.collectionDao().getById(id)!!.quantity).isEqualTo(4)
    }

    @Test
    fun `missing copy is reported`() = runTest {
        val vm = CardDetailViewModel(SavedStateHandle(mapOf("itemId" to 404L)), repo, removed)
        assertThat(vm.state.first { it != CardDetailUiState.Loading }).isEqualTo(CardDetailUiState.Missing)
    }
}
