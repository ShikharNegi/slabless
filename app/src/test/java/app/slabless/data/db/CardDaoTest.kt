package app.slabless.data.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.db.entity.PriceSource
import app.slabless.data.db.entity.details
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CardDaoTest {

    private val db = inMemoryDatabase()
    private val dao = db.cardDao()

    @After fun tearDown() = db.close()

    @Test
    fun `insertIfAbsent does not overwrite an existing card`() = runTest {
        assertThat(dao.insertIfAbsent(card())).isNotEqualTo(-1L)
        dao.updateLatestPrice("sv03.5-025", 1250, "EUR", PriceSource.CARDMARKET, 1L)
        assertThat(dao.insertIfAbsent(card(name = "Changed"))).isEqualTo(-1L)
        val stored = dao.getById("sv03.5-025")!!
        assertThat(stored.name).isEqualTo("Sample Card")
        assertThat(stored.latestPriceCents).isEqualTo(1250)
    }

    @Test
    fun `updateDetails keeps price columns`() = runTest {
        dao.insertIfAbsent(card())
        dao.updateLatestPrice("sv03.5-025", 999, "EUR", PriceSource.CARDMARKET, 42L)
        dao.updateDetails(card(name = "Renamed").details())
        val stored = dao.getById("sv03.5-025")!!
        assertThat(stored.name).isEqualTo("Renamed")
        assertThat(stored.latestPriceCents).isEqualTo(999)
        assertThat(stored.latestPriceSource).isEqualTo(PriceSource.CARDMARKET)
        assertThat(stored.priceUpdatedAt).isEqualTo(42L)
    }

    @Test
    fun `missing card returns null`() = runTest {
        assertThat(dao.getById("nope")).isNull()
    }
}
