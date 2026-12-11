package app.slabless.ui.grades

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.data.cards.CardLookup
import app.slabless.data.cards.CardMatch
import app.slabless.data.cards.LookupResult
import app.slabless.data.collection.CollectionRepository
import app.slabless.data.db.dao.PreGradeWithCard
import app.slabless.data.db.entity.CardLinkStatus
import app.slabless.data.grading.CardTextReader
import app.slabless.data.grading.PreGradeCardLinker
import app.slabless.data.grading.reading
import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.data.grading.PreGradeAnalysisQueue
import app.slabless.data.db.entity.PreGradeStatus
import app.slabless.data.grading.DebugVideos
import app.slabless.data.grading.PreGradeAnalyzer
import app.slabless.data.grading.PreGradeRepository
import app.slabless.data.grading.SideVideoAnalyzer
import app.slabless.grading.CardCorner
import app.slabless.grading.CardFace
import app.slabless.grading.Centering
import app.slabless.grading.Coverage
import app.slabless.grading.TiltDirection
import app.slabless.grading.TiltPlan
import app.slabless.grading.TiltProgress
import app.slabless.grading.OpenCvTestSupport
import app.slabless.grading.SideAnalysis
import app.slabless.grading.SyntheticCard
import app.slabless.grading.Tilt
import app.slabless.testing.MainDispatcherRule
import app.slabless.scan.CollectorNumber
import app.slabless.scan.ScanReading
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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
class PreGradeFlowViewModelTest {

    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()
    private val db = inMemoryDatabase()
    private val clock = MutableClock()
    private lateinit var repo: PreGradeRepository

    private val frontCentering = Centering(3.6, 2.4, 3.0, 3.0, 0.9)
    private val backCentering = Centering(2.0, 2.0, 2.4, 1.6, 0.9)
    private val analyzed = mutableListOf<File>()
    private var cardFound = true

    /** Fake analyzer: real (synthetic) flattened card image, chosen centering, and it deletes the video like the real one. */
    private val fake = SideVideoAnalyzer { video, onProgress ->
        analyzed += video
        onProgress(0.5f)
        video.delete()
        if (!cardFound) {
            SideAnalysis(emptyList(), null, 60, 0)
        } else {
            val centering = if (analyzed.size == 1) frontCentering else backCentering
            SideAnalysis(listOf(SyntheticCard.flat(SyntheticCard.Borders(3.0, 3.0, 3.0, 3.0))), centering, 60, 55)
        }
    }

    @Before
    fun setUp() {
        OpenCvTestSupport.load()
        repo = PreGradeRepository(db, tmp.newFolder("pregrades"), clock, Dispatchers.Unconfined)
    }

    @After fun tearDown() = db.close()

    /** Pre-grades handed to the background analysis. */
    private val queued = mutableListOf<Long>()
    private val queue = PreGradeAnalysisQueue { queued += it }

    /** What the fake text reader "reads" on the front. */
    private var readOnFront: ScanReading? = ScanReading(CollectorNumber("7", "100"), "Leafling")
    private val reader = CardTextReader { views -> check(views.isNotEmpty()); readOnFront }
    private val noLookup = object : CardLookup {
        override suspend fun lookup(reading: ScanReading) = LookupResult.Offline
        override suspend fun cachedMatches(ids: List<String>) = emptyList<CardMatch>()
    }
    private var linkScheduled = 0
    private val linker by lazy { PreGradeCardLinker(db, noLookup, CollectionRepository(db, clock), { linkScheduled++ }) }

    private fun vm(cardId: String? = null) = PreGradeFlowViewModel(
        fake, queue, repo, reader, linker, ApplicationProvider.getApplicationContext(), clock,
        SavedStateHandle(mapOf(CARD_ID to cardId)),
    )

    private fun PreGradeFlowViewModel.recordCloseUp() {
        startCloseUp()
        val file = (state.value as PreGradeFlowState.CloseUpRecording).file
        file.writeText("close-up")
        onCloseUpRecorded(true)
    }

    private fun PreGradeFlowViewModel.recordNow() {
        startRecording()
        val file = (state.value as PreGradeFlowState.Recording).file
        file.writeText("video")
        onRecorded(true)
    }

    @Test
    fun `front then back is saved with both sides`() = runTest {
        val vm = vm()
        assertThat(vm.state.value).isEqualTo(PreGradeFlowState.Ready(CardSide.FRONT))
        vm.recordNow()
        assertThat(vm.state.first { it == PreGradeFlowState.AskBack }).isEqualTo(PreGradeFlowState.AskBack)
        assertThat(analyzed.single().name).matches("scan_\\d+_front\\.mp4")
        assertThat(analyzed.single().exists()).isFalse()

        vm.recordBack()
        assertThat(vm.state.value).isEqualTo(PreGradeFlowState.Ready(CardSide.BACK))
        vm.recordNow()
        val done = vm.state.first { it is PreGradeFlowState.Done } as PreGradeFlowState.Done
        val row = repo.observe(done.id).first()!!.preGrade
        assertThat(row.hasBack).isTrue()
        assertThat(row.frontLeft).isEqualTo(360)
        assertThat(row.backTop).isEqualTo(240)
        // the front's number was read; looking it up waits for the internet
        assertThat(row.linkStatus).isEqualTo(CardLinkStatus.WAITING)
        assertThat(row.reading()).isEqualTo(ScanReading(CollectorNumber("7", "100"), "Leafling"))
        assertThat(linkScheduled).isEqualTo(1)
    }

