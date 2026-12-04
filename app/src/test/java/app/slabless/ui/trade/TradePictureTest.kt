package app.slabless.ui.trade

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.TradeWantEntity
import app.slabless.data.trade.TradeLook
import app.slabless.data.trade.TradeOffer
import app.slabless.data.trade.TradeSheet
import app.slabless.data.trade.TradeSize
import app.slabless.data.trade.TradeStyle
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The shared trade picture and its editor. Pictures go to build/outputs/roborazzi/ (trade_*.png) to look at. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w390dp-h844dp-xxhdpi")
class TradePictureTest {

    @get:Rule val compose = createComposeRule()
    private val fonts by lazy { TradeSharer(ApplicationProvider.getApplicationContext(), Dispatchers.Unconfined).fonts }

    @Before fun pinLocale() = Locale.setDefault(Locale.UK)

    // invented names; pictures are plain colour fills (no artwork)
    private val names = listOf("Stormcrest", "Voltwing", "Quillfox", "Tidewhisker", "Mossling", "Emberkit", "Frostmane", "Sunpetal", "Shadewing")

    private fun owned(i: Int, quantity: Int = 1) = OwnedCard(
        itemId = i.toLong(), cardId = "c-$i", name = names[i % names.size], setName = "Ember Crown", setCode = "EMC",
        displayNumber = "%03d/197".format(10 + i * 17), imageUrl = "pic-$i", variantId = "", variantLabel = if (i % 2 == 0) "Reverse holo" else "Holo",
        quantity = quantity, condition = CardCondition.NEAR_MINT, purchasePriceCents = null, latestPriceCents = 120L + i * 731, latestPriceCurrency = "EUR",
        dateAdded = 0,
    )

    private fun want(i: Int) = TradeWantEntity("w-$i", name = names[(i + 4) % names.size], setCode = "NLT", number = "%03d/198".format(40 + i * 23), picture = "pic-${i + 20}", addedAt = i.toLong())

    private fun sheet(offers: Int, wants: Int) = TradeSheet(
        offers = (0 until offers).map { TradeOffer(owned(it, quantity = if (it == 2) 3 else 1), if (it == 2) 2 else 1) },
        wants = (0 until wants).map { want(it) },
    )

