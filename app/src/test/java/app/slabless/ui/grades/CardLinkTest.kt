package app.slabless.ui.grades

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.db.entity.BinderEntity
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardLinkStatus
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.data.grading.CardLink
import app.slabless.data.grading.OwnedCopy
import app.slabless.scan.CollectorNumber
import app.slabless.scan.ScanReading
import app.slabless.testing.card
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.Locale
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h1100dp-xxhdpi")
class CardLinkTest {
    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    @Before fun pinLocale() = Locale.setDefault(Locale.UK)

    private val leafling = card("s1-7", name = "Leafling", setId = "s1", number = "7", total = 100)
        .copy(setName = "Set One", rarity = "Rare holo", imageSmallUrl = null, imageLargeUrl = null)
    private val pebblet = card("s2-7", name = "Pebblet", setId = "s2", number = "7", total = 100).copy(setName = "Old Coast", imageSmallUrl = null)
    private val trades = BinderEntity(id = 3, name = "Trades", color = "teal", sortOrder = 0, createdAt = 0)
    private val earlier = PreGradeEntity(
        id = 5, imageKey = "e", createdAt = 1_759_400_000_000, frontLeft = 250, frontRight = 250, frontTop = 250, frontBottom = 250,
        gradeLow = 7, gradeHigh = 8,
    )
    private fun copy(id: Long, qty: Int, binder: BinderEntity?, paid: Long?) = CollectionItemEntity(
        id = id, cardId = "s1-7", variantId = "holo", quantity = qty, condition = CardCondition.NEAR_MINT,
        purchasePriceCents = paid, dateAdded = 0, binderId = binder?.id,
    )
    private val copies = listOf(
        OwnedCopy(copy(1, 1, trades, 1200), "Holo", trades, listOf(earlier)),
        OwnedCopy(copy(2, 2, null, null), "Holo", null, emptyList()),
    )
    private val read = ScanReading(CollectorNumber("7", "100"), "Leafling")

    private val events = mutableListOf<String>()
    private val actions = LinkActions(
        onPick = { events += "pick $it" }, onFind = { events += "find" }, onOpenCard = { events += "open $it" },
        onAddToCollection = { events += "add" }, onChooseCopy = { events += "copy $it" },
    )

    private fun show(link: CardLink, dark: Boolean = false) {
        compose.setContent {
            SlablessTheme(if (dark) catalog.byId("ribbon")!!.dark!! else catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background).verticalScroll(rememberScrollState()).padding(16.dp)) {
                    CardLinkSection(link, actions)
                }
            }
        }
    }

    @Test
    fun `linked from its number, with your copies to choose from`() {
        show(CardLink(CardLinkStatus.FOUND, leafling, read, copies = copies))
        compose.onNodeWithText("Found from the number on the card").assertIsDisplayed()
        compose.onNodeWithText("In your collection: 3 copies").assertIsDisplayed()
        compose.onNodeWithText("Which copy? Not chosen").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/cardlink_linked_light.png")
        compose.onNodeWithText("Not this card? Change").performClick()
        compose.onNodeWithText("Open card page").performClick()
        assertThat(events).containsExactly("find", "open s1-7").inOrder()
    }

    @Test
    fun `the copy chosen, or a card you don't own`() {
        show(CardLink(CardLinkStatus.CHOSEN, leafling, null, copies = copies, copyId = 1), dark = true)
        compose.onNodeWithText("Your copy: Holo · Near mint").assertIsDisplayed()
        compose.onNodeWithText("Trades · paid €12.00").assertIsDisplayed()
        compose.onNodeWithText("Found from the number on the card").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/cardlink_copy_dark.png")
    }

    @Test
    fun `not owned offers adding it`() {
        show(CardLink(CardLinkStatus.FOUND, leafling, read))
        compose.onNodeWithText("Add to collection").performClick()
        assertThat(events).containsExactly("add")
    }

    @Test
    fun `several cards fit the number`() {
        show(CardLink(CardLinkStatus.PICK, null, read, listOf(pebblet, leafling), setOf("s1-7")))
        compose.onNodeWithText("The number on it, 7/100, is on more than one card. Pick yours:").assertIsDisplayed()
        compose.onNodeWithText("In your collection").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/cardlink_pick_light.png")
        compose.onNodeWithText("Leafling").performClick()
        compose.onNodeWithText("None of these? Search for it").performClick()
        assertThat(events).containsExactly("pick s1-7", "find").inOrder()
    }

    @Test
    fun `picking comes first on the result page, says why, and shows three cards until asked for more`() {
        val more = (1..3).map { pebblet.copy(id = "p$it", name = "Pebblet $it") }
        val entity = PreGradeEntity(id = 1, imageKey = "k", createdAt = 0, frontLeft = 250, frontRight = 250, frontTop = 300, frontBottom = 300)
        var waits by mutableStateOf(true)
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    PreGradeResultContent(
                        PreGradeResultUi(
                            app.slabless.data.db.dao.PreGradeWithCard(entity, null), SideUi(null, app.slabless.grading.Centering(2.5, 2.5, 3.0, 3.0, 1.0)), null,
                            app.slabless.data.grading.estimateOf(entity), centeringWaitsForCard = waits,
                        ),
                        link = CardLink(CardLinkStatus.PICK, null, read, more + leafling), linkActions = actions,
                    )
                }
            }
        }
        compose.onNodeWithText("Which card is it?").assertIsDisplayed()
        compose.onNodeWithText("Why it matters", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Leafling").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/cardlink_pick_first_light.png")
        compose.onNodeWithText("Show all 4").performScrollTo().performClick()
        compose.onNodeWithText("Leafling").performScrollTo().performClick()
        assertThat(events).containsExactly("pick s1-7")
        waits = false // an older pre-grade: its centering can't be measured again, so no promise
        compose.onNodeWithText("Why it matters", substring = true).assertDoesNotExist()
    }

    @Test
    fun `nothing read, offline, or no card fits`() {
        show(CardLink(CardLinkStatus.UNREAD, null, null))
        compose.onNodeWithText("couldn't be read", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Find the card").performClick()
        assertThat(events).containsExactly("find")
    }

    @Test
    fun `waiting for the internet`() {
        show(CardLink(CardLinkStatus.WAITING, null, read), dark = true)
        compose.onNodeWithText("Read 7/100, not looked up yet").assertIsDisplayed()
        compose.onNodeWithText("Find it now instead").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/cardlink_waiting_dark.png")
    }

    @Test
    fun `which of your copies`() {
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.surface).padding(16.dp)) {
                    CopyChoices(CardLink(CardLinkStatus.FOUND, leafling, read, copies = copies), onPick = { events += "copy $it" })
                }
            }
        }
        compose.onNodeWithText("You have 3 copies of Leafling.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Pre-graded 7–8 on 2 Oct").assertIsDisplayed()
        compose.onNodeWithText("One of the 2 gets a row of its own").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/cardlink_copies_light.png")
        compose.onNodeWithText("Holo · Near mint · ×2").performClick()
        compose.onNodeWithText("Not one of these, or not sure").performClick()
        assertThat(events).containsExactly("copy 2", "copy null").inOrder()
    }
}