    @Test
    fun `nothing read on the front, or started from a card's page`() = runTest {
        readOnFront = null
        val unread = vm()
        unread.recordNow()
        unread.state.first { it == PreGradeFlowState.AskBack }
        unread.skipBack()
        val a = unread.state.first { it is PreGradeFlowState.Done } as PreGradeFlowState.Done
        assertThat(repo.observe(a.id).first()!!.preGrade.linkStatus).isEqualTo(CardLinkStatus.UNREAD)

        db.cardDao().insertIfAbsent(card("s1-7", name = "Leafling", number = "7", total = 100))
        val again = vm(cardId = "s1-7")
        again.recordNow()
        again.state.first { it == PreGradeFlowState.AskBack }
        again.skipBack()
        val b = again.state.first { it is PreGradeFlowState.Done } as PreGradeFlowState.Done
        val row = repo.observe(b.id).first()!!
        assertThat(row.card?.id).isEqualTo("s1-7")
        assertThat(row.preGrade.linkStatus).isEqualTo(CardLinkStatus.CHOSEN)
        assertThat(linkScheduled).isEqualTo(1) // nothing to look up, but its centering may be measured on the card's picture
    }

    @Test
    fun `detailed check adds four close-ups after each side`() = runTest {
        val vm = vm()
        vm.setDetailed(true)
        vm.recordNow()
        for (quarter in CardCorner.entries) {
            assertThat(vm.state.first { it is PreGradeFlowState.CloseUpReady }).isEqualTo(PreGradeFlowState.CloseUpReady(CardSide.FRONT, quarter))
            vm.recordCloseUp()
        }
        vm.state.first { it == PreGradeFlowState.AskBack }
        assertThat(queued).isEmpty() // nothing analysed yet: it all goes to the background at the end

        vm.recordBack()
        vm.recordNow()
        vm.state.first { it is PreGradeFlowState.CloseUpReady }
        vm.recordCloseUp()
        assertThat(vm.state.first { it is PreGradeFlowState.CloseUpReady }).isEqualTo(PreGradeFlowState.CloseUpReady(CardSide.BACK, CardCorner.TOP_RIGHT))
        vm.skipCloseUps()
        val done = vm.state.first { it is PreGradeFlowState.Done } as PreGradeFlowState.Done
        assertThat(done.analysing).isTrue()
        assertThat(queued).containsExactly(done.id)
        val row = repo.observe(done.id).first()!!.preGrade
        assertThat(row.hasBack).isTrue()
        assertThat(row.status).isEqualTo(PreGradeStatus.ANALYSING)
        assertThat(row.analysisTotal).isEqualTo(5)
        assertThat(row.gradeLow).isNull() // no estimate until the close-ups are analysed
        // the close-ups moved out of the cache (start-up clean-up deletes scan_*.mp4 there)
        val pending = repo.pendingCloseUps(row)
        assertThat(pending.map { it.face to it.quarter }).containsExactly(
            CardFace.FRONT to CardCorner.TOP_LEFT, CardFace.FRONT to CardCorner.TOP_RIGHT,
            CardFace.FRONT to CardCorner.BOTTOM_LEFT, CardFace.FRONT to CardCorner.BOTTOM_RIGHT, CardFace.BACK to CardCorner.TOP_LEFT,
        ).inOrder()
        assertThat(pending.all { it.video.exists() }).isTrue()
        val cache = ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir
        assertThat(cache.listFiles()!!.none { it.name.matches(Regex("scan_\\d+_(front|back)_q\\d\\.mp4")) }).isTrue()
    }

    @Test
    fun `a detailed check with every close-up skipped is saved at once, as detailed`() = runTest {
        val vm = vm()
        vm.setDetailed(true)
        vm.recordNow()
        vm.state.first { it is PreGradeFlowState.CloseUpReady }
        vm.skipCloseUps()
        vm.state.first { it == PreGradeFlowState.AskBack }
        vm.skipBack()
        val done = vm.state.first { it is PreGradeFlowState.Done } as PreGradeFlowState.Done
        assertThat(done.analysing).isFalse()
        assertThat(queued).isEmpty()
        val row = repo.observe(done.id).first()!!.preGrade
        assertThat(row.status).isEqualTo(PreGradeStatus.READY)
        assertThat(row.closeUps).isNotNull()
    }

    @Test
    fun `a failed close-up is offered again, and detailed can only be chosen before the front`() = runTest {
        val vm = vm()
        vm.setDetailed(true)
        vm.recordNow()
        vm.state.first { it is PreGradeFlowState.CloseUpReady }
        vm.startCloseUp()
        val file = (vm.state.value as PreGradeFlowState.CloseUpRecording).file.apply { writeText("partial") }
        vm.onCloseUpRecorded(false)
        assertThat(file.exists()).isFalse()
        assertThat(vm.state.value).isEqualTo(PreGradeFlowState.CloseUpReady(CardSide.FRONT, CardCorner.TOP_LEFT))
        vm.setDetailed(false) // too late: ignored
        assertThat(vm.detailed.value).isTrue()
    }

