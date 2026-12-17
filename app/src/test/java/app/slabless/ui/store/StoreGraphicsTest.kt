package app.slabless.ui.store

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.R
import androidx.test.core.app.ApplicationProvider
import app.slabless.data.db.entity.SetCardEntity
import app.slabless.data.db.entity.SetEntity
import app.slabless.data.db.entity.TradeWantEntity
import app.slabless.data.sets.SetProgress
import app.slabless.data.sets.SetProgressRepository
import app.slabless.data.trade.TradeLook
import app.slabless.data.trade.TradeOffer
import app.slabless.data.trade.TradeSheet
import app.slabless.ui.sets.SetPageContent
import app.slabless.ui.trade.TradeFaces
import app.slabless.ui.trade.TradePicture
import app.slabless.ui.trade.TradeSharer
import kotlinx.coroutines.Dispatchers
import app.slabless.data.collection.CardPageData
import app.slabless.data.collection.CollectionGrouping
import app.slabless.data.collection.CollectionSort
import app.slabless.data.collection.OwnedCard
import app.slabless.data.db.dao.PreGradeWithCard
import app.slabless.data.db.entity.BinderEntity
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardEntity
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.data.db.entity.PriceSource
import app.slabless.data.grading.SideImage
import app.slabless.data.grading.StoredCloseUps
import app.slabless.data.grading.StoredSurface
import app.slabless.data.grading.StoredSurfaceSide
import app.slabless.data.grading.estimateOf
import app.slabless.data.prices.PricePoint
import app.slabless.data.prices.PriceRefreshRepository
import app.slabless.grading.CardCorner
import app.slabless.grading.CardFace
import app.slabless.grading.CardGeometry
import app.slabless.grading.Centering
import app.slabless.grading.Coverage
import app.slabless.grading.FlawMap
import app.slabless.grading.FlawMark
import app.slabless.grading.MarkKind
import app.slabless.grading.TiltProgress
import app.slabless.theme.InterFamily
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import app.slabless.theme.Appearance
import app.slabless.ui.cardpage.CardPageContent
import app.slabless.ui.cardpage.CardPageViewModel
import app.slabless.ui.collection.BinderChip
import app.slabless.ui.collection.BinderFilter
import app.slabless.ui.collection.CollectionContent
import app.slabless.ui.collection.CollectionUiState
import app.slabless.ui.grades.CardSide
import app.slabless.ui.grades.MAX_RECORD_MS
import app.slabless.ui.grades.PreGradeFlowContent
import app.slabless.ui.grades.PreGradeFlowState
import app.slabless.ui.grades.PreGradeResultContent
import app.slabless.ui.grades.PreGradeResultUi
import app.slabless.ui.grades.PreGradeTopBar
import app.slabless.ui.grades.RecordingProgress
import app.slabless.ui.grades.SideUi
import app.slabless.ui.home.HomeContent
import app.slabless.ui.home.HomeUiState
import app.slabless.ui.home.PreGradeUi
import app.slabless.ui.home.RecentCardUi
import app.slabless.ui.home.SummaryUi
import app.slabless.ui.navigation.FloatingBar
import app.slabless.ui.navigation.FloatingNavBar
import app.slabless.ui.components.LocalBottomBarSpace
import app.slabless.ui.navigation.TopLevelDestination
import app.slabless.ui.settings.SettingsContent
import app.slabless.ui.settings.SettingsUiState
import app.slabless.ui.settings.ThemeOption
import coil3.annotation.ExperimentalCoilApi
import coil3.asImage
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Play Store graphics (mockup approved Dec 2026): eight 1080×1920 screenshots (7 and 8, set progress and the trade
 * picture, added after those features) of the real screens in frames with
 * captions, the 1024×500 feature graphic and the 512×512 icon. The screens are the app's own composables in the
 * Classic dark theme, with a made-up collection: invented card names and [AbstractCards] pictures, no artwork.
 * Only runs with `-Pscreenshots`; the PNGs land in `build/outputs/roborazzi/store/` and are copied to
 * `docs/play-store/graphics/` by hand when they change.
 *
 * Sizes are in real pixels: the frame is drawn at xxhdpi (3 px per dp) on a 1080×1920 screen, and each app screen
 * inside it is laid out at 412×891 dp with its own density, so it's sharp at the size the frame shows it.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-xxhdpi")