    private fun picture(address: String): Bitmap {
        val hue = (address.hashCode() and 0xff) * 360f / 255f
        val bmp = Bitmap.createBitmap(245, 342, Bitmap.Config.ARGB_8888)
        val a = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.9f))
        val b = android.graphics.Color.HSVToColor(floatArrayOf((hue + 40) % 360, 0.7f, 0.45f))
        Canvas(bmp).drawRect(0f, 0f, 245f, 342f, Paint().apply { shader = LinearGradient(0f, 0f, 245f, 342f, a, b, Shader.TileMode.CLAMP) })
        return bmp
    }

    private fun content(look: TradeLook, offers: Int, wants: Int) = TradeFaces.of(sheet(offers, wants), look, "2 Dec 2026", emptyMap(), Locale.UK)

    private fun save(bmp: Bitmap, name: String) {
        val out = File("build/outputs/roborazzi/$name.png").apply { parentFile?.mkdirs() }
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `faces carry set code, version, condition and only Cardmarket prices`() {
        val c = content(TradeLook(prices = true), 3, 1)
        assertThat(c.have[2].number).isEqualTo("EMC 044/197")
        assertThat(c.have[2].detail).isEqualTo("Reverse holo · NM")
        assertThat(c.have[2].quantity).isEqualTo(2)
        assertThat(c.have[0].price).isEqualTo("€1.20")
        assertThat(c.want.single().detail).isEqualTo("Any version")
        assertThat(c.want.single().price).isNull() // not stored on the phone
    }

    @Test
    fun `cards that don't fit go on further pictures, sections carried over`() {
        val story = TradeLook(size = TradeSize.STORY)
        val m = TradePicture.Metrics.of(TradeSize.STORY)
        // three rows of tiles fit a story under a one-line title
        assertThat(TradePicture.paginate(content(story, 8, 4), m, headerH = 200f)).hasSize(1)
        val pages = TradePicture.paginate(content(story, 13, 6), m, headerH = 200f)
        assertThat(pages.size).isAtLeast(2)
        assertThat(pages.flatten().sumOf { it.cards.size }).isEqualTo(19)
        assertThat(pages.flatten().count { it.continued }).isAtLeast(1)
        // without pictures the tiles are short: everything on one
        assertThat(TradePicture.paginate(content(story.copy(pictures = false), 13, 6), m, headerH = 200f)).hasSize(1)
        // nothing at all still makes one (empty) picture
        assertThat(TradePicture.paginate(content(story, 0, 0), m, headerH = 200f)).hasSize(1)
    }

    @Test
    fun `few cards are drawn as big as fits, never bigger than one card alone`() {
        val story = TradeLook(size = TradeSize.STORY)
        val m = TradePicture.Metrics.of(TradeSize.STORY)
        val one = TradePicture.plan(content(story, 1, 0), m, headerH = 200f)
        assertThat(one.pages).hasSize(1)
        assertThat(one.grid.fitted).isTrue()
        assertThat(one.grid.tileW).isWithin(1f).of(m.contentW * m.maxTile)
        assertThat(one.grid.k).isGreaterThan(1f)
        assertThat(one.wantsLargePictures).isTrue()

        val post = TradeLook(size = TradeSize.POST)
        val pm = TradePicture.Metrics.of(TradeSize.POST)
        val postOne = TradePicture.plan(content(post, 1, 0), pm, headerH = 160f).grid
        val postTwo = TradePicture.plan(content(post, 2, 0), pm, headerH = 160f).grid
        assertThat(postTwo.tileW).isAtMost(postOne.tileW + 0.5f)
        assertThat(postTwo.cols).isAtLeast(2)

        // the more cards, the smaller (or equal), but never below today's tile
        val sizes = (1..8).map { TradePicture.plan(content(story, it, 0), m, headerH = 200f).grid.tileW }
        assertThat(sizes).isInOrder(Comparator.reverseOrder<Float>())
        assertThat(sizes.min()).isAtLeast(m.tileW - 0.5f)
    }

    @Test
    fun `HAVE and WANT go side by side when that gives bigger cards`() {
        val story = TradeLook(size = TradeSize.STORY)
        val m = TradePicture.Metrics.of(TradeSize.STORY)
        val oneEach = TradePicture.plan(content(story, 1, 1), m, headerH = 200f)
        assertThat(oneEach.grid.side).isTrue()
        assertThat(oneEach.pages.single().map { it.want }).containsExactly(false, true).inOrder()
        // 3 + 2: side by side would make the cards smaller, so they stay stacked
        assertThat(TradePicture.plan(content(story, 3, 2), m, headerH = 200f).grid.side).isFalse()
        // one section only: never side by side
        assertThat(TradePicture.plan(content(story, 2, 0), m, headerH = 200f).grid.side).isFalse()
    }

    @Test
    fun `many cards keep today's grid over several pictures, and text-only tiles don't grow`() {
        val story = TradeLook(size = TradeSize.STORY)
        val m = TradePicture.Metrics.of(TradeSize.STORY)
        val many = TradePicture.plan(content(story, 13, 6), m, headerH = 200f)
        assertThat(many.grid).isEqualTo(m.standard)
        assertThat(many.pages.size).isAtLeast(2)
        assertThat(many.wantsLargePictures).isFalse()

        val names = TradePicture.plan(content(story.copy(pictures = false), 1, 0), m, headerH = 200f).grid
        assertThat(names.k).isEqualTo(1f)
        assertThat(names.tileW).isGreaterThan(m.tileW)
    }

    @Test
    fun `large pictures swap TCGdex's small address and leave others alone`() {
        assertThat(TradeFaces.largePicture("https://assets.tcgdex.net/en/sv/sv03/125/low.webp"))
            .isEqualTo("https://assets.tcgdex.net/en/sv/sv03/125/high.webp")
        assertThat(TradeFaces.largePicture("own-picture:abc.jpg")).isEqualTo("own-picture:abc.jpg")
        val c = TradeFaces.withLargePictures(content(TradeLook(), 1, 1).let { it.copy(have = it.have.map { f -> f.copy(picture = "x/low.webp") }) })
        assertThat(c.have.single().picture).isEqualTo("x/high.webp")
        assertThat(c.want.single().picture).isEqualTo("pic-20")
    }

    @Test
    fun `draws few cards large`() {
        save(TradePicture.render(content(TradeLook(), 1, 0), fonts, ::picture).single(), "trade_one_story")
        save(TradePicture.render(content(TradeLook(size = TradeSize.POST), 1, 0), fonts, ::picture).single(), "trade_one_post")
        val note = "Dublin · DM @cardfan"
        save(TradePicture.render(content(TradeLook(style = TradeStyle.OCEAN, note = note, prices = true), 1, 1), fonts, ::picture).single(), "trade_side_story")
        save(TradePicture.render(content(TradeLook(style = TradeStyle.JUNGLE, size = TradeSize.POST, note = note), 1, 2), fonts, ::picture).single(), "trade_side_post")
        save(TradePicture.render(content(TradeLook(style = TradeStyle.NIGHT), 3, 0), fonts, ::picture).single(), "trade_three_story")
        save(TradePicture.render(content(TradeLook(style = TradeStyle.CANDY, pictures = false), 2, 1), fonts) { null }.single(), "trade_few_names")
    }

    @Test
    fun `draws the story and the post`() {
        val story = TradeLook(note = "Dublin · DM @cardfan", prices = true)
        val pics = TradePicture.render(content(story, 6, 4), fonts, ::picture)
        assertThat(pics).hasSize(1)
        assertThat(pics.single().width to pics.single().height).isEqualTo(1080 to 1920)
        save(pics.single(), "trade_story")

        val post = TradeLook(style = TradeStyle.OCEAN, size = TradeSize.POST, note = "Meet-ups in town on Saturdays")
        val postPics = TradePicture.render(content(post, 5, 4), fonts, ::picture)
        assertThat(postPics.first().height).isEqualTo(1350)
        save(postPics.first(), "trade_post")

        val names = TradePicture.render(content(TradeLook(style = TradeStyle.NIGHT, pictures = false, prices = true), 9, 5), fonts) { null }
        save(names.single(), "trade_names_only")

        val many = TradePicture.render(content(TradeLook(style = TradeStyle.CANDY), 14, 5), fonts, ::picture)
        assertThat(many.size).isAtLeast(2)
        many.forEachIndexed { i, b -> save(b, "trade_many_${i + 1}") }
    }

    private val dark = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText()).default.dark!!

    @Test
    fun `editor shows the preview, both lists and the share button`() {
        val look = TradeLook(note = "Dublin · DM @cardfan")
        val s = sheet(3, 2)
        val preview = TradePicture.render(TradeFaces.of(s, look, "2 Dec 2026", emptyMap(), Locale.UK), fonts, ::picture).first()
        var removed: Long? = null
        var shared = false
        compose.setContent {
            SlablessTheme(dark) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    TradeSheetContent(
                        state = TradeSheetUi(s, look, (0 until 5).map { owned(it) }),
                        preview = preview.asImageBitmap(), pictureCount = 1, sharing = false,
                        onBack = {}, onLook = {}, onQuantity = { _, _ -> }, onRemoveOffer = { removed = it }, onRemoveWant = { _, _ -> },
                        onAddOffers = {}, onFindCard = {}, onShare = { shared = true },
                    )
                }
            }
        }
        compose.onNodeWithContentDescription("Preview of the picture").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/trade_editor.png")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("2 of 3"))
        compose.onNodeWithText("2 of 3").assertIsDisplayed()
        compose.onNodeWithContentDescription("Take Voltwing off the sheet").performClick()
        assertThat(removed).isEqualTo(1L)
        compose.onNodeWithText("Share picture").performClick()
        assertThat(shared).isTrue()
    }
}