    @Test
    fun `front only when the back is skipped`() = runTest {
        val vm = vm()
        vm.recordNow()
        vm.state.first { it == PreGradeFlowState.AskBack }
        vm.skipBack()
        val done = vm.state.first { it is PreGradeFlowState.Done } as PreGradeFlowState.Done
        assertThat(repo.observe(done.id).first()!!.preGrade.hasBack).isFalse()
    }

    @Test
    fun `card not found lets the user retry the same side`() = runTest {
        cardFound = false
        val vm = vm()
        vm.recordNow()
        assertThat(vm.state.first { it is PreGradeFlowState.CardNotFound }).isEqualTo(PreGradeFlowState.CardNotFound(CardSide.FRONT))
        vm.retry()
        assertThat(vm.state.value).isEqualTo(PreGradeFlowState.Ready(CardSide.FRONT))
    }

    @Test
    fun `a failed recording deletes the file and offers a retry`() {
        val vm = vm()
        vm.startRecording()
        val file = (vm.state.value as PreGradeFlowState.Recording).file.apply { writeText("partial") }
        vm.onRecorded(false)
        assertThat(file.exists()).isFalse()
        assertThat(vm.state.value).isInstanceOf(PreGradeFlowState.Failed::class.java)
        assertThat(analyzed).isEmpty()
    }

