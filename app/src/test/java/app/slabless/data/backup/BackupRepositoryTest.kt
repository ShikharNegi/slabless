package app.slabless.data.backup

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.slabless.data.db.entity.CardLanguage
import app.slabless.data.db.entity.CardNameEntity
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.entity.CardCondition
import app.slabless.data.db.entity.CardVariantEntity
import app.slabless.data.db.entity.PendingScanEntity
import app.slabless.data.db.entity.PendingScanStatus
import app.slabless.data.db.entity.PriceSource
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import app.slabless.data.db.entity.PreGradeEntity
import android.content.Context
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupRepositoryTest {

    @get:Rule val tmp = TemporaryFolder()
    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val collection = CollectionRepository(db, clock)
    private val backups = BackupRepository(ApplicationProvider.getApplicationContext(), db, clock, Dispatchers.Unconfined)

    @After fun tearDown() = db.close()

    private suspend fun seedCollection() {
        val leaf = card("s1-7", name = "Leafling, \"the\" first", number = "7", total = 100)
        db.cardDao().insertIfAbsent(leaf)
        db.cardVariantDao().upsertAll(listOf(CardVariantEntity("s1-7", "r", "reverse", "Reverse holo", 2, 80, 120)))
        collection.addToCollection(leaf, quantity = 2, condition = CardCondition.EXCELLENT, purchasePriceCents = 150, variantId = "r")
        collection.recordVariantPrices("s1-7", "r", 80, 120)
        db.cardDao().insertIfAbsent(card("s2-1", name = "Candidate"))
        db.pendingScanDao().insert(
            PendingScanEntity(collectorNumber = "1", printedTotal = "50", nameGuess = null, createdAt = 5, status = PendingScanStatus.READY, candidateIds = "s2-1"),
        )
    }

    @Test
    fun `round trip restores the same collection into an empty database`() = runTest {
        seedCollection()
        val text = backups.encode(backups.build())

        val fresh = inMemoryDatabase()
        try {
            val target = BackupRepository(ApplicationProvider.getApplicationContext(), fresh, clock, Dispatchers.Unconfined)
            val file = target.decode(text)
            assertThat(target.summarize(file)).isEqualTo(BackupSummary(clock.millis(), distinctCards = 1, totalCopies = 2, pendingScans = 1))
            target.restore(file)

            val owned = CollectionRepository(fresh, clock).observeCollection().first().single()
            assertThat(owned.name).isEqualTo("Leafling, \"the\" first")
            assertThat(owned.variantLabel).isEqualTo("Reverse holo")
            assertThat(owned.quantity).isEqualTo(2)
            assertThat(owned.condition).isEqualTo(CardCondition.EXCELLENT)
            assertThat(owned.purchasePriceCents).isEqualTo(150)
            assertThat(owned.latestPriceCents).isEqualTo(80)
            assertThat(fresh.priceHistoryDao().getForCard("s1-7").map { it.source to it.variantId })
                .containsExactly(PriceSource.CARDMARKET to "r", PriceSource.TCGPLAYER to "r")
            // The waiting scan comes back with its cached candidate, readable offline.
            val pending = fresh.pendingScanDao().getByStatus(PendingScanStatus.READY).single()
            assertThat(fresh.cardDao().getById(pending.candidates.single())).isNotNull()
        } finally {
            fresh.close()
        }
    }

    @Test
    fun `restore replaces the current collection and can be undone`() = runTest {
        seedCollection()
        val backup = backups.build()
        // Collection changes after the backup was made…
        val other = card("s9-9", name = "Later card")
        collection.addToCollection(other, quantity = 5)
        collection.removeItem(collection.observeCollection().first().first { it.cardId == "s1-7" }.itemId)

        backups.restore(backup)
        assertThat(collection.observeCollection().first().map { it.cardId }).containsExactly("s1-7")
        assertThat(backups.hasSafetyCopy()).isTrue()

        assertThat(backups.undoLastRestore()).isTrue()
        assertThat(collection.observeCollection().first().map { it.cardId }).containsExactly("s9-9")
        assertThat(db.pendingScanDao().getByStatus(PendingScanStatus.READY)).hasSize(1)
        assertThat(backups.hasSafetyCopy()).isFalse()
        assertThat(backups.undoLastRestore()).isFalse()
    }

    @Test
    fun `binders round trip, and version-1 files restore into Unsorted`() = runTest {
        val binders = app.slabless.data.collection.BinderRepository(db, clock)
        val trade = binders.create("Trade", "teal")
        collection.addToCollection(card("b-1", name = "Binder card"), quantity = 2, binderId = trade)
        binders.setCover(trade, "b-1")
        val backup = backups.build()
        assertThat(backup.version).isEqualTo(BackupFile.CURRENT_VERSION)
        assertThat(backup.binders.single().name).isEqualTo("Trade")
        assertThat(backup.binders.single().coverCardId).isEqualTo("b-1")

        binders.delete(trade)
        backups.restore(backups.decode(backups.encode(backup)))
        val owned = collection.observeCollection().first().single()
        assertThat(owned.binderName).isEqualTo("Trade")
        assertThat(owned.binderColor).isEqualTo("teal")
        assertThat(binders.all().single().coverCardId).isEqualTo("b-1") // the chosen cover comes back too

        // A version-1 file has no binders: everything goes to Unsorted.
        val v1 = backups.encode(backup).replace("\"version\": 3", "\"version\": 1")
            .replace(Regex(",\\s*\"binderId\": \\d+"), "")
            .replace(Regex(",\\s*\"binders\": \\[[^\\]]*\\]"), "")
        backups.restore(backups.decode(v1))
        assertThat(collection.observeCollection().first().single().binderId).isNull()
        assertThat(binders.all()).isEmpty()
    }

    @Test
    fun `languages round trip with the printed names, and older files are English`() = runTest {
        collection.addToCollection(card("l-1", name = "Cinderhorn"), language = CardLanguage.GERMAN)
        db.cardNameDao().upsertAll(listOf(CardNameEntity("l-1", CardLanguage.GERMAN, "Glutgeweih"), CardNameEntity("l-1", CardLanguage.FRENCH, "Braisecorne")))
        val backup = backups.build()
        assertThat(backup.cardNames.map { it.name }).containsExactly("Glutgeweih") // only languages owned
        assertThat(BackupRepository.toCsv(backup)).contains("Unsorted,German")

        val fresh = inMemoryDatabase()
        try {
            val target = BackupRepository(ApplicationProvider.getApplicationContext(), fresh, clock, Dispatchers.Unconfined)
            target.restore(target.decode(backups.encode(backup)))
            val owned = CollectionRepository(fresh, clock).observeCollection().first().single()
            assertThat(owned.language to owned.printedName).isEqualTo(CardLanguage.GERMAN to "Glutgeweih")
            target.restore(target.decode(backups.encode(backup).replace(Regex(",\\s*\"language\": \"GERMAN\"(?=\\s*\\})"), "")))
            assertThat(CollectionRepository(fresh, clock).observeCollection().first().single().language).isEqualTo(CardLanguage.ENGLISH)
        } finally {
            fresh.close()
        }
    }

    @Test
    fun `copies pointing at a missing binder go to Unsorted`() {
        val file = backups.decode(
            """{"format":"slabless-backup","version":2,"exportedAt":0,"appVersion":"x",
            "cards":[{"id":"a","name":"A","setId":"s","setName":"S","number":"1"}],"variants":[],
            "copies":[{"id":1,"cardId":"a","quantity":1,"condition":"NEAR_MINT","dateAdded":0,"binderId":7}],"history":[]}""",
        )
        assertThat(file.copies.single().binderId).isNull()
    }

    @Test
    fun `rejects files that are not valid backups`() {
        fun bad(text: String) = assertThrows(InvalidBackupException::class.java) { backups.decode(text) }
        bad("hello")
        bad("""{"format":"something-else","version":1,"exportedAt":0,"appVersion":"x","cards":[],"variants":[],"copies":[],"history":[]}""")
        assertThat(
            bad("""{"format":"slabless-backup","version":99,"exportedAt":0,"appVersion":"x","cards":[],"variants":[],"copies":[],"history":[]}""").message,
        ).contains("newer version")
        bad(
            """{"format":"slabless-backup","version":1,"exportedAt":0,"appVersion":"x","cards":[],"variants":[],
            "copies":[{"id":1,"cardId":"missing","quantity":1,"condition":"NEAR_MINT","dateAdded":0}],"history":[]}""",
        )
        bad(
            """{"format":"slabless-backup","version":1,"exportedAt":0,"appVersion":"x",
            "cards":[{"id":"a","name":"A","setId":"s","setName":"S","number":"1"}],"variants":[],
            "copies":[{"id":1,"cardId":"a","quantity":1,"condition":"SHINY","dateAdded":0}],"history":[]}""",
        )
    }

    @Test
    fun `unknown extra fields from a future compatible version are ignored`() {
        val file = backups.decode(
            """{"format":"slabless-backup","version":1,"exportedAt":0,"appVersion":"x","binders":[],"cards":[],"variants":[],"copies":[],"history":[]}""",
        )
        assertThat(file.copies).isEmpty()
    }

    @Test
    fun `csv has one row per copy with quoting`() = runTest {
        seedCollection()
        val lines = BackupRepository.toCsv(backups.build()).trim().lines()
        assertThat(lines.first()).startsWith("name,set,")
        assertThat(lines[1]).startsWith("\"Leafling, \"\"the\"\" first\",Sample Set,SMP,7/100,Common,Reverse holo,EXCELLENT,2,1.50,0.80,EUR,")
        assertThat(lines).hasSize(2)
    }

    @Test
    fun `export and read through a file uri`() = runTest {
        seedCollection()
        val file = File(tmp.root, "backup.json")
        val uri = Uri.fromFile(file)
        assertThat(backups.exportTo(uri).totalCopies).isEqualTo(2)
        assertThat(file.readText()).contains("\"format\": \"slabless-backup\"")
        assertThat(backups.read(uri).file.copies.single().quantity).isEqualTo(2)

        val csv = File(tmp.root, "collection.csv")
        assertThat(backups.exportCsvTo(Uri.fromFile(csv))).isEqualTo(1)
        assertThat(csv.readLines()).hasSize(2)
    }

    @Test
    fun `a backup with pictures brings them back after they were lost`() = runTest {
        seedCollection()
        db.preGradeDao().insert(
            PreGradeEntity(imageKey = "pg1", createdAt = 1, frontLeft = 250, frontRight = 250, frontTop = 250, frontBottom = 250),
        )
        val pictures = File(ApplicationProvider.getApplicationContext<Context>().filesDir, "pregrades/pg1").apply { mkdirs() }
        File(pictures, "front-m80.jpg").writeBytes(ByteArray(3000) { it.toByte() })
        File(pictures, "surface-front-1-1.jpg").writeBytes(ByteArray(500) { 7 })

        val sizes = backups.exportSizes()
        assertThat(sizes.preGradesWithPictures).isEqualTo(1)
        assertThat(sizes.pictureBytes).isEqualTo(3500)

        val zip = File(tmp.root, "backup.zip")
        assertThat(backups.exportTo(Uri.fromFile(zip), withPictures = true).preGradesWithPictures).isEqualTo(1)

        pictures.deleteRecursively() // a reinstall
        val read = backups.read(Uri.fromFile(zip))
        assertThat(read.file.copies.single().quantity).isEqualTo(2)
        assertThat(read.preGradesWithPictures).isEqualTo(1)
        assertThat(backups.summarize(read.file, read.preGradesWithPictures).preGradesWithPictures).isEqualTo(1)

        backups.restore(read.file, read.pictures)
        assertThat(File(pictures, "front-m80.jpg").readBytes()).isEqualTo(ByteArray(3000) { it.toByte() })
        assertThat(File(pictures, "surface-front-1-1.jpg").length()).isEqualTo(500)
        assertThat(read.pictures!!.exists()).isFalse() // the staged copy is cleaned up
    }

    @Test
    fun `your own card pictures go into a backup with pictures, and a restore without them forgets them`() = runTest {
        seedCollection()
        val own = File(ApplicationProvider.getApplicationContext<Context>().filesDir, "card-pictures").apply { mkdirs() }
        File(own, "s1-7-1.jpg").writeBytes(ByteArray(2000) { 3 })
        db.cardDao().setOwnPicture("s1-7", "s1-7-1.jpg")
        assertThat(backups.exportSizes().pictureBytes).isEqualTo(2000)

        val zip = File(tmp.root, "backup.zip")
        backups.exportTo(Uri.fromFile(zip), withPictures = true)
        val json = File(tmp.root, "backup.json")
        backups.exportTo(Uri.fromFile(json), withPictures = false)

        own.deleteRecursively() // a new phone
        db.cardDao().setOwnPicture("s1-7", null)
        val read = backups.read(Uri.fromFile(zip))
        assertThat(read.file.cards.first { it.id == "s1-7" }.ownPicture).isEqualTo("s1-7-1.jpg")
        backups.restore(read.file, read.pictures)
        assertThat(File(own, "s1-7-1.jpg").length()).isEqualTo(2000)
        assertThat(db.cardDao().getById("s1-7")!!.smallPicture).isEqualTo("https://example.invalid/s1-7.png") // TCGdex's comes first

        own.deleteRecursively()
        backups.restore(backups.read(Uri.fromFile(json)).file)
        assertThat(db.cardDao().getById("s1-7")!!.ownPicture).isNull() // its file isn't on this phone
    }

    @Test
    fun `a zip with no backup inside is refused, and files aimed outside the pictures are skipped`() = runTest {
        val empty = File(tmp.root, "other.zip").also { f ->
            ZipOutputStream(f.outputStream()).use { it.putNextEntry(ZipEntry("photo.jpg")); it.write(1); it.closeEntry() }
        }
        val error = runCatching { backups.read(Uri.fromFile(empty)) }.exceptionOrNull()
        assertThat(error).isInstanceOf(InvalidBackupException::class.java)

        seedCollection()
        val json = backups.encode(backups.build())
        val sneaky = File(tmp.root, "sneaky.zip").also { f ->
            ZipOutputStream(f.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("backup.json")); zip.write(json.toByteArray()); zip.closeEntry()
                zip.putNextEntry(ZipEntry("pictures/../../shared_prefs/x.xml")); zip.write(1); zip.closeEntry()
                zip.putNextEntry(ZipEntry("pictures/../x.jpg")); zip.write(1); zip.closeEntry()
            }
        }
        val read = backups.read(Uri.fromFile(sneaky))
        assertThat(read.file.copies).isNotEmpty()
        assertThat(read.pictures).isNull() // nothing usable was staged
    }

}
