package app.slabless.data.collection

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.db.entity.CardCondition
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BindersTest {

    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val binders = BinderRepository(db, clock)
    private val collection = CollectionRepository(db, clock)
    private val leaf = card("s1-7", name = "Leafling")

    @After fun tearDown() = db.close()

    private suspend fun rows() = collection.observeCollection().first().sortedBy { it.itemId }

    @Test
    fun `names are trimmed, unique ignoring case, and validated`() = runTest {
        val id = binders.create("  Trade binder ", "teal")
        assertThat(binders.all().single().name).isEqualTo("Trade binder")
        assertThat(binders.validate("TRADE BINDER")).isEqualTo(BinderNameProblem.TAKEN)
        assertThat(binders.validate("Trade binder", exceptId = id)).isNull() // renaming to itself
        assertThat(binders.validate("   ")).isEqualTo(BinderNameProblem.BLANK)
        assertThat(binders.validate("x".repeat(41))).isEqualTo(BinderNameProblem.TOO_LONG)
        assertThrows(BinderNameException::class.java) { kotlinx.coroutines.runBlocking { binders.create("trade BINDER", "red") } }
        binders.create("Main", "not-a-colour")
        assertThat(binders.all().last().color).isEqualTo("blue")
    }

    @Test
    fun `reorder and rename`() = runTest {
        val a = binders.create("A", "red"); val b = binders.create("B", "green"); binders.create("C", "blue")
        binders.move(b, -1)
        assertThat(binders.all().map { it.name }).containsExactly("B", "A", "C").inOrder()
        binders.move(b, -1) // already first: no-op
        binders.update(a, "Alpha", "violet")
        assertThat(binders.all().map { it.name to it.color }).contains("Alpha" to "violet")
    }

    @Test
    fun `adding merges only within the same binder`() = runTest {
        val trade = binders.create("Trade", "teal")
        collection.addToCollection(leaf, quantity = 1)
        collection.addToCollection(leaf, quantity = 1, binderId = trade)
        collection.addToCollection(leaf, quantity = 2, binderId = trade)
        val r = rows()
        assertThat(r.map { it.binderName to it.quantity }).containsExactly(null to 1, "Trade" to 3)
        assertThat(r.last().binderColor).isEqualTo("teal")
    }

    @Test
    fun `moving some copies splits the row, moving the rest merges it back`() = runTest {
        val trade = binders.create("Trade", "teal")
        val id = collection.addToCollection(leaf, quantity = 3, condition = CardCondition.EXCELLENT, purchasePriceCents = 100)
        val moved = collection.moveCopies(id, 2, trade)!!
        assertThat(rows().map { Triple(it.itemId, it.binderName, it.quantity) })
            .containsExactly(Triple(id, null, 1), Triple(moved, "Trade", 2))
        val split = db.collectionDao().getById(moved)!!
        assertThat(split.condition).isEqualTo(CardCondition.EXCELLENT)
        assertThat(split.purchasePriceCents).isEqualTo(100)

        assertThat(collection.moveCopies(id, 1, trade)).isEqualTo(moved)
        assertThat(rows().single().quantity).isEqualTo(3)
    }

    @Test
    fun `moving does not merge copies with a different price paid`() = runTest {
        val trade = binders.create("Trade", "teal")
        collection.addToCollection(leaf, quantity = 1, purchasePriceCents = 500, binderId = trade)
        val id = collection.addToCollection(leaf, quantity = 1, purchasePriceCents = 100)
        collection.moveCopies(id, 1, trade)
        assertThat(rows().map { it.binderName to it.purchasePriceCents }).containsExactly("Trade" to 500L, "Trade" to 100L)
    }

    @Test
    fun `bulk move and deleting a binder keeps the cards as Unsorted`() = runTest {
        val trade = binders.create("Trade", "teal")
        val a = collection.addToCollection(leaf, quantity = 2)
        val b = collection.addToCollection(card("s1-8", name = "Other"), quantity = 1)
        collection.moveAll(listOf(a, b), trade)
        assertThat(rows().map { it.binderName }).containsExactly("Trade", "Trade")

        binders.delete(trade)
        assertThat(rows().map { it.binderId to it.quantity }).containsExactly(null to 2, null to 1)
        assertThat(collection.observeSummary().first().cardCount).isEqualTo(3)
    }
}