    @Test
    fun `the real analyzer deletes the video even when analysis fails`() {
        // Android OpenCV can't load on the JVM, so analysis fails at once: the video must still go.
        val video = tmp.newFile("scan_1.mp4").apply { writeText("video") }
        assertThrows(Throwable::class.java) { runBlocking { PreGradeAnalyzer(DebugVideos({ null }, enabled = false)).analyze(video) {} } }
        assertThat(video.exists()).isFalse()
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class PreGradeScreensTest {

    @get:Rule val compose = createComposeRule()
    private val catalog = ThemeCatalogParser.parse(File("src/main/assets/themes.json").readText())

    @Before fun pinLocale() = Locale.setDefault(Locale.UK)

    private fun flow(
        state: PreGradeFlowState,
        events: MutableList<String> = mutableListOf(),
        progress: RecordingProgress = RecordingProgress(live = true, coverage = Coverage.EMPTY, msLeft = MAX_RECORD_MS),
        hasCamera: Boolean = true,
    ) {
        compose.setContent {
            SlablessTheme(catalog.default.dark!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    PreGradeFlowContent(
                        state = state, hasCamera = hasCamera, progress = progress,
                        onRequestCamera = { events += "camera" }, onStart = { events += "start" }, onStop = { events += "stop" }, onRecordBack = { events += "back" },
                        onSkipBack = { events += "skip" }, onRetry = { events += "retry" }, onPhotos = { events += "photos" },
                        camera = { Box(Modifier.fillMaxSize().background(Color(0xFF4A5260))) },
                    )
                }
            }
        }
    }

    @Test
    fun `ready, recording prompts and asking for the back`() {
        val events = mutableListOf<String>()
        flow(PreGradeFlowState.Ready(CardSide.FRONT), events)
        compose.onNodeWithText("Record front").performClick()
        compose.onNodeWithText("Front: lay the card face up", substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_ready_dark.png")
        assertThat(events).containsExactly("start")
    }

    @Test
    fun `the front's ready screen offers photos instead, centering only (not for the back)`() {
        val events = mutableListOf<String>()
        flow(PreGradeFlowState.Ready(CardSide.FRONT), events)
        compose.onNodeWithText("Use photos instead · centering only").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_ready_photos_dark.png")
        compose.onNodeWithText("Use photos instead · centering only").performClick()
        assertThat(events).containsExactly("photos")
    }

    @Test
    fun `the back's ready screen has no photo link`() {
        flow(PreGradeFlowState.Ready(CardSide.BACK))
        compose.onNodeWithText("Use photos instead", substring = true).assertDoesNotExist()
    }

    @Test
    fun `with camera access refused, photos are offered under Allow camera`() {
        val events = mutableListOf<String>()
        flow(PreGradeFlowState.Ready(CardSide.FRONT), events, hasCamera = false)
        compose.onNodeWithText("Camera access needed").assertIsDisplayed()
        compose.onNodeWithText("From a photo you get centering only", substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_camera_refused_dark.png")
        compose.onNodeWithText("Allow camera").performClick()
        compose.onNodeWithText("Use photos instead").performClick()
        assertThat(events).containsExactly("camera", "photos").inOrder()
    }

    @Test
    fun `phones without the live check record a fixed 10 s with tilt prompts`() {
        flow(PreGradeFlowState.Recording(CardSide.BACK, File("x")), progress = RecordingProgress(live = false, coverage = Coverage.EMPTY, msLeft = 6_000))
        compose.onNodeWithText("Now tilt right").assertIsDisplayed()
        compose.onNodeWithText("6").assertIsDisplayed()
    }

    @Test
    fun `live recording shows what is still needed and can be stopped early`() {
        val events = mutableListOf<String>()
        val coverage = Coverage(
            framesWithCard = 15, edgesSeen = listOf(4, 4, 4, 4), tilts = mapOf(Tilt.TOP to 2, Tilt.BOTTOM to 3),
            needFrames = 15, needPerEdge = 4, needPerTilt = 2, cardLost = false,
        )
        flow(PreGradeFlowState.Recording(CardSide.FRONT, File("x")), events, RecordingProgress(live = true, coverage = coverage, msLeft = 20_000))
        compose.onNodeWithText(Tilt.RIGHT.hint).assertIsDisplayed()
        compose.onNodeWithContentDescription("Card 15 of 15, edges 4 of 4, still tilt toward right, left").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_recording_dark.png")
        compose.onNodeWithText("Stop").performClick()
        assertThat(events).containsExactly("stop")
    }

    @Test
    fun `tilt guidance shows the dial, the next direction and stops by itself when all are done`() {
        val events = mutableListOf<String>()
        val tilt = TiltProgress(setOf(TiltDirection.BOTTOM, TiltDirection.BOTTOM_LEFT, TiltDirection.LEFT), leanX = -0.8, leanY = 0.7)
        flow(PreGradeFlowState.Recording(CardSide.FRONT, File("x")), events, RecordingProgress(live = false, coverage = Coverage.EMPTY, msLeft = 20_000, tilt = tilt))
        compose.onNodeWithText("Now tilt toward the top left").assertIsDisplayed()
        compose.onNodeWithText("3 of 8").assertIsDisplayed()
        compose.onNodeWithContentDescription("Tilt directions: bottom, bottom left, left done", substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_tilt_dial_dark.png")
        compose.onNodeWithText("Stop").performClick()
        assertThat(events).containsExactly("stop")
    }

    @Test
    fun `every tilt direction done`() {
        val tilt = TiltProgress(TiltDirection.entries.toSet())
        flow(PreGradeFlowState.Recording(CardSide.FRONT, File("x")), progress = RecordingProgress(live = false, coverage = Coverage.EMPTY, msLeft = 20_000, tilt = tilt))
        compose.onNodeWithText("Got every direction").assertIsDisplayed()
        compose.onNodeWithText("Stopping…").assertIsDisplayed()
        compose.onNodeWithText("Stop").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_tilt_done_dark.png")
    }

    @Test
    fun `close-ups show a 4-direction dial and warn when tilted too far`() {
        val events = mutableListOf<String>()
        val state = PreGradeFlowState.CloseUpRecording(CardSide.FRONT, CardCorner.TOP_RIGHT, File("x"))
        val rocking = TiltProgress(setOf(TiltDirection.TOP, TiltDirection.RIGHT), leanX = -0.6, leanY = 0.1, plan = TiltPlan.CLOSE_UP)
        flow(state, events, RecordingProgress(live = false, coverage = Coverage.EMPTY, msLeft = 6_000, tilt = rocking))
        compose.onNodeWithText("Close-up 2 of 4: now rock gently toward the left").assertIsDisplayed()
        compose.onNodeWithText("2 of 4").assertIsDisplayed()
        compose.onNodeWithText("A few degrees is plenty. Keep the corner in the guide.").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_closeup_dial_dark.png")
        compose.onNodeWithText("Stop").performClick()
        assertThat(events).containsExactly("stop")
    }

    @Test
    fun `a close-up tilted too far says so`() {
        val state = PreGradeFlowState.CloseUpRecording(CardSide.FRONT, CardCorner.TOP_RIGHT, File("x"))
        val far = TiltProgress(setOf(TiltDirection.TOP, TiltDirection.RIGHT), leanX = -3.0, leanY = 0.2, plan = TiltPlan.CLOSE_UP, tooFar = true)
        flow(state, progress = RecordingProgress(live = false, coverage = Coverage.EMPTY, msLeft = 6_000, tilt = far))
        compose.onNodeWithText("Too far: tilt back a little").assertIsDisplayed()
        compose.onNodeWithText("Tilting this far moves the corner out of the frame.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Too far", substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_closeup_toofar_dark.png")
    }

    @Test
    fun `a close-up with all 4 directions moves on`() {
        val state = PreGradeFlowState.CloseUpRecording(CardSide.FRONT, CardCorner.TOP_RIGHT, File("x"))
        val done = TiltProgress(TiltPlan.CLOSE_UP.directions.toSet(), plan = TiltPlan.CLOSE_UP)
        flow(state, progress = RecordingProgress(live = false, coverage = Coverage.EMPTY, msLeft = 6_000, tilt = done))
        compose.onNodeWithText("Got this corner").assertIsDisplayed()
        compose.onNodeWithText("Next corner…").assertIsDisplayed()
        compose.onNodeWithText("Stop").assertDoesNotExist()
    }

    @Test
    fun `the top bar has How to scan and the torch while the camera shows, greyed out while recording`() {
        val events = mutableListOf<String>()
        var recording by mutableStateOf(false)
        var camera by mutableStateOf(true)
        compose.setContent {
            SlablessTheme(catalog.default.dark!!) {
                PreGradeTopBar(
                    cameraShown = camera, recording = recording, torch = true,
                    onTorch = { events += "torch $it" }, onHowTo = { events += "how" }, onClose = { events += "close" },
                )
            }
        }
        compose.onNodeWithContentDescription("How to scan").performClick()
        compose.onNodeWithContentDescription("Turn light off").performClick()
        assertThat(events).containsExactly("how", "torch false").inOrder()
        recording = true
        compose.onNodeWithContentDescription("How to scan").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Turn light off").assertIsNotEnabled()
        camera = false // e.g. analysing, or asking about the back
        compose.onNodeWithContentDescription("How to scan").assertDoesNotExist()
        compose.onNodeWithContentDescription("Turn light off").assertDoesNotExist()
    }

    @Test
    fun `the ready screen has no How to scan or torch below the outline any more`() {
        flow(PreGradeFlowState.Ready(CardSide.FRONT), progress = RecordingProgress(live = false, coverage = Coverage.EMPTY, msLeft = RECORD_MS, tilt = TiltProgress.EMPTY))
        compose.onNodeWithText("How to scan").assertDoesNotExist()
        compose.onNodeWithContentDescription("Turn light off").assertDoesNotExist()
    }

    @Test
    fun `ready screen with tilt guidance asks for a slow circle`() {
        flow(PreGradeFlowState.Ready(CardSide.FRONT), progress = RecordingProgress(live = false, coverage = Coverage.EMPTY, msLeft = RECORD_MS, tilt = TiltProgress.EMPTY))
        // the front's shorter wording (approved mockup); the full version is in How to scan
        compose.onNodeWithText(FRONT_READY_TEXT).assertIsDisplayed()
        compose.onNodeWithText("Use photos instead · centering only").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_ready_tilt_dark.png")
    }

    @Test
    fun `detailed check switch and a quarter close-up step`() {
        val events = mutableListOf<String>()
        compose.setContent {
            var detailed by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            var state by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<PreGradeFlowState>(PreGradeFlowState.Ready(CardSide.FRONT)) }
            SlablessTheme(catalog.default.dark!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    PreGradeFlowContent(
                        state = state, hasCamera = true, progress = RecordingProgress(true, Coverage.EMPTY, CLOSEUP_MS),
                        onRequestCamera = {}, onStart = { state = PreGradeFlowState.CloseUpReady(CardSide.FRONT, CardCorner.TOP_RIGHT) },
                        onStop = {}, onRecordBack = {}, onSkipBack = {}, onRetry = {},
                        detailed = detailed, onDetailed = { detailed = it; events += "detailed $it" },
                        onStartCloseUp = { events += "closeup" }, onSkipCloseUps = { events += "skip" },
                        camera = { Box(Modifier.fillMaxSize().background(Color(0xFF4A5260))) },
                    )
                }
            }
        }
        compose.onNodeWithText("Detailed check").performClick()
        compose.onNodeWithText("Record front").performClick()
        compose.onNodeWithText("Close-up 2 of 4 (front): the top right corner", substring = true).assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_closeup_dark.png")
        compose.onNodeWithText("Record close-up 2 of 4").performClick()
        compose.onNodeWithText("Skip close-ups").performClick()
        assertThat(events).containsExactly("detailed true", "closeup", "skip").inOrder()
    }

    @Test
    fun `asks whether to record the back`() {
        val events = mutableListOf<String>()
        flow(PreGradeFlowState.AskBack, events)
        compose.onNodeWithText("Skip, front only").performClick()
        compose.onNodeWithText("Record the back").performClick()
        assertThat(events).containsExactly("skip", "back").inOrder()
    }

    @Test
    fun `result shows the estimate warning and centering for both sides`() {
        val row = PreGradeWithCard(
            PreGradeEntity(id = 1, imageKey = "k", createdAt = 1_790_000_000_000, frontLeft = 360, frontRight = 240, frontTop = 300, frontBottom = 300, backLeft = 200, backRight = 200, backTop = 240, backBottom = 160, hasBack = true),
            card = null,
        )
        val ui = PreGradeResultUi(
            row,
            SideUi(null, Centering(3.6, 2.4, 3.0, 3.0, 1.0)),
            SideUi(null, Centering(2.0, 2.0, 2.4, 1.6, 1.0)),
        )
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) { PreGradeResultContent(ui) }
            }
        }
        compose.onNodeWithText("Estimate only, not an official grade").assertIsDisplayed()
        compose.onNodeWithText("Left/right 60/40 · Top/bottom 50/50").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_result_light.png")
    }

