package app.slabless.ui.settings

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import app.slabless.data.backup.ExportSizes
import app.slabless.data.backup.BackupRepository
import app.slabless.data.backup.BackupSummary
import app.slabless.data.cards.CardLookup
import app.slabless.data.cards.CardMatch
import app.slabless.data.cards.LookupResult
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.pending.PendingScanRepository
import app.slabless.scan.ScanReading
import app.slabless.testing.MainDispatcherRule
import app.slabless.testing.MutableClock
import app.slabless.testing.card
import app.slabless.testing.inMemoryDatabase
import app.slabless.theme.SlablessTheme
import app.slabless.theme.ThemeCatalogParser
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
class BackupViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()
    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private val collection = CollectionRepository(db, clock)
    private val backups = BackupRepository(ApplicationProvider.getApplicationContext(), db, clock, Dispatchers.Unconfined)
    private val noLookup = object : CardLookup {
        override suspend fun lookup(reading: ScanReading) = LookupResult.NotFound
        override suspend fun cachedMatches(ids: List<String>) = emptyList<CardMatch>()
    }
    private var scheduled = 0
    private val pending = PendingScanRepository(db.pendingScanDao(), noLookup, { scheduled++ }, clock)
    private val vm = BackupViewModel(backups, pending, clock)

    @After fun tearDown() = db.close()

    @Test
    fun `export, pick, confirm and undo a restore`() = runTest {
        collection.addToCollection(card("a-1", name = "Kept"), quantity = 2)
        val file = Uri.fromFile(File(tmp.root, "b.json"))
        vm.messages.test {
            vm.export(file)
            assertThat(awaitItem().text).isEqualTo("Backup saved: 1 card, 2 copies.")

            collection.addToCollection(card("b-1", name = "Added later"), quantity = 1)
            vm.pickForRestore(file)
            val preview = vm.state.first { it.preview != null }.preview!!
            assertThat(preview.summary.totalCopies).isEqualTo(2)

            vm.confirmRestore()
            assertThat(awaitItem()).isEqualTo(BackupMessage("Collection restored.", offerUndo = true))
            assertThat(collection.observeCollection().first().map { it.name }).containsExactly("Kept")

            vm.undoRestore()
            assertThat(awaitItem().text).startsWith("Restore undone")
            assertThat(collection.observeCollection().first().map { it.name }).containsExactly("Kept", "Added later")
        }
    }

    @Test
    fun `an invalid file shows a readable message and no dialog`() = runTest {
        val bad = File(tmp.root, "notes.txt").apply { writeText("shopping list") }
        vm.messages.test {
            vm.pickForRestore(Uri.fromFile(bad))
            assertThat(awaitItem().text).isEqualTo("This isn't a Slabless backup file.")
        }
        assertThat(vm.state.value.preview).isNull()
    }

    @Test
    fun `the export choice opens with sizes, and a backup with pictures is a zip`() = runTest {
        collection.addToCollection(card("a-1", name = "Kept"), quantity = 2)
        vm.openExport()
        val sizes = vm.state.first { it.exportChoice != null }.exportChoice!!
        assertThat(sizes.dataBytes).isGreaterThan(0)
        assertThat(sizes.preGradesWithPictures).isEqualTo(0)
        vm.closeExport()
        assertThat(vm.state.value.exportChoice).isNull()
        assertThat(vm.backupFileName(withPictures = true)).endsWith(".zip")

        val zip = File(tmp.root, "b.zip")
        vm.messages.test {
            vm.export(Uri.fromFile(zip), withPictures = true)
            assertThat(awaitItem().text).isEqualTo("Backup saved: 1 card, 2 copies.")
        }
        assertThat(zip.readBytes().take(2)).containsExactly('P'.code.toByte(), 'K'.code.toByte()).inOrder()
    }

    @Test
    fun `size labels`() {
        assertThat(formatSize(300)).isEqualTo("≈ 1 KB")
        assertThat(formatSize(240 * 1024)).isEqualTo("≈ 240 KB")
        assertThat(formatSize(1_468_006)).isEqualTo("≈ 1.4 MB")
        assertThat(formatSize(18L * 1024 * 1024 + 300_000)).isEqualTo("≈ 18 MB")
    }

    @Test
    fun `file names include the date`() {
        assertThat(vm.backupFileName()).matches("slabless-backup-\\d{4}-\\d{2}-\\d{2}\\.json")
        assertThat(vm.csvFileName()).endsWith(".csv")
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class BackupSectionTest {

    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    @Before fun pinLocale() = Locale.setDefault(Locale.UK)

    private val preview = RestorePreview(
        BackupSummary(exportedAt = 1_790_000_000_000, distinctCards = 12, totalCopies = 30, pendingScans = 1, preGrades = 3, preGradesWithPictures = 2),
    )

    @Test
    fun `buttons and restore confirmation`() {
        val clicks = mutableListOf<String>()
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background).padding(16.dp)) {
                    BackupSectionContent(
                        state = BackupUiState(preview = preview),
                        onExport = { clicks += "export" }, onExportCsv = { clicks += "csv" }, onRestore = { clicks += "restore" },
                        onConfirmRestore = { clicks += "confirm" }, onCancelRestore = { clicks += "cancel" },
                    )
                }
            }
        }
        compose.onNodeWithText("Replace your collection?").assertIsDisplayed()
        compose.onNodeWithText("12 cards (30 copies) and 1 waiting scan; 3 pre-grades, 2 with pictures", substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/restore_dialog_light.png")
        compose.onNodeWithText("Replace").performClick()
        assertThat(clicks).containsExactly("confirm")
    }

    @Test
    fun `screenshot of the data section`() {
        compose.setContent {
            SlablessTheme(catalog.default.dark!!) {
                Box(Modifier.background(SlablessTheme.colors.background).padding(16.dp)) {
                    BackupSectionContent(BackupUiState(), {}, {}, {}, {}, {})
                }
            }
        }
        compose.onNodeWithText("Export backup").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/backup_section_dark.png")
    }

    @Test
    fun `export choice has pictures by default, sizes on both, and a note only without pictures`() {
        var exported: Boolean? = null
        compose.setContent {
            SlablessTheme(catalog.default.dark!!) {
                ExportChoiceSheet(ExportSizes(240L * 1024, 18L * 1024 * 1024, 21), onExport = { exported = it }, onDismiss = {})
            }
        }
        compose.onNodeWithText("Collection and pictures").assertIsDisplayed()
        compose.onNodeWithText("Export (≈ 18 MB)").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/backup_export_choice_dark.png")
        compose.onNodeWithText("Collection only").performClick()
        compose.onNodeWithText("come back without their pictures", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Export (≈ 240 KB)").performClick()
        assertThat(exported).isFalse()
    }

}
