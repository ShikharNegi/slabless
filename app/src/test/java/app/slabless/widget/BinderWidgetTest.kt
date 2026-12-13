package app.slabless.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.db.entity.BinderEntity
import app.slabless.data.db.entity.CollectionItemEntity
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class BinderWidgetTest {
    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    @Test
    fun `a batch of 24 that stays the same for half an hour, and one card for the slow intervals`() {
        val ids = (1..100).map { "c$it" }
        val half = BinderWidgetConfig.REFRESH_MS
        val now = 10 * half
        val batch = BinderWidgetConfig.pick(ids, WidgetInterval.MINUTE, now, 1)
        assertThat(batch).hasSize(24)
        assertThat(batch.toSet()).hasSize(24)
        assertThat(BinderWidgetConfig.pick(ids.reversed(), WidgetInterval.MINUTE, now + half - 1, 1)).isEqualTo(batch)
        assertThat(BinderWidgetConfig.pick(ids, WidgetInterval.MINUTE, now + half, 1)).isNotEqualTo(batch)
        assertThat(BinderWidgetConfig.pick(ids, WidgetInterval.MINUTE, now, 2)).isNotEqualTo(batch)
        // daily: one card, the same all day
        val day = WidgetInterval.DAILY.millis
        val today = BinderWidgetConfig.pick(ids, WidgetInterval.DAILY, 5 * day, 1)
        assertThat(today).hasSize(1)
        assertThat(BinderWidgetConfig.pick(ids, WidgetInterval.DAILY, 6 * day - 1, 1)).isEqualTo(today)
        assertThat(BinderWidgetConfig.pick(emptyList(), WidgetInterval.SECONDS_30, now, 1)).isEmpty()
    }

    @Test
    fun `cards in a binder, in Unsorted, or anywhere, each once`() = runTest {
        val db = inMemoryDatabase()
        try {
            listOf("a", "b", "c").forEach { db.cardDao().insertIfAbsent(card(it)) }
            db.cardDao().insertIfAbsent(card("bare").copy(imageSmallUrl = null))
            val trades = db.binderDao().insert(BinderEntity(name = "Trades", color = "red", sortOrder = 0, createdAt = 0))
            val items = db.collectionDao()
            items.insert(CollectionItemEntity(cardId = "a", quantity = 2, dateAdded = 0, binderId = trades))
            items.insert(CollectionItemEntity(cardId = "a", quantity = 1, dateAdded = 0))
            items.insert(CollectionItemEntity(cardId = "b", quantity = 1, dateAdded = 0))
            items.insert(CollectionItemEntity(cardId = "c", quantity = 1, dateAdded = 0, binderId = trades))
            items.insert(CollectionItemEntity(cardId = "bare", quantity = 1, dateAdded = 0)) // no picture: not shown
            assertThat(items.widgetCards(false, trades).map { it.card.id }).containsExactly("a", "c")
            assertThat(items.widgetCards(false, null).map { it.card.id }).containsExactly("a", "b")
            val all = items.widgetCards(true, null)
            assertThat(all.map { it.card.id }).containsExactly("a", "b", "c")
            assertThat(all.first { it.card.id == "a" }.binderId).isEqualTo(trades)
        } finally {
            db.close()
        }
    }

    @Test
    fun `the setup screen picks the binder, how often and prices`() {
        var saved: BinderWidgetConfig? = null
        val sources = listOf(
            WidgetSource("Whole collection", null, 382, true, null),
            WidgetSource("Trades", "red", 48, false, 3),
            WidgetSource("Chase cards", "blue", 21, false, 4),
            WidgetSource("Unsorted", null, 264, false, null),
        )
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    BinderWidgetSetupContent(sources, BinderWidgetConfig(), editing = false) { saved = it }
                }
            }
        }
        compose.onNodeWithText("Trades").performClick()
        compose.onNodeWithText("30 s").performClick()
        compose.onNodeWithText("Show prices").performClick()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/widget_setup_light.png")
        compose.onNodeWithText("Add widget").performScrollTo().assertIsDisplayed().performClick()
        assertThat(saved).isEqualTo(BinderWidgetConfig(binderId = 3, interval = WidgetInterval.SECONDS_30, showPrices = true))
    }
}