    @Test
    fun `a side whose edges were unclear says so and isn't graded`() {
        val clean = app.slabless.data.grading.StoredCloseUps.of(
            app.slabless.grading.CardFace.entries.flatMap { f -> app.slabless.grading.CardCorner.entries.map { f to it } }
                .associateWith { app.slabless.grading.FlawMap(emptyList(), 0.0) },
        ).encode()
        val entity = PreGradeEntity(
            id = 1, imageKey = "k", createdAt = 1_790_000_000_000, frontLeft = 330, frontRight = 170, frontTop = 300, frontBottom = 230,
            backLeft = 310, backRight = 320, backTop = 350, backBottom = 370, hasBack = true, closeUps = clean,
            frontOutlineViews = 12, frontOutlineAgree = 4,
        )
        val ui = PreGradeResultUi(
            PreGradeWithCard(entity, card = null),
            SideUi(
                app.slabless.data.grading.SideImage(File("front.jpg"), app.slabless.grading.CardGeometry.MARGIN_PX),
                Centering(3.3, 1.7, 3.0, 2.3, 1.0),
                android.graphics.Bitmap.createBitmap(
                    app.slabless.grading.CardGeometry.FRAMED_WIDTH_PX, app.slabless.grading.CardGeometry.FRAMED_HEIGHT_PX,
                    android.graphics.Bitmap.Config.ARGB_8888,
                ).asImageBitmap(),
                edgesUnclear = app.slabless.grading.OutlineCheck(12, 4),
            ),
            SideUi(null, Centering(3.1, 3.2, 3.5, 3.7, 1.0)),
            estimate = app.slabless.data.grading.estimateOf(entity),
        )
        compose.setContent {
            SlablessTheme(catalog.default.dark!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) { PreGradeResultContent(ui) }
            }
        }
        // the front's 66/34 isn't held against the card: centering comes from the back alone
        compose.onNodeWithText("Front centering isn't included", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Centering: 10").assertIsDisplayed()
        compose.onNodeWithText("only 4 of 12 views agreed", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Front").assertIsDisplayed() // no grade next to the front's title
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_edges_unclear_dark.png")
        // tapping the front's picture opens it full screen
        compose.onNodeWithText("Tap to zoom").performScrollTo().performClick()
        compose.onNodeWithText("Pinch or double-tap to zoom, drag to look around.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithText("Pinch or double-tap to zoom, drag to look around.").assertDoesNotExist()
        // the front's corner crops are cut from that doubtful outline, and say so
        compose.onAllNodesWithText("Show close-ups")[0].performScrollTo().performClick()
        compose.onAllNodesWithText(app.slabless.grading.ReportContent.CROPS_MAY_BE_OFF)[0].performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `result shows the estimated grade, sub-grades and findings of a detailed check`() {
        val closeUps = app.slabless.data.grading.StoredCloseUps.of(
            mapOf(
                (app.slabless.grading.CardFace.BACK to app.slabless.grading.CardCorner.TOP_RIGHT) to
                    app.slabless.grading.FlawMap(listOf(app.slabless.grading.FlawMark(app.slabless.grading.MarkKind.PERSISTENT, 0.3, 0.3, 1.5, 1.5, 1.7)), 0.0),
            ) + app.slabless.grading.CardCorner.entries.filter { it != app.slabless.grading.CardCorner.TOP_RIGHT }
                .associate { (app.slabless.grading.CardFace.BACK to it) to app.slabless.grading.FlawMap(emptyList(), 0.0) } +
                app.slabless.grading.CardCorner.entries.associate { (app.slabless.grading.CardFace.FRONT to it) to app.slabless.grading.FlawMap(emptyList(), 0.0) },
        ).encode()
        val entity = PreGradeEntity(
            id = 1, imageKey = "k", createdAt = 1_790_000_000_000, frontLeft = 250, frontRight = 250, frontTop = 300, frontBottom = 230,
            backLeft = 310, backRight = 320, backTop = 350, backBottom = 370, hasBack = true, closeUps = closeUps,
        )
        val ui = PreGradeResultUi(
            PreGradeWithCard(entity, card = null),
            SideUi(null, Centering(2.5, 2.5, 3.0, 2.3, 1.0)),
            SideUi(
                app.slabless.data.grading.SideImage(File("back.jpg"), app.slabless.grading.CardGeometry.MARGIN_PX), Centering(3.1, 3.2, 3.5, 3.7, 1.0),
                android.graphics.Bitmap.createBitmap(
                    app.slabless.grading.CardGeometry.FRAMED_WIDTH_PX, app.slabless.grading.CardGeometry.FRAMED_HEIGHT_PX,
                    android.graphics.Bitmap.Config.ARGB_8888,
                ).asImageBitmap(),
            ),
            estimate = app.slabless.data.grading.estimateOf(entity),
        )
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) { PreGradeResultContent(ui) }
            }
        }
        compose.onNodeWithText("8–9").assertIsDisplayed()
        compose.onNodeWithText("Most likely 8").assertIsDisplayed()
        compose.onNodeWithText("What's holding it back").assertDoesNotExist() // each reason is in its section
        compose.onNodeWithContentDescription("Corners: 8").assertIsDisplayed()
        compose.onNodeWithContentDescription("Surface: not checked").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_estimate_light.png")
        // tapping the reason jumps to its finding
        compose.onNodeWithText("Back top right corner", substring = true).performScrollTo()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_corner_reason_light.png")
        compose.onNodeWithText("Back top right corner", substring = true).performClick()
        compose.onNodeWithText("Back · top right corner").assertIsDisplayed()
    }

