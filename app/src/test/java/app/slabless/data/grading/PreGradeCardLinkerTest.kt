package app.slabless.data.grading

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.backup.BackupRepository
import app.slabless.data.cards.CardLookup
import app.slabless.data.cards.CardMatch
import app.slabless.data.cards.LookupResult
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardLinkStatus
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.scan.CollectorNumber
import app.slabless.scan.ScanReading
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PreGradeCardLinkerTest {

    private val db = inMemoryDatabase()
    private val clock = MutableClock()

    private val leafling = CardMatch(
        card("s1-7", name = "Leafling", setId = "s1", number = "7", total = 100), 20, null,
        variants = listOf(CardVariantEntity("s1-7", "holo", type = "holo", label = "Holo", sortOrder = 0, cardmarketEurCents = 20)),
    )
    private val pebblet = CardMatch(card("s2-7", name = "Pebblet", setId = "s2", number = "7", total = 100), 5, null)
    private val sparkfin = CardMatch(card("s3-7", name = "Sparkfin", setId = "s3", number = "7", total = 100), 9, null)
    private val known = listOf(leafling, pebblet, sparkfin).associateBy { it.card.id }

    /** What looking up each reading returns (default: not found). */
    private val results = mutableMapOf<String, LookupResult>()
    private val lookup = object : CardLookup {
        override suspend fun lookup(reading: ScanReading) = results[reading.collectorNumber.toString()] ?: LookupResult.NotFound
        override suspend fun cachedMatches(ids: List<String>) = ids.mapNotNull { known[it] }
    }
    private var scheduled = 0
    private val collection = CollectionRepository(db, clock)
    private val linker = PreGradeCardLinker(db, lookup, collection, { scheduled++ })
    private val dao = db.preGradeDao()

    @After fun tearDown() = db.close()

    private suspend fun cacheCards() = known.values.forEach {
        db.cardDao().insertIfAbsent(it.card)
        db.cardVariantDao().upsertAll(it.variants)
    }

    private suspend fun newPreGrade(): Long =
        dao.insert(PreGradeEntity(imageKey = "k${clock.millis()}", createdAt = clock.millis(), frontLeft = 200, frontRight = 200, frontTop = 200, frontBottom = 200))

    private val read7 = ScanReading(CollectorNumber("7", "100"), null)

    @Test
    fun `one card fits the number read, linked straight away once online`() = runTest {
        cacheCards()
        val id = newPreGrade()
        linker.attachReading(id, ScanReading(CollectorNumber("7", "100"), "Leafling"))
        assertThat(dao.getById(id)!!.linkStatus).isEqualTo(CardLinkStatus.WAITING)
        assertThat(scheduled).isEqualTo(1)

        // offline: kept waiting, tried again later
        results["7/100"] = LookupResult.Offline
        assertThat(linker.resolveAll()).isEqualTo(PreGradeCardLinker.Outcome.RETRY_LATER)
        assertThat(dao.getById(id)!!.linkStatus).isEqualTo(CardLinkStatus.WAITING)

        results["7/100"] = LookupResult.Found(listOf(leafling))
        assertThat(linker.resolveAll()).isEqualTo(PreGradeCardLinker.Outcome.DONE)
        val row = dao.getById(id)!!
        assertThat(row.cardId).isEqualTo("s1-7")
        assertThat(row.linkStatus).isEqualTo(CardLinkStatus.FOUND)
        assertThat(row.collectionItemId).isNull() // not owned: nothing added
        assertThat(db.collectionDao().ownedCopies("s1-7")).isEqualTo(0)
    }

    @Test
    fun `several cards fit, the user picks, the owned one first`() = runTest {
        cacheCards()
        collection.addMatch(pebblet, 1, CardCondition.NEAR_MINT, null)
        val id = newPreGrade()
        linker.attachReading(id, read7)
        results["7/100"] = LookupResult.Found(listOf(leafling, pebblet, sparkfin))
        linker.resolveAll()
        val row = dao.getById(id)!!
        assertThat(row.linkStatus).isEqualTo(CardLinkStatus.PICK)
        assertThat(row.cardId).isNull()
        assertThat(linker.candidates(id).map { it.card.id }).containsExactly("s2-7", "s1-7", "s3-7").inOrder()

        linker.link(id, "s3-7")
        assertThat(dao.getById(id)!!.let { it.cardId to it.linkStatus }).isEqualTo("s3-7" to CardLinkStatus.CHOSEN)
    }

    @Test
    fun `a misread total still links the one card with the name and number read`() = runTest {
        // name-only results (the total matched no set): reprints of the name, one with the number read
        val voltA = CardMatch(card("o1-13", name = "Voltfang", setId = "o1", number = "13", total = 30), 1, null)
        val voltB = CardMatch(card("n5-089", name = "Voltfang", setId = "n5", number = "089", total = 84), 2, null)
        val voltC = CardMatch(card("o2-22", name = "Voltfang", setId = "o2", number = "22", total = 99), 3, null)
        listOf(voltA, voltB, voltC).forEach { db.cardDao().insertIfAbsent(it.card) }
        val id = newPreGrade()
        linker.attachReading(id, ScanReading(CollectorNumber("89", "080"), "Voltfang"))
        results["89/080"] = LookupResult.Found(listOf(voltA, voltC, voltB))
        linker.resolveAll()
        assertThat(dao.getById(id)!!.let { it.cardId to it.linkStatus }).isEqualTo("n5-089" to CardLinkStatus.FOUND)
    }

    @Test
    fun `in the pick list, owned cards come first, then those with the number read`() = runTest {
        val a = CardMatch(card("o1-7", name = "Voltfang", setId = "o1", number = "7", total = 30), 1, null)
        val b = CardMatch(card("n5-089", name = "Voltfang", setId = "n5", number = "089", total = 84), 2, null)
        val c = CardMatch(card("n6-089", name = "Voltfang", setId = "n6", number = "89", total = 90), 3, null)
        listOf(a, b, c).forEach { db.cardDao().insertIfAbsent(it.card) }
        collection.addMatch(a, 1, CardCondition.NEAR_MINT, null)
        val id = newPreGrade()
        linker.attachReading(id, ScanReading(CollectorNumber("89", "080"), "Voltfang"))
        results["89/080"] = LookupResult.Found(listOf(a, b, c).reversed()) // c, b, a as ranked
        linker.resolveAll()
        // two cards have the name and number: the user picks
        val row = dao.getById(id)!!
        assertThat(row.linkStatus).isEqualTo(CardLinkStatus.PICK)
        assertThat(row.candidateIds()).containsExactly("o1-7", "n6-089", "n5-089").inOrder()
    }

    @Test
    fun `a clearly read name settles which of several cards it is`() {
        val names = mapOf("a" to "Leafling", "b" to "Pebblet", "c" to "Leafling ex")
        assertThat(PreGradeCardLinker.pickOne(listOf("a", "b"), "Leafling", names::getValue)).isEqualTo("a")
        assertThat(PreGradeCardLinker.pickOne(listOf("a", "b"), null, names::getValue)).isNull()
        // two cards with the same name (a reprint): the user picks
        assertThat(PreGradeCardLinker.pickOne(listOf("a", "a2"), "Leafling") { "Leafling" }).isNull()
        assertThat(PreGradeCardLinker.pickOne(listOf("b"), null, names::getValue)).isEqualTo("b")
        // a lone candidate the read name contradicts (misread number) is left for the user to confirm
        assertThat(PreGradeCardLinker.pickOne(listOf("x"), "Mega Sparkmouse ex") { "Owlfeather ex" }).isNull()
        assertThat(PreGradeCardLinker.pickOne(listOf("x"), "Sparkmouse") { "Mega Sparkmouse ex" }).isEqualTo("x")
    }

    @Test
    fun `nothing read, or no card fits`() = runTest {
        val unread = newPreGrade()
        linker.attachReading(unread, ScanReading(null, null))
        assertThat(dao.getById(unread)!!.linkStatus).isEqualTo(CardLinkStatus.UNREAD)
        assertThat(scheduled).isEqualTo(0)

        val notFound = newPreGrade()
        linker.attachReading(notFound, ScanReading(CollectorNumber("999", "100"), null))
        linker.resolveAll()
        assertThat(dao.getById(notFound)!!.linkStatus).isEqualTo(CardLinkStatus.NOT_FOUND)
    }

    @Test
    fun `the only copy you own is picked, with several you choose and a row of two is split`() = runTest {
        cacheCards()
        val only = collection.addMatch(leafling, 1, CardCondition.NEAR_MINT, null)
        val first = newPreGrade()
        linker.link(first, "s1-7")
        assertThat(dao.getById(first)!!.collectionItemId).isEqualTo(only)

        // two more identical copies: they merge into a row of their own, the pre-graded copy stays apart
        val pair = collection.addMatch(leafling, 1, CardCondition.NEAR_MINT, null)
        collection.addMatch(leafling, 1, CardCondition.NEAR_MINT, null)
        assertThat(pair).isNotEqualTo(only)
        assertThat(db.collectionDao().getById(only)!!.quantity).isEqualTo(1)
        assertThat(db.collectionDao().getById(pair)!!.quantity).isEqualTo(2)

        val second = newPreGrade()
        linker.link(second, "s1-7")
        assertThat(dao.getById(second)!!.collectionItemId).isNull() // 3 copies: the user says which

        linker.chooseCopy(second, pair)
        val chosen = dao.getById(second)!!.collectionItemId!!
        assertThat(chosen).isNotEqualTo(pair)
        assertThat(db.collectionDao().getById(chosen)!!.quantity).isEqualTo(1)
        assertThat(db.collectionDao().getById(pair)!!.quantity).isEqualTo(1)
        assertThat(db.collectionDao().ownedCopies("s1-7")).isEqualTo(3)

        // + on a pre-graded copy adds a separate row
        collection.increment(chosen)
        assertThat(db.collectionDao().getById(chosen)!!.quantity).isEqualTo(1)
        assertThat(db.collectionDao().ownedCopies("s1-7")).isEqualTo(4)

        // removing the copy keeps the pre-grade, linked to the card only
        collection.removeItem(chosen)
        assertThat(dao.getById(second)!!.let { it.cardId to it.collectionItemId }).isEqualTo("s1-7" to null)

        linker.chooseCopy(first, null)
        assertThat(dao.getById(first)!!.collectionItemId).isNull()
        linker.unlink(first)
        assertThat(dao.getById(first)!!.let { it.cardId to it.linkStatus }).isEqualTo(null to null)
    }

    @Test
    fun `moving a pre-graded copy never merges it away`() = runTest {
        cacheCards()
        val graded = collection.addMatch(leafling, 1, CardCondition.NEAR_MINT, null)
        val id = newPreGrade()
        linker.link(id, "s1-7")
        val binder = db.binderDao().insert(app.slabless.data.db.entity.BinderEntity(name = "Trades", color = "blue", sortOrder = 0, createdAt = 0))
        val other = collection.addMatch(leafling, 1, CardCondition.NEAR_MINT, null, binderId = binder)
        assertThat(collection.moveCopies(graded, 1, binder)).isEqualTo(graded)
        assertThat(db.collectionDao().getById(other)!!.quantity).isEqualTo(1)
        assertThat(dao.getById(id)!!.collectionItemId).isEqualTo(graded)
    }

    @Test
    fun `add to collection makes the new copy this pre-grade's`() = runTest {
        cacheCards()
        val id = newPreGrade()
        linker.link(id, "s1-7")
        assertThat(linker.addToCollection(id)).isTrue()
        val item = db.collectionDao().getById(dao.getById(id)!!.collectionItemId!!)!!
        assertThat(item.cardId).isEqualTo("s1-7")
        assertThat(item.variantId).isEqualTo("holo")
    }

    @Test
    fun `backups keep the card link, the reading and which copy it is`() = runTest {
        cacheCards()
        val copy = collection.addMatch(leafling, 1, CardCondition.NEAR_MINT, null)
        val linked = newPreGrade()
        linker.link(linked, "s1-7")
        clock.advanceDays(1)
        val picking = newPreGrade()
        linker.attachReading(picking, read7)
        results["7/100"] = LookupResult.Found(listOf(pebblet, sparkfin))
        linker.resolveAll()
        val backups = BackupRepository(ApplicationProvider.getApplicationContext(), db, clock, Dispatchers.Unconfined)
        val file = backups.decode(backups.encode(backups.build()))
        backups.restore(file)
        val rows = dao.all()
        val a = rows.single { it.linkStatus == CardLinkStatus.CHOSEN }
        assertThat(a.cardId).isEqualTo("s1-7")
        assertThat(a.linkStatus).isEqualTo(CardLinkStatus.CHOSEN)
        assertThat(a.collectionItemId).isEqualTo(copy)
        val b = rows.single { it.linkStatus == CardLinkStatus.PICK }
        assertThat(b.candidateIds()).containsExactly("s2-7", "s3-7").inOrder()
        assertThat(b.linkNumber to b.linkTotal).isEqualTo("7" to "100")
    }

    @Test
    fun `readings of several views are combined, the number first`() {
        val nameOnly = ScanReading(null, "Leafling")
        val numberOnly = ScanReading(CollectorNumber("7", "100"), null)
        assertThat(MlKitCardTextReader.combine(listOf(nameOnly, numberOnly)))
            .isEqualTo(ScanReading(CollectorNumber("7", "100"), "Leafling"))
        assertThat(MlKitCardTextReader.combine(listOf(nameOnly))).isEqualTo(nameOnly)
        assertThat(MlKitCardTextReader.combine(listOf(ScanReading(null, " ")))).isNull()
        assertThat(MlKitCardTextReader.combine(emptyList())).isNull()
    }
}