@OptIn(ExperimentalCoilApi::class, ExperimentalMaterial3Api::class)
class StoreGraphicsTest {

    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())
    private val dark = catalog.default.dark!!
    private val out = "build/outputs/roborazzi/store"

    @Before fun onlyWhenRecording() {
        assumeTrue("store graphics only with -Pscreenshots", System.getProperty("roborazzi.test.record") == "true")
        Locale.setDefault(Locale.UK)
    }

    // ---- sizes in real pixels (the test screen is 3 px per dp) ----

    private val Int.px: Dp get() = (this / 3f).dp
    private val Int.pxSp: TextUnit get() = (this / 3f).sp

    private val navyTop = Color(0xFF1B5488)
    private val navyMid = Color(0xFF0F3358)
    private val navyEnd = Color(0xFF0C2440)
    private val paleBlue = Color(0xFFD6E6F5)
    private val brandBlue = Color(0xFF2B8FD6)
    private val brandOrange = Color(0xFFF28A2E)

    private val ground = Brush.radialGradient(
        0f to navyTop, 0.45f to navyMid, 1f to navyEnd,
        center = Offset(0.8f * 1080, 0f), radius = 1700f,
    )

    // ---- the made-up collection ----

    private fun pic(seed: Int) = "store://card/$seed"

    @Composable
    private fun FakePictures(content: @Composable () -> Unit) {
        // Coil shows the preview handler's picture straight away when in inspection mode
        val handler = AsyncImagePreviewHandler { request ->
            // saved side pictures (a File) are stood in for by the framed picture drawn for them
            sidePictures[request.data.toString()]?.let { return@AsyncImagePreviewHandler it.asImage() }
            val seed = request.data.toString().substringAfter("store://card/").substringBefore('/').toIntOrNull() ?: 0
            AbstractCards.card(seed).asImage()
        }
        CompositionLocalProvider(LocalInspectionMode provides true, LocalAsyncImagePreviewHandler provides handler) { content() }
    }

    /** Pictures for files the screens load (the pre-grade's side picture), by path. */
    private val sidePictures = mutableMapOf<String, android.graphics.Bitmap>()

    private val now = LocalDate.of(2026, 12, 2).atTime(9, 41).atZone(ZoneId.of("Europe/Dublin")).toInstant().toEpochMilli()
    private val today = LocalDate.of(2026, 12, 2).toEpochDay()

    private val binders = listOf(
        BinderEntity(id = 1, name = "Main binder", color = "blue", sortOrder = 0, createdAt = 0),
        BinderEntity(id = 2, name = "Trades", color = "teal", sortOrder = 1, createdAt = 0),
        BinderEntity(id = 3, name = "Favourites", color = "pink", sortOrder = 2, createdAt = 0),
    )

    private fun owned(
        id: Long, name: String, setName: String, code: String, number: String, cents: Long?, quantity: Int = 1,
        variant: String? = "Holo", binder: Long? = 1, condition: CardCondition = CardCondition.NEAR_MINT, seed: Int = id.toInt(),
    ) = OwnedCard(
        itemId = id, cardId = "c$id", name = name, setName = setName, setCode = code, displayNumber = number,
        imageUrl = pic(seed), variantId = "v", variantLabel = variant, binderId = binder,
        binderName = binders.firstOrNull { it.id == binder }?.name, binderColor = binders.firstOrNull { it.id == binder }?.color,
        quantity = quantity, condition = condition, purchasePriceCents = null, latestPriceCents = cents,
        latestPriceCurrency = cents?.let { "EUR" }, dateAdded = now - id * 86_400_000L,
    )

    private val collection = listOf(
        owned(0, "Cinderhorn", "Ember Crown", "EMC", "125/197", 4_850),
        owned(1, "Tidewhisker", "Tidal Echoes", "TDE", "031/165", 1_290, quantity = 2, variant = "Reverse holo"),
        owned(2, "Mossling", "Verdant Path", "VDP", "007/098", 240, variant = "Normal", binder = 2),
        owned(3, "Duskclaw", "Night Lantern", "NLT", "201/198", 12_400, binder = 3),
        owned(4, "Sunpetal", "Ember Crown", "EMC", "044/197", 650, variant = "Reverse holo"),
        owned(5, "Glimmerfin", "Tidal Echoes", "TDE", "088/165", 3_175, binder = 3),
        owned(6, "Quillfox", "Verdant Path", "VDP", "061/098", 180, quantity = 3, variant = "Normal", binder = 2),
        owned(7, "Frostmane", "Night Lantern", "NLT", "112/198", 2_260),
        owned(8, "Voltwing", "Ember Crown", "EMC", "089/197", 975, variant = "Reverse holo", binder = 2),
        owned(9, "Pebblepup", "Tidal Echoes", "TDE", "012/165", 95, quantity = 4, variant = "Normal"),
        owned(10, "Brambleboar", "Verdant Path", "VDP", "070/098", 1_540),
        owned(11, "Stormcrest", "Night Lantern", "NLT", "150/198", 6_980, binder = 3, seed = 6),
        // the bulk of it: commons and uncommons, below the screen's end in value order
        owned(12, "Sproutkin", "Verdant Path", "VDP", "023/098", 12, quantity = 48, variant = "Normal", binder = null),
        owned(13, "Driftling", "Tidal Echoes", "TDE", "054/165", 15, quantity = 41, variant = "Normal", binder = null),
        owned(14, "Emberkit", "Ember Crown", "EMC", "102/197", 18, quantity = 37, variant = "Normal"),
        owned(15, "Shadewing", "Night Lantern", "NLT", "077/198", 22, quantity = 42, variant = "Normal", binder = 2),
    )

    // ---- frames ----

    @Composable
    private fun StatusBar(color: Color, light: Boolean) {
        val ink = if (light) Color.White else Color(0xFF1A1C20)
        Row(
            Modifier.fillMaxWidth().height(30.dp).background(color).padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("9:41", color = ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Canvas(Modifier.size(width = 44.dp, height = 12.dp)) {
                val u = size.height / 12f
                // signal bars
                for (i in 0..3) {
                    val h = (4 + i * 2.5f) * u
                    drawRoundRect(ink, Offset(i * 4.2f * u, size.height - h), Size(2.8f * u, h), CornerRadius(1f * u))
                }
                // battery
                val x = 22 * u
                drawRoundRect(ink, Offset(x, 1 * u), Size(19 * u, 10 * u), CornerRadius(2.5f * u), style = Stroke(1.2f * u))
                drawRoundRect(ink, Offset(x + 2 * u, 3 * u), Size(12 * u, 6 * u), CornerRadius(1.2f * u))
                drawRoundRect(ink, Offset(x + 19.8f * u, 4 * u), Size(1.6f * u, 4 * u), CornerRadius(0.8f * u))
            }
        }
    }

    @Composable
    private fun GestureBar(color: Color, light: Boolean) {
        Box(Modifier.fillMaxWidth().height(20.dp).background(color), contentAlignment = Alignment.Center) {
            Box(Modifier.size(width = 108.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(if (light) Color(0xCCFFFFFF) else Color(0x99000000)))
        }
    }

    /** One app screen at 412×891 dp: status bar, [content], an optional bottom bar, the gesture handle. */
    @Composable
    private fun PhoneScreen(tab: TopLevelDestination?, statusColor: Color? = null, content: @Composable () -> Unit) {
        val colors = SlablessTheme.colors
        Column(Modifier.fillMaxSize().background(colors.background)) {
            StatusBar(statusColor ?: colors.background, light = true)
            // the floating bar over the screen, which runs on under it (as in the app)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                androidx.compose.runtime.CompositionLocalProvider(LocalBottomBarSpace provides if (tab != null) FloatingBar.space(0.dp) else 0.dp) { content() }
                if (tab != null) {
                    FloatingNavBar(
                        isSelected = { it == tab }, onSelect = {}, hazeState = null,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(start = FloatingBar.SideMargin, end = FloatingBar.SideMargin, bottom = FloatingBar.BottomMargin),
                    )
                }
            }
            GestureBar(statusColor ?: colors.background, light = true)
        }
    }

    /** A store screenshot: caption, subtitle, and [screen] in a phone frame, 1080×1920 px. */
    @Composable
    private fun StoreFrame(title: String, subtitle: String, screen: @Composable () -> Unit) {
        Column(
            Modifier.testTag("shot").size(1080.px, 1920.px).background(navyEnd).background(ground).padding(top = 128.px),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.height(290.px).padding(horizontal = 80.px),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(22.px),
            ) {
                Text(
                    title, color = Color.White, textAlign = TextAlign.Center,
                    style = TextStyle(fontSize = 68.pxSp, lineHeight = 75.pxSp, fontWeight = FontWeight.SemiBold, fontFamily = InterFamily),
                )
                Text(
                    subtitle, color = paleBlue, textAlign = TextAlign.Center,
                    // a little wider than the title, so "…never an official grade" keeps its last word
                    modifier = Modifier.requiredWidth(980.px),
                    style = TextStyle(fontSize = 36.pxSp, lineHeight = 47.pxSp, fontFamily = InterFamily),
                )
            }
            Spacer(Modifier.height(40.px))
            Box(
                Modifier
                    .shadow(60.px, RoundedCornerShape(64.px), ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(RoundedCornerShape(64.px))
                    .background(Color(0xFF05121F))
                    .border(2.px, Color(0x14FFFFFF), RoundedCornerShape(64.px))
                    .padding(14.px),
            ) {
                Box(Modifier.size(661.px, 1430.px).clip(RoundedCornerShape(50.px)).background(Color(0xFF0E0F11))) {
                    // the app screen at its own density: 412 dp across the 661 px of the frame
                    CompositionLocalProvider(LocalDensity provides Density(661f / 412f, 1f)) {
                        SlablessTheme(dark) { FakePictures(screen) }
                    }
                }
            }
        }
    }

    private fun shot(name: String, title: String, subtitle: String, screen: @Composable () -> Unit) {
        compose.setContent { SlablessTheme(dark) { StoreFrame(title, subtitle, screen) } }
        compose.waitForIdle()
        compose.onNodeWithTag("shot").captureRoboImage("$out/$name.png")
    }

    // ---- the screenshots ----

    @Test
    fun `1 home`() = shot("screenshot-1-home", "See what your collection is worth", "Cardmarket and TCGplayer prices, updated daily") {
        PhoneScreen(TopLevelDestination.HOME) {
            HomeContent(
                HomeUiState(
                    SummaryUi(
                        collection.sumOf { (it.latestPriceCents ?: 0) * it.quantity }, "EUR", 1_835,
                        collection.sumOf { it.quantity }, collection.map { it.setName }.distinct().size, pricesUpdatedAt = now - 3 * 3_600_000L,
                        valueLine = valueLine(collection.sumOf { (it.latestPriceCents ?: 0) * it.quantity }),
                    ),
                    listOf(
                        RecentCardUi("c3", "Duskclaw", "NLT", "201/198", pic(3), 12_400, "EUR", "c3"),
                        RecentCardUi("c0", "Cinderhorn", "EMC", "125/197", pic(0), 4_850, "EUR", "c0"),
                        RecentCardUi("c5", "Glimmerfin", "TDE", "088/165", pic(5), 3_175, "EUR", "c5"),
                    ),
                    PreGradeUi(1, "8–9", 0.9f, "Estimated range", "58/42 L/R · 52/48 T/B", flaggedIssue = "Front top left corner: light whitening"),
                ),
            )
        }
    }

    @Test
    fun `2 collection`() = shot("screenshot-2-collection", "Every card, sorted into binders", "Card pictures, a page per set, sorted by value") {
        fun chip(filter: BinderFilter, label: String, color: String?, cards: List<OwnedCard>) =
            BinderChip(filter, label, color, cards.sumOf { it.quantity }, cards.sumOf { (it.latestPriceCents ?: 0) * it.quantity })
        val chips = listOf(chip(BinderFilter.All, "All", null, collection)) +
            binders.map { b -> chip(BinderFilter.Binder(b.id), b.name, b.color, collection.filter { it.binderId == b.id }) } +
            chip(BinderFilter.Unsorted, "Unsorted", null, collection.filter { it.binderId == null })
        PhoneScreen(TopLevelDestination.COLLECTION) {
            CollectionContent(
                CollectionUiState(
                    CollectionGrouping.group(collection, CollectionSort.VALUE), emptyList(), sort = CollectionSort.VALUE,
                    pricesUpdatedAt = now - 3 * 3_600_000L, chips = chips, binders = binders, tradeCount = 7,
                ),
                onScan = {}, onSearch = {}, onOpenPending = {}, onOpenCard = {}, onSort = {}, onRetry = {}, onDiscard = {},
            )
        }
    }

    @Test
    fun `3 card page`() = shot("screenshot-3-card-page", "Follow each card's price", "30- and 90-day charts for every version you own") {
        val card = CardEntity(
            id = "c0", name = "Cinderhorn", setId = "emc", setName = "Ember Crown", setCode = "EMC", number = "125",
            setPrintedTotal = 197, rarity = "Rare", imageSmallUrl = pic(0), imageLargeUrl = pic(0),
            latestPriceCents = 4_850, latestPriceCurrency = "EUR", latestPriceSource = PriceSource.CARDMARKET, priceUpdatedAt = now,
        )
        val variants = listOf(
            CardVariantEntity("c0", "h", "holo", "Holo", 0, 4_850, 5_499, cardmarketAvg7Cents = 4_720, cardmarketAvg30Cents = 4_410),
            CardVariantEntity("c0", "r", "reverse", "Reverse holo", 1, 3_690, 3_950, cardmarketAvg7Cents = 3_610, cardmarketAvg30Cents = 3_480),
        )
        val copies = listOf(
            CollectionItemEntity(id = 1, cardId = "c0", variantId = "h", quantity = 1, purchasePriceCents = 3_500, dateAdded = 0, binderId = 1),
            CollectionItemEntity(id = 2, cardId = "c0", variantId = "r", quantity = 2, dateAdded = 0, binderId = 2),
        )
        fun wave(base: Long, swing: Double, rise: Double) = (0..89 step 2).map { d ->
            val day = today - 89 + d
            PricePoint(day, (base * (1 + rise * d / 89.0 + swing * kotlin.math.sin(d / 7.0) + swing * 0.6 * kotlin.math.sin(d / 2.3 + 1))).toLong())
        }
        val data = CardPageData(card, variants, copies, mapOf("h" to wave(4_100, 0.07, 0.12), "r" to wave(3_350, 0.06, 0.08)), binders)
        val rows = CardPageViewModel.buildRows(data)
        PhoneScreen(null) {
            Column {
                CardTopBar("Card")
                CardPageContent(
                    data = data, rows = rows, fetch = PriceRefreshRepository.CardFetch.FRESH,
                    onPlus = {}, onMinus = {}, onSave = { _, _, _, _, _, _ -> }, onRemove = {}, onMove = { _, _, _ -> }, now = now,
                )
            }
        }
    }

    @Test
    fun `4 pre-grade camera`() = shot("screenshot-4-pre-grade", "Pre-grade with a short tilt video", "Centering, corners, edges and surface") {
        val cardBitmap = AbstractCards.card(3).asImageBitmap()
        PhoneScreen(null) {
          Column {
            PreGradeTopBar(cameraShown = true, recording = false, torch = true, onTorch = {}, onHowTo = {}, onClose = {})
            PreGradeFlowContent(
                state = PreGradeFlowState.Ready(CardSide.FRONT), hasCamera = true,
                progress = RecordingProgress(live = true, coverage = Coverage.EMPTY, msLeft = MAX_RECORD_MS, tilt = TiltProgress(emptySet())),
                onRequestCamera = {}, onStart = {}, onStop = {}, onRecordBack = {}, onSkipBack = {}, onRetry = {},
                detailed = true, onPhotos = {},
                camera = {
                    // the camera's picture: a card lying on a dark mat
                    BoxWithConstraints(
                        Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF4A5566), Color(0xFF262C36)), radius = 1400f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        // a little smaller than the outline (68% of the height or 80% of the width), as when lined up by hand
                        val h = minOf(maxHeight * 0.68f, maxWidth * 0.8f * 88f / 63f) * 0.93f
                        Image(
                            cardBitmap, contentDescription = null, contentScale = ContentScale.Fit,
                            modifier = Modifier.offset(x = 2.dp, y = 3.dp).size(width = h * 63f / 88f, height = h).rotate(-1.5f)
                                .shadow(10.dp, RoundedCornerShape(10.dp)),
                        )
                    }
                },
            )
          }
        }
    }

    @Test
    fun `5 pre-grade result`() = shot("screenshot-5-result", "An estimated grade, with the reasons", "An estimate to help you decide, never an official grade") {
        // the close-ups found a little whitening on the front's top-left corner, nothing elsewhere
        val whitening = FlawMark(MarkKind.PERSISTENT, 0.2, 0.3, 1.6, 1.3, 1.6, contrast = 30.0)
        val closeUps = StoredCloseUps.of(
            CardFace.entries.flatMap { f -> CardCorner.entries.map { f to it } }.associateWith { (f, c) ->
                FlawMap(if (f == CardFace.FRONT && c == CardCorner.TOP_LEFT) listOf(whitening) else emptyList(), 0.0)
            },
        ).encode()
        // the surface check ran on both sides and found nothing
        val nothing = StoredSurfaceSide(64, StoredSurfaceSide.packBits(BooleanArray(63 * 88)))
        // front 58/42 left/right, 52/48 top/bottom; back nearly even
        val entity = PreGradeEntity(
            id = 1, imageKey = "store", createdAt = now - 2 * 86_400_000L, cardId = "c3",
            frontLeft = 348, frontRight = 252, frontTop = 312, frontBottom = 288,
            backLeft = 300, backRight = 290, backTop = 305, backBottom = 295, hasBack = true, closeUps = closeUps,
            surface = StoredSurface(front = nothing, back = nothing).encode(),
        )
        val card = CardEntity(
            id = "c3", name = "Duskclaw", setId = "nlt", setName = "Night Lantern", setCode = "NLT", number = "201",
            setPrintedTotal = 198, rarity = "Rare", imageSmallUrl = pic(3), imageLargeUrl = pic(3),
        )
        val margin = CardGeometry.MARGIN_PX
        // a light table, so the card's dark border stands out from it
        val framed = AbstractCards.framed(3, AbstractCards.Insets(left = 35, right = 25, top = 31, bottom = 29), margin, mat = 0xFF8A93A0.toInt())
        sidePictures[File("front-m80.jpg").toString()] = framed
        val front = framed.asImageBitmap()
        val ui = PreGradeResultUi(
            PreGradeWithCard(entity, card),
            SideUi(SideImage(File("front-m80.jpg"), margin), Centering(3.48, 2.52, 3.12, 2.88, 1.0), front),
            SideUi(null, Centering(3.0, 2.9, 3.05, 2.95, 1.0)),
            estimate = estimateOf(entity),
        )
        PhoneScreen(null) {
            Column {
                CardTopBar("Pre-grade", result = true)
                PreGradeResultContent(ui)
            }
        }
    }

    @Test
    fun `6 settings`() = shot("screenshot-6-settings", "Free. No account. On your phone.", "15 themes, and backups you keep") {
        PhoneScreen(TopLevelDestination.SETTINGS) {
            SettingsContent(
                SettingsUiState(catalog.themes.map { ThemeOption(it, unlocked = true) }, selectedThemeId = "classic", appearance = Appearance.DARK),
                onSelectTheme = {}, onAppearance = {},
            )
        }
    }

    @Test
    fun `7 set progress`() = shot("screenshot-7-sets", "See how close each set is", "Every card by number: what you have, what's missing") {
        val total = 98
        val names = listOf(
            "Sproutkin", "Mossling", "Quillfox", "Brambleboar", "Fernlet", "Thornback", "Leafwhisk", "Barkbeak", "Petalpaw",
            "Rootmole", "Vinecoil", "Seedling", "Cloverkit", "Hollowowl", "Burrowbun", "Glademoth",
        )
        val list = (1..total).map { n ->
            SetCardEntity("vdp-$n", "vdp", "%03d".format(n), names[(n - 1) % names.size], pic(20 + n), n)
        }
        // you own 61 different numbers, most of the first rows
        val mine = (1..total).filter { n -> n % 5 != 3 && n % 7 != 4 }.take(61).map { n ->
            owned(100L + n, names[(n - 1) % names.size], "Verdant Path", "VDP", "%03d/098".format(n), 40, seed = 20 + n,
                quantity = if (n % 9 == 0) 2 else 1, variant = "Normal")
                .copy(cardId = "vdp-$n", setId = "vdp", number = "%03d".format(n), setPrintedTotal = total)
        }
        val page = SetProgress.page(
            "vdp", SetEntity("vdp", "Verdant Path", total, 104, 0, serieName = "Series 9", abbreviation = "VDP", releaseDate = "2026-03-14"),
            list, mine,
        )
        PhoneScreen(null) { SetPageContent(page, SetProgressRepository.ListLoad.FRESH, onBack = {}, onOpenCard = {}) }
    }

    @Test
    fun `8 trade picture`() = shot("screenshot-8-trade", "Share what you trade", "Cards for trade and cards you want, in one picture") {
        val offers = listOf(collection[3], collection[11], collection[0], collection[5], collection[7], collection[1])
        val wants = listOf(
            TradeWantEntity("w1", name = "Emberkit", setCode = "EMC", number = "210/197", picture = pic(31), addedAt = 1),
            TradeWantEntity("w2", name = "Shadewing", setCode = "NLT", number = "199/198", picture = pic(32), addedAt = 2, variantLabel = "Holo"),
            TradeWantEntity("w3", name = "Glademoth", setCode = "VDP", number = "092/098", picture = pic(33), addedAt = 3),
            TradeWantEntity("w4", name = "Frostpaw", setCode = "TDE", number = "160/165", picture = pic(34), addedAt = 4),
        )
        val sheet = TradeSheet(offers.map { TradeOffer(it, 1) }, wants)
        val look = TradeLook(title = "My trades", note = "Meet-ups on Saturdays · DM me")
        val fonts = TradeSharer(ApplicationProvider.getApplicationContext(), Dispatchers.Unconfined).fonts
        val picture = TradePicture.render(TradeFaces.of(sheet, look, "2 Dec 2026", emptyMap(), Locale.UK), fonts) { address ->
            AbstractCards.card(address.substringAfter("store://card/").toIntOrNull() ?: 0)
        }.first().asImageBitmap()
        // the picture as it shows in a chat or a story, edge to edge on black
        PhoneScreen(null, statusColor = Color.Black) {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                Image(picture, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
        }
    }

    /** A gently rising 30-day value line ending at [end]. */
    private fun valueLine(end: Long): List<Long> = (0..29).map { d ->
        (end * (0.9 + 0.1 * d / 29.0 + 0.015 * kotlin.math.sin(d / 2.5))).toLong()
    }

    @Composable
    private fun CardTopBar(title: String, result: Boolean = false) {
        val colors = SlablessTheme.colors
        TopAppBar(
            windowInsets = WindowInsets(0),
            title = { Text(title) },
            navigationIcon = { IconButton(onClick = {}) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) } },
            actions = {
                if (result) {
                    IconButton(onClick = {}) { Icon(Icons.Filled.Share, contentDescription = null) }
                    IconButton(onClick = {}) { Icon(Icons.Filled.Delete, contentDescription = null) }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = colors.background, titleContentColor = colors.text,
                navigationIconContentColor = colors.text, actionIconContentColor = colors.text,
            ),
        )
    }

    // ---- feature graphic and icon ----

    /** The "Open slab" mark in the home-screen icon's colours, on its 64-unit grid. */
    @Composable
    private fun Mark(size: Dp) {
        Canvas(Modifier.size(size)) {
            val u = this.size.width / 64f
            val line = Stroke(3.5f * u)
            drawPath(
                Path().apply { addRoundRect(RoundRect(10 * u, 4 * u, 46 * u, 16 * u, CornerRadius(6 * u), CornerRadius(6 * u), CornerRadius.Zero, CornerRadius.Zero)) },
                brandOrange,
            )
            drawRoundRect(Color.White, Offset(10 * u, 4 * u), Size(36 * u, 56 * u), CornerRadius(6 * u), style = line)
            rotate(14f, pivot = Offset(37 * u, 40 * u)) {
                drawRoundRect(brandBlue, Offset(24 * u, 22 * u), Size(26 * u, 36 * u), CornerRadius(4 * u))
                drawRoundRect(Color.White, Offset(24 * u, 22 * u), Size(26 * u, 36 * u), CornerRadius(4 * u), style = line)
            }
        }
    }

    @Test
    fun `feature graphic`() {
        compose.setContent {
            SlablessTheme(dark) {
                val font = InterFamily
                Box(Modifier.testTag("feature").size(1024.px, 500.px).background(navyEnd).background(
                    Brush.radialGradient(0f to navyTop, 0.45f to navyMid, 1f to navyEnd, center = Offset(0.8f * 1024, 0f), radius = 1000f),
                )) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawCircle(Color(0x0FFFFFFF), radius = 260f, center = Offset(1024f + 120 - 260, -160f + 260), style = Stroke(2f))
                        drawCircle(Color(0x0DFFFFFF), radius = 180f, center = Offset(1024f + 40 - 180, -80f + 180), style = Stroke(2f))
                    }
                    Row(
                        Modifier.fillMaxSize().padding(start = 88.px, end = 32.px),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(52.px),
                    ) {
                        Box(
                            Modifier.shadow(30.px, RoundedCornerShape(56.px)).size(240.px).clip(RoundedCornerShape(56.px)).background(brandBlue),
                            contentAlignment = Alignment.Center,
                        ) { Mark(168.px) }
                        Column(verticalArrangement = Arrangement.spacedBy(14.px)) {
                            Text("Slabless", color = Color.White, style = TextStyle(fontSize = 76.pxSp, lineHeight = 76.pxSp, fontWeight = FontWeight.SemiBold, fontFamily = font))
                            Text("Scan. Track. Pre-grade.", color = Color.White, style = TextStyle(fontSize = 40.pxSp, lineHeight = 46.pxSp, fontWeight = FontWeight.Medium, fontFamily = font))
                            Row(Modifier.padding(top = 10.px), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(28.px, 6.px).clip(RoundedCornerShape(3.px)).background(brandOrange))
                                Spacer(Modifier.width(12.px))
                                Text("Free · No account · Everything on your phone", color = paleBlue, maxLines = 1, softWrap = false, style = TextStyle(fontSize = 24.pxSp, lineHeight = 30.pxSp, fontFamily = font))
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("feature").captureRoboImage("$out/feature-graphic.png")
    }

    /** The home-screen icon's layers at 512 px: what a launcher shows (the middle 72 of the 108-unit canvas), full square. */
    @Test
    fun `icon`() {
        compose.setContent {
            Box(Modifier.testTag("icon").size(512.px).clip(RoundedCornerShape(0)).background(brandBlue), contentAlignment = Alignment.Center) {
                Image(
                    painterResource(R.drawable.ic_launcher_foreground), contentDescription = null,
                    modifier = Modifier.requiredSize((512 * 108 / 72).px),
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("icon").captureRoboImage("$out/icon-512.png")
    }
}