    @Test
    fun `the result says what the estimate covers and offers adding and dismissing flaws`() {
        val closeUps = app.slabless.data.grading.StoredCloseUps.of(
            app.slabless.grading.CardCorner.entries.associate {
                (app.slabless.grading.CardFace.FRONT to it) to app.slabless.grading.FlawMap(
                    if (it == app.slabless.grading.CardCorner.TOP_LEFT) listOf(app.slabless.grading.FlawMark(app.slabless.grading.MarkKind.PERSISTENT, 0.3, 0.3, 1.5, 1.5, 2.4, 43.0)) else emptyList(), 0.0,
                )
            },
        ).encode()
        val entity = PreGradeEntity(id = 1, imageKey = "k", createdAt = 1_790_000_000_000, frontLeft = 250, frontRight = 250, frontTop = 250, frontBottom = 250, closeUps = closeUps)
        val ui = PreGradeResultUi(
            PreGradeWithCard(entity, card = null), SideUi(null, Centering(2.5, 2.5, 2.5, 2.5, 1.0)), null,
            estimate = app.slabless.data.grading.estimateOf(entity),
        )
        val events = mutableListOf<String>()
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    PreGradeResultContent(ui, actions = ResultActions(onAddFlaw = { events += "add" }, onNotAFlaw = { events += "dismiss ${it.corner}" }))
                }
            }
        }
        compose.onNodeWithText("Based on centering, corners and edges only", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Add a flaw").performScrollTo().performClick()
        compose.onNodeWithText("Not a flaw").performScrollTo().performClick()
        assertThat(events).containsExactly("add", "dismiss TOP_LEFT").inOrder()
    }

    @Test
    fun `adding a flaw needs a spot and a kind`() {
        var ui by androidx.compose.runtime.mutableStateOf(AddFlawUi())
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    AddFlawContent(ui, onType = { ui = ui.copy(type = it) }, onSeverity = { ui = ui.copy(severity = it) })
                }
            }
        }
        compose.onNodeWithText("Add flaw").assertIsNotEnabled()
        ui = ui.copy(spot = 30.0 to 40.0)
        compose.onNodeWithText("Scratch").performClick()
        compose.onNodeWithText("Clear").performClick()
        compose.onNodeWithText("This holds it to 6.").assertIsDisplayed()
        compose.onNodeWithText("Add flaw").assertIsEnabled()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_add_flaw_light.png")
    }

    @Test
    fun `adjust screen nudges the selected line and shows the new centering`() {
        val start = app.slabless.grading.EdgeLines.of(Centering(3.6, 2.4, 3.0, 3.0, 1.0), app.slabless.grading.CardGeometry.MARGIN_PX)
        var ui by androidx.compose.runtime.mutableStateOf(AdjustUi(null, start, start, app.slabless.grading.EdgeLine.INNER_LEFT))
        var saved = false
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    AdjustContent(
                        ui,
                        onPick = { _, _, _ -> null },
                        onNudge = { d -> ui = ui.copy(lines = ui.lines.moved(ui.selected, ui.lines[ui.selected] + d)) },
                        onSave = { saved = true },
                    )
                }
            }
        }
        compose.onNodeWithText("Border, left").assertIsDisplayed()
        compose.onNodeWithText("Left/right 60/40 · Top/bottom 50/50").assertExists()
        repeat(6) { compose.onNodeWithContentDescription("Move left 0.1 mm").performClick() }
        compose.onNodeWithText("Left/right 56/44 · Top/bottom 50/50").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_adjust_light.png")
        compose.onNodeWithText("Save").performScrollTo().performClick()
        assertThat(saved).isTrue()
    }

    @Test
    fun `grades list`() {
        val opened = mutableListOf<Long>()
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    GradesContent(
                        listOf(PreGradeListItem(7, "Leafling", 1_790_000_000_000, null, "Front 60/40 · 50/50", "8–9")),
                        onNew = {}, onOpen = { opened += it },
                    )
                }
            }
        }
        compose.onNodeWithText("8–9").assertIsDisplayed()
        compose.onNodeWithText("Leafling").performClick()
        assertThat(opened).containsExactly(7L)
        assertThat(ratioText(41.6)).isEqualTo("58/42")
    }

    @Test
    fun `grades search filters the list, says how many match and when nothing does`() {
        fun row(id: Long, name: String, set: String, number: String, range: String, reason: String) = PreGradeListItem(
            id, name, 1_790_000_000_000 - id * 86_400_000, null, "Front 52/48 · 50/50", range,
            searchText = GradeSearch.haystack(name, set, number, range, reason),
        )
        val items = listOf(
            row(1, "Voltwing ex", "Ember Crown", "089/197", "8–9", "Light whitening, top-left corner"),
            row(2, "Stormcrest", "Night Lantern", "150/198", "7–8", "Centering 60/40 left to right"),
            row(3, "Mossling", "Verdant Path", "007/098", "6–7", "A crease line across the border"),
            row(4, "Quillfox", "Verdant Path", "061/098", "9–10", "Nothing holding it back"),
        )
        compose.setContent {
            SlablessTheme(catalog.default.dark!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    GradesContent(items, onNew = {}, onOpen = {}, initialQuery = "verdant")
                }
            }
        }
        compose.onNodeWithText("2 of 4 pre-grades").assertIsDisplayed()
        compose.onNodeWithText("Mossling").assertIsDisplayed()
        compose.onNodeWithText("Voltwing ex").assertDoesNotExist()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_grades_search_dark.png")
        compose.onNodeWithContentDescription("Search your pre-grades").performTextReplacement("crease")
        compose.onNodeWithText("1 of 4 pre-grades").assertIsDisplayed()
        compose.onNodeWithContentDescription("Search your pre-grades").performTextReplacement("sparkle")
        compose.onNodeWithText("No pre-grades match “sparkle”").assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.onNodeWithText("Voltwing ex").assertIsDisplayed()
    }

    @Test
    fun `grades list shows analysing, new and failed pre-grades`() {
        val opened = mutableListOf<String>()
        compose.setContent {
            SlablessTheme(catalog.default.dark!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    GradesContent(
                        listOf(
                            PreGradeListItem(9, "Pre-grade", 1_790_000_000_000, null, "", null, status = PreGradeStatus.ANALYSING, progress = "Close-ups 5 of 8 · about 1 min left"),
                            PreGradeListItem(8, "Leafling", 1_789_990_000_000, null, "Front 52/48 · 50/50", "8–9", isNew = true, needsCard = true),
                            PreGradeListItem(7, "Pre-grade", 1_789_900_000_000, null, "", null, status = PreGradeStatus.FAILED),
                        ),
                        onNew = {}, onOpen = { opened += "result $it" }, onOpenAnalysis = { opened += "analysis $it" },
                        onRetry = { opened += "retry $it" }, onDelete = { opened += "delete $it" },
                    )
                }
            }
        }
        compose.onNodeWithText("Analysing…").assertIsDisplayed()
        compose.onNodeWithText("Close-ups 5 of 8").assertIsDisplayed()
        compose.onNodeWithText("about 1 min left").assertIsDisplayed()
        compose.onNodeWithContentDescription("New result").assertIsDisplayed()
        compose.onNodeWithText("Pick your card").assertIsDisplayed()
        compose.onNodeWithText("Couldn't finish").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_grades_background_dark.png")
        compose.onNodeWithText("Analysing…").performClick()
        compose.onNodeWithText("Leafling").performClick()
        compose.onNodeWithText("Try again").performClick()
        assertThat(opened).containsExactly("analysis 9", "result 8", "retry 7").inOrder()
    }

    @Test
    fun `analysing in the background shows its steps, and a failed one offers try again`() {
        var ui by androidx.compose.runtime.mutableStateOf(
            AnalysingUi(PreGradeStatus.ANALYSING, done = 5, total = 8, closeUpsPerSide = listOf(app.slabless.grading.CardFace.FRONT to 4, app.slabless.grading.CardFace.BACK to 4), hasBack = true, minutesLeft = 1),
        )
        val events = mutableListOf<String>()
        compose.setContent {
            SlablessTheme(catalog.default.dark!!) {
                Box(Modifier.background(SlablessTheme.colors.background)) {
                    PreGradeAnalysingContent(ui, onDone = { events += "done" }, onRetry = { events += "retry" }, onDelete = { events += "delete" })
                }
            }
        }
        compose.onNodeWithText("Analysing in the background").assertIsDisplayed()
        compose.onNodeWithText("Front · 4 close-ups").assertIsDisplayed()
        compose.onNodeWithText("Close-ups lined up: 5 of 8").assertIsDisplayed()
        compose.onNodeWithText("about 1 min left").assertIsDisplayed()
        compose.onNodeWithText("Card found, centering measured (both sides)").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_analysing_dark.png")
        compose.onNodeWithText("Stay and watch").performClick()
        compose.onNodeWithText("The result opens here as soon as it's ready.").assertIsDisplayed()

        ui = ui.copy(status = PreGradeStatus.FAILED)
        compose.onNodeWithText("Couldn't finish").assertIsDisplayed()
        compose.onNodeWithText("Try again").performScrollTo().performClick()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_analysis_failed_dark.png")
        assertThat(events).containsExactly("retry")
    }

    @Test
    fun `the notification question explains before Android asks`() {
        val events = mutableListOf<String>()
        compose.setContent {
            SlablessTheme(catalog.default.light!!) {
                Box(Modifier.background(SlablessTheme.colors.surface)) {
                    NotificationAskContent(onAllow = { events += "allow" }, onNotNow = { events += "not now" })
                }
            }
        }
        compose.onNodeWithText("Get a notification when it's ready?").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/pregrade_notification_ask_light.png")
        compose.onNodeWithText("Allow notifications").performClick()
        compose.onNodeWithText("Not now").performClick()
        assertThat(events).containsExactly("allow", "not now").inOrder()
    }
}
