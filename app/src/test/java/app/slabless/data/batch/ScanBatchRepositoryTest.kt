package app.slabless.data.batch

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.cards.CardLookup
import app.slabless.data.cards.CardMatch
import app.slabless.data.cards.LookupResult
import app.slabless.data.cards.PictureCheck
import app.slabless.scan.GrayFrame
import app.slabless.scan.PictureVerdict
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.entity.BinderEntity
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.PendingScanStatus
import app.slabless.data.pending.PendingScanRepository
import app.slabless.scan.CollectorNumber
import app.slabless.scan.ScanReading
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScanBatchRepositoryTest {

    private val db = inMemoryDatabase()
    private val clock = MutableClock()

    private fun variant(cardId: String, id: String, order: Int, eur: Long?) =
        CardVariantEntity(cardId, id, type = id, label = id.replaceFirstChar { it.uppercase() }, sortOrder = order, cardmarketEurCents = eur)

    private val leafling = CardMatch(
        card("s1-7", name = "Leafling", number = "7", total = 100), cardmarketEurCents = 20, tcgplayerUsdCents = 30,
        variants = listOf(variant("s1-7", "normal", 0, 20), variant("s1-7", "reverse", 1, 90)),
    )
    private val emberA = CardMatch(card("s2-125", name = "Ember", setId = "s2", number = "125", total = 197), 40, null)
    private val emberB = CardMatch(card("s3-125", name = "Ember", setId = "s3", number = "125", total = 197), 110, null)
    private val known = listOf(leafling, emberA, emberB).associateBy { it.card.id }

    /** What the next lookup of each collector number returns (default: not found). */
    private val results = mutableMapOf<String, LookupResult>()
    private val lookup = object : CardLookup {
        override suspend fun lookup(reading: ScanReading) =
            results[reading.collectorNumber.toString()] ?: LookupResult.NotFound
        override suspend fun cachedMatches(ids: List<String>) = ids.mapNotNull { known[it] }
        override suspend fun completeDetails(cardId: String) { completed += cardId }
    }
    private val completed = mutableListOf<String>()
    private var scheduled = 0
    private val pending = PendingScanRepository(db.pendingScanDao(), lookup, { scheduled++ }, clock)
    private val collection = CollectionRepository(db, clock)
    private val repo = ScanBatchRepository(db, lookup, collection, pending, clock)

    private val leaflingScan = ScanReading(CollectorNumber("7", "100"), "Leafling")
    private val emberScan = ScanReading(CollectorNumber("125", "197"), "Ember")

    init {
        results["7/100"] = LookupResult.Found(listOf(leafling))
        results["125/197"] = LookupResult.Found(listOf(emberA, emberB))
    }

    @After fun tearDown() = db.close()

    /** What the picture check says next (null: nothing to compare). */
    private var verdict: PictureVerdict? = null
    private val pictures = object : PictureCheck {
        override suspend fun check(frame: GrayFrame, matches: List<CardMatch>, closest: Int?, reprintOf: Map<String, String>) = verdict
    }
    private val withPictures = ScanBatchRepository(db, lookup, collection, pending, clock, pictures)
    private val frame = GrayFrame(1, 1, ByteArray(1))

    @Test
    fun `the picture picks the printing but keeps the others offered, best first`() = runTest {
        verdict = PictureVerdict(listOf("s3-125", "s2-125"), picked = "s3-125", doubtful = false)
        val added = withPictures.scan(emberScan, frame = frame, mayDoubt = true) as BatchScanOutcome.Added
        assertThat(added.entry.needsPick).isFalse()
        assertThat(added.entry.chosen?.card?.id).isEqualTo("s3-125")
        assertThat(added.entry.item.candidates).containsExactly("s3-125", "s2-125").inOrder()
        // a printing chosen from a list may only have its brief stored: its prices and versions are fetched
        assertThat(completed).containsExactly("s3-125")
    }

    @Test
    fun `two printings of one number picked by picture are two rows, the same one twice is one`() = runTest {
        verdict = PictureVerdict(listOf("s3-125", "s2-125"), picked = "s3-125", doubtful = false)
        withPictures.scan(emberScan, frame = frame)
        verdict = PictureVerdict(listOf("s2-125", "s3-125"), picked = "s2-125", doubtful = false)
        assertThat(withPictures.scan(emberScan, frame = frame)).isInstanceOf(BatchScanOutcome.Added::class.java)
        verdict = PictureVerdict(listOf("s3-125", "s2-125"), picked = "s3-125", doubtful = false)
        assertThat(withPictures.scan(emberScan, frame = frame)).isInstanceOf(BatchScanOutcome.AddedAgain::class.java)
        assertThat(withPictures.entries().map { it.item.cardId to it.quantity }).containsExactly("s2-125" to 1, "s3-125" to 2)
        // nothing picked: not merged into a row with a printing chosen, it waits for its own pick
        verdict = null
        assertThat(withPictures.scan(emberScan, frame = frame)).isInstanceOf(BatchScanOutcome.Added::class.java)
        assertThat(withPictures.entries().count { it.needsPick }).isEqualTo(1)
    }

    @Test
    fun `without a clear winner the candidates are only sorted`() = runTest {
        verdict = PictureVerdict(listOf("s3-125", "s2-125"), picked = null, doubtful = false)
        val added = withPictures.scan(emberScan, frame = frame) as BatchScanOutcome.Added
        assertThat(added.entry.needsPick).isTrue()
        assertThat(added.entry.item.candidates).containsExactly("s3-125", "s2-125").inOrder()
    }

    @Test
    fun `a frame that shows none of the candidates holds the card back once`() = runTest {
        verdict = PictureVerdict(listOf("s2-125", "s3-125"), picked = null, doubtful = true)
        assertThat(withPictures.scan(emberScan, frame = frame, mayDoubt = true)).isInstanceOf(BatchScanOutcome.Doubtful::class.java)
        assertThat(withPictures.entries()).isEmpty()
        // the next lookup of the same reading isn't allowed to doubt: it goes in as before
        assertThat(withPictures.scan(emberScan, frame = frame, mayDoubt = false)).isInstanceOf(BatchScanOutcome.Added::class.java)
    }

    private suspend fun cacheCards() = known.values.forEach {
        db.cardDao().insertIfAbsent(it.card)
        db.cardVariantDao().upsertAll(it.variants)
    }

    @Test
    fun `the same card again raises its quantity, several printings wait for a pick`() = runTest {
        val first = repo.scan(leaflingScan)
        assertThat(first).isInstanceOf(BatchScanOutcome.Added::class.java)
        assertThat((first as BatchScanOutcome.Added).entry.needsPick).isFalse()

        clock.instant = clock.instant.plusSeconds(5)
        val again = repo.scan(leaflingScan) as BatchScanOutcome.AddedAgain
        assertThat(again.entry.quantity).isEqualTo(2)

        val ember = repo.scan(emberScan) as BatchScanOutcome.Added
        assertThat(ember.entry.needsPick).isTrue()
        assertThat(ember.entry.title).isEqualTo("Ember")
        // Same candidates in another order (ranking depends on the name read): still the same card.
        results["125/197"] = LookupResult.Found(listOf(emberB, emberA))
        assertThat(repo.scan(emberScan)).isInstanceOf(BatchScanOutcome.AddedAgain::class.java)

        val entries = repo.observe().first()
        assertThat(entries.map { it.title to it.quantity }).containsExactly("Ember" to 2, "Leafling" to 2).inOrder()
        val summary = BatchSummary.of(entries)
        assertThat(summary.cards).isEqualTo(4)
        assertThat(summary.needsPick).isEqualTo(2)
        assertThat(summary.ready).isEqualTo(2)
        assertThat(summary.eurCents).isEqualTo(40) // 2 × the plain variant; Ember has no version yet
    }

    @Test
    fun `picking a version and a variant sets the price`() = runTest {
        repo.scan(emberScan)
        repo.scan(leaflingScan)
        val (leaf, ember) = repo.entries() // newest first
        repo.pick(ember.id, "s3-125")
        repo.pick(ember.id, "not-a-candidate") // ignored
        repo.setVariant(leaf.id, "reverse")
        val entries = repo.entries()
        assertThat(entries[1].chosen?.card?.id).isEqualTo("s3-125")
        assertThat(entries[0].variant?.variantId).isEqualTo("reverse")
        assertThat(BatchSummary.of(entries).eurCents).isEqualTo(110 + 90)
    }

    @Test
    fun `set for all sticks for cards scanned afterwards`() = runTest {
        val binder = db.binderDao().insert(BinderEntity(name = "Trade", color = "teal", sortOrder = 0, createdAt = 0))
        repo.scan(leaflingScan)
        repo.setConditionForAll(CardCondition.EXCELLENT)
        repo.setBinderForAll(binder)
        repo.scan(emberScan)
        val ember = repo.entries().first()
        assertThat(ember.item.condition).isEqualTo(CardCondition.EXCELLENT)
        assertThat(ember.item.binderId).isEqualTo(binder)

        // Once rows differ, new ones start at Near mint again.
        repo.setCondition(ember.id, CardCondition.GOOD)
        results["9/100"] = LookupResult.Found(listOf(emberA))
        repo.scan(ScanReading(CollectorNumber("9", "100"), null))
        assertThat(repo.entries().first().item.condition).isEqualTo(CardCondition.NEAR_MINT)
    }

    @Test
    fun `offline scans wait in the tray and are looked up later`() = runTest {
        results["7/100"] = LookupResult.Offline
        assertThat(repo.scan(leaflingScan)).isEqualTo(BatchScanOutcome.Waiting(leaflingScan, offline = true))
        repo.scan(leaflingScan)
        results["5/100"] = LookupResult.Failed(503, retryable = true)
        val unknown = ScanReading(CollectorNumber("5", "100"), null)
        assertThat(repo.scan(unknown)).isEqualTo(BatchScanOutcome.Waiting(unknown, offline = false))
        assertThat(BatchSummary.of(repo.entries()).waiting).isEqualTo(3)

        // Back online: one copy is scanned normally, then the waiting rows are looked up.
        results["7/100"] = LookupResult.Found(listOf(leafling))
        repo.scan(leaflingScan)
        results["5/100"] = LookupResult.NotFound
        assertThat(repo.retryWaiting()).containsExactly(unknown)
        val entries = repo.entries()
        assertThat(entries).hasSize(1)
        assertThat(entries.single().quantity).isEqualTo(3) // merged with the copy scanned online
        assertThat(entries.single().waiting).isFalse()
    }

    @Test
    fun `retrying stops while still offline`() = runTest {
        results["7/100"] = LookupResult.Offline
        repo.scan(leaflingScan)
        assertThat(repo.retryWaiting()).isEmpty()
        assertThat(repo.entries().single().waiting).isTrue()
    }

    @Test
    fun `adding the batch fills the collection and sends the rest to Waiting`() = runTest {
        cacheCards()
        val binder = db.binderDao().insert(BinderEntity(name = "Trade", color = "teal", sortOrder = 0, createdAt = 0))
        repo.scan(leaflingScan)
        repo.scan(leaflingScan)
        repo.scan(emberScan)
        results["TG12"] = LookupResult.Offline
        repo.scan(ScanReading(CollectorNumber("TG12", null), null))
        val leaf = repo.entries().first { it.title == "Leafling" }
        repo.setVariant(leaf.id, "reverse")
        repo.setCondition(leaf.id, CardCondition.EXCELLENT)
        repo.setPurchasePrice(leaf.id, 150)
        repo.setBinderForAll(binder)

        assertThat(repo.addAll()).isEqualTo(AddAllResult(added = 2, waiting = 2))

        val owned = collection.observeCollection().first().single()
        assertThat(owned.cardId).isEqualTo("s1-7")
        assertThat(owned.quantity).isEqualTo(2)
        assertThat(owned.variantId).isEqualTo("reverse")
        assertThat(owned.condition).isEqualTo(CardCondition.EXCELLENT)
        assertThat(owned.purchasePriceCents).isEqualTo(150)
        assertThat(owned.binderId).isEqualTo(binder)

        val waiting = pending.observe().first()
        assertThat(waiting.map { it.status }).containsExactly(PendingScanStatus.READY, PendingScanStatus.PENDING)
        assertThat(waiting.first { it.status == PendingScanStatus.READY }.candidates).containsExactly("s2-125", "s3-125")
        assertThat(scheduled).isEqualTo(1)
        assertThat(repo.entries()).isEmpty()
    }

    @Test
    fun `split, remove and undo`() = runTest {
        repo.scan(leaflingScan)
        repo.scan(leaflingScan)
        val id = repo.entries().single().id
        repo.splitOne(id)
        assertThat(repo.entries().map { it.quantity }).containsExactly(1, 1)
        repo.setQuantity(id, 500)
        assertThat(repo.entries().maxOf { it.quantity }).isEqualTo(ScanBatchRepository.MAX_QUANTITY)

        val removed = repo.remove(id)!!
        assertThat(repo.entries()).hasSize(1)
        repo.restore(removed)
        assertThat(repo.entries()).hasSize(2)
        repo.clear()
        assertThat(repo.entries()).isEmpty()
    }
}
