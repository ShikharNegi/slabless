package app.slabless.ui.grades

import app.slabless.data.db.entity.PreGradeEntity
import app.slabless.data.grading.CardLink
import app.slabless.data.grading.PreGradeCardLinker
import java.io.File
import app.slabless.ui.components.ControlShape

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.contentDescription
import app.slabless.data.grading.StoredUserEdits
import app.slabless.grading.CardCorner
import app.slabless.grading.DismissedMark
import app.slabless.grading.FlawPlace
import app.slabless.grading.UserFlaw
import app.slabless.grading.UserFlaws
import app.slabless.grading.UserFlawPicture
import androidx.compose.material.icons.filled.Add
import app.slabless.grading.CardFace
import app.slabless.grading.GradeCategory
import app.slabless.grading.GradeEstimate
import app.slabless.grading.GradeEstimator
import app.slabless.grading.GradeReason
import app.slabless.grading.OutlineCheck
import app.slabless.grading.ReportContent
import app.slabless.grading.ReportFinding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import android.widget.Toast
import app.slabless.ui.grades.share.PreGradeReport
import app.slabless.ui.grades.share.PreGradeSharer
import app.slabless.ui.grades.share.ShareFormat
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Info
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.background
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import app.slabless.theme.mono
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.slabless.grading.EdgeLines
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import app.slabless.data.db.dao.PreGradeWithCard
import app.slabless.data.grading.PreGradeNotifications
import app.slabless.data.grading.PreGradeRepository
import app.slabless.data.grading.SideImage
import app.slabless.data.grading.closeUpCorners
import app.slabless.data.grading.backCentering
import app.slabless.data.grading.edgesUnclear
import app.slabless.data.grading.frontCentering
import app.slabless.data.grading.frontCenteringGraded
import app.slabless.data.grading.frontLayoutInUse
import app.slabless.data.db.entity.FrontLayout
import app.slabless.grading.Centering
import app.slabless.theme.SlablessTheme
import app.slabless.ui.components.CardShape
import app.slabless.ui.components.EmptyState
import app.slabless.ui.components.SlablessCard
import app.slabless.ui.components.SlablessIcons
import app.slabless.ui.navigation.PreGradeResultRoute
import app.slabless.data.grading.StoredSurface
import app.slabless.grading.SurfaceAnswer
import app.slabless.grading.SurfaceVerdict
import app.slabless.grading.RememberedSpots
import app.slabless.data.grading.RememberedSpotsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything the result screen shows for one side. */
/** [edgesUnclear]: set when the outline check doubted this side's centering (it isn't in the estimate). */
data class SideUi(
    val image: SideImage?,
    /** The borders as measured (the lines drawn on the picture). */
    val centering: Centering?,
    val bitmap: ImageBitmap? = null,
    val edgesUnclear: OutlineCheck? = null,
    /** The centering the ratio and grade come from: [centering] against the e-Card template when [layout] says so. */
    val graded: Centering? = centering,
    val layout: LayoutNote? = null,
)

/** What the front's centering says about an e-Card layout (approved mockup, Dec 2026). */
enum class LayoutNote {
    /** Recognised (or chosen): the ratio allows for the e-Reader strip. */
    ECARD,
    /** Recognised, but the user chose to measure it as a usual card. */
    MEASURED_AS_USUAL,
}

data class PreGradeResultUi(
    val row: PreGradeWithCard,
    val front: SideUi,
    val back: SideUi?,
    /** Worked out from the stored measurements each time (see [estimateOf]); null without centering. */
    val estimate: GradeEstimate? = null,
    /** Flaws the user added by hand, and detected marks they said aren't flaws. */
    val userFlaws: List<UserFlaw> = emptyList(),
    val dismissed: List<DismissedMark> = emptyList(),
    /** The surface check's possible marks; null for pre-grades from before it. */
    val surface: SurfaceUi? = null,
    /** The front's views are still kept, so linking the card can still correct a full-art front's centering. */
    val centeringWaitsForCard: Boolean = false,
)

/** What the result page can ask for (kept apart so the page can be shown in tests without a ViewModel). */
class ResultActions(
    val onAddFlaw: () -> Unit = {},
    val onNotAFlaw: (DismissedMark) -> Unit = {},
    val onRestore: (DismissedMark) -> Unit = {},
    val onRemoveFlaw: (UserFlaw) -> Unit = {},
    /** An answer about one of the surface check's possible marks, or taking one back. */
    val onAnswer: (SurfaceAnswer) -> Unit = {},
    val onClearAnswer: (CardFace, Int) -> Unit = { _, _ -> },
    /** Open a side's picture full screen ([PictureViewer]); the page shows it itself unless a test listens. */
    val onZoom: (ZoomTarget) -> Unit = {},
    /** "Remember this spot?" → Remember: a back mark's spot, so later backs' marks there start as Seen before. */
    val onRememberSpot: (CardFace, Int) -> Unit = { _, _ -> },
    /** "Measure it as a usual card" / "Allow for the e-Reader strip" on the front's centering. */
    val onFrontLayout: (FrontLayout) -> Unit = {},
)

sealed interface PreGradeResultState {
    data object Loading : PreGradeResultState
    data object Missing : PreGradeResultState
    data class Loaded(val ui: PreGradeResultUi) : PreGradeResultState
}

@HiltViewModel
class PreGradeResultViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: PreGradeRepository,
    private val sharer: PreGradeSharer,
    notifications: PreGradeNotifications,
    private val linker: PreGradeCardLinker,
    private val spots: RememberedSpotsRepository,
) : ViewModel() {
    private val id = savedStateHandle.toRoute<PreGradeResultRoute>().id

    /** The Card section: the linked card and your copies of it, or a way to find it. */
    val link: StateFlow<CardLink?> = linker.observeLink(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The saved front picture of a pre-grade (shown small next to its copy). */
    fun photoOf(row: PreGradeEntity): File? = repository.sideImage(row, back = false)?.file

    val linkActions = LinkActions(
        onPick = { cardId -> viewModelScope.launch { linker.link(id, cardId) } },
        onAddToCollection = { viewModelScope.launch { linker.addToCollection(id) } },
        onChooseCopy = { itemId -> viewModelScope.launch { linker.chooseCopy(id, itemId) } },
    )

    init {
        // opened: no longer "NEW", and its "ready" notification has done its job
        viewModelScope.launch { repository.markSeen(id) }
        notifications.dismiss(id)
        // saved before layouts were recognised: look at the front picture once
        viewModelScope.launch { repository.checkLayout(id) }
    }

    val state: StateFlow<PreGradeResultState> = repository.observe(id).combine(spots.spots) { row, remembered -> row to remembered }.map { (row, remembered) ->
        // Decoded once per change, off the main thread, for the corner and edge close-ups.
        suspend fun bitmap(image: SideImage?): ImageBitmap? = image?.let {
            withContext(Dispatchers.IO) { BitmapFactory.decodeFile(it.file.absolutePath)?.asImageBitmap() }
        }
        if (row == null) {
            PreGradeResultState.Missing
        } else {
            val p = row.preGrade
            val edits = StoredUserEdits.decode(p.userEdits)
            val answers = edits.surfaceAnswers()
            val surface = StoredSurface.decode(p.surface)?.let { stored ->
                var number = 0
                val marks = CardFace.entries.flatMap { face ->
                    val side = stored.side(face) ?: return@flatMap emptyList()
                    side.marks().mapIndexed { i, m ->
                        val answer = answers.firstOrNull { it.face == face && it.mark == i }
                        val crops = withContext(Dispatchers.IO) {
                            repository.surfaceCrops(p, face, i).mapNotNull { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }
                        }
                        SurfaceMarkUi(
                            // "Seen before" marks go unnumbered: the numbers are for the marks to look at
                            if (answer?.remembered == true) 0 else ++number, face, i, m, side.frames, crops, answer,
                            seenOn = if (face == CardFace.BACK) RememberedSpots.matching(remembered, m)?.cards else null,
                        )
                    }
                }
                SurfaceUi(CardFace.entries.mapNotNull { f -> stored.side(f)?.let { f to it.uncheckedCells() } }.toMap(), marks)
            }
            PreGradeResultState.Loaded(
                PreGradeResultUi(
                    row = row,
                    front = repository.sideImage(p, back = false).let {
                        val inUse = p.frontLayoutInUse()
                        val note = when {
                            inUse == FrontLayout.ECARD -> LayoutNote.ECARD
                            p.frontLayout == FrontLayout.ECARD -> LayoutNote.MEASURED_AS_USUAL
                            else -> null
                        }
                        SideUi(it, p.frontCentering(), bitmap(it), p.edgesUnclear(CardFace.FRONT), p.frontCenteringGraded(), note)
                    },
                    back = if (p.hasBack) repository.sideImage(p, back = true).let { SideUi(it, p.backCentering(), bitmap(it), p.edgesUnclear(CardFace.BACK)) } else null,
                    estimate = repository.estimate(p),
                    userFlaws = edits.flaws(),
                    dismissed = edits.dismissedMarks(),
                    surface = surface,
                    centeringWaitsForCard = withContext(Dispatchers.IO) { repository.hasViews(p) },
                ),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PreGradeResultState.Loading)

    private val _sharing = kotlinx.coroutines.flow.MutableStateFlow(false)
    val sharing: StateFlow<Boolean> = _sharing

    /** Makes the image or PDF on the phone, then hands the share sheet's intent to [onReady]. */
    fun share(format: ShareFormat, onReady: (Intent) -> Unit, onError: () -> Unit) {
        val ui = (state.value as? PreGradeResultState.Loaded)?.ui ?: return
        if (_sharing.value) return
        _sharing.value = true
        viewModelScope.launch {
            val report = PreGradeReport.of(ui)
            runCatching { sharer.write(report, format) }
                .onSuccess { onReady(sharer.chooser(it, format, report.title)) }
                .onFailure { onError() }
            _sharing.value = false
        }
    }

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch { repository.delete(id); onDone() }
    }

    private fun surfaceMark(face: CardFace, mark: Int) = ((state.value as? PreGradeResultState.Loaded)?.ui?.surface)?.mark(face, mark)

    val actions = ResultActions(
        onNotAFlaw = { m -> viewModelScope.launch { repository.dismissMark(id, m) } },
        onRestore = { m -> viewModelScope.launch { repository.restoreMark(id, m) } },
        onRemoveFlaw = { f -> viewModelScope.launch { repository.removeFlaw(id, f) } },
        onAnswer = { a ->
            viewModelScope.launch {
                repository.answerSurfaceMark(id, a)
                // Not a flaw again on a remembered spot: counted for it (a new spot is only remembered when asked)
                val m = surfaceMark(a.face, a.mark)
                if (a.verdict == SurfaceVerdict.NOT_A_FLAW && m?.seenOn != null) spots.remember(m.mark)
            }
        },
        onRememberSpot = { face, mark -> surfaceMark(face, mark)?.let { m -> viewModelScope.launch { spots.remember(m.mark) } } },
        onClearAnswer = { face, mark -> viewModelScope.launch { repository.clearSurfaceAnswer(id, face, mark) } },
        onFrontLayout = { layout -> viewModelScope.launch { repository.setFrontLayout(id, layout) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreGradeResultScreen(
    onClose: () -> Unit,
    onAdjust: (back: Boolean) -> Unit,
    onAddFlaw: () -> Unit,
    /** Find the card by name or number, starting from [query] (what was read on it). */
    onFindCard: (query: String) -> Unit = {},
    onOpenCard: (cardId: String) -> Unit = {},
    /** A photo check's "Pre-grade it with a video" (of the linked card, if any). */
    onVideoCheck: (cardId: String?) -> Unit = {},
    viewModel: PreGradeResultViewModel = hiltViewModel(),
) {
    val colors = SlablessTheme.colors
    val state by viewModel.state.collectAsStateWithLifecycle()
    val link by viewModel.link.collectAsStateWithLifecycle()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var chooseShare by rememberSaveable { mutableStateOf(false) }
    val sharing by viewModel.sharing.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text("Pre-grade") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    if (state is PreGradeResultState.Loaded) {
                        IconButton(onClick = { chooseShare = true }, enabled = !sharing) { Icon(Icons.Filled.Share, contentDescription = "Share pre-grade") }
                    }
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Delete pre-grade") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background, titleContentColor = colors.text,
                    navigationIconContentColor = colors.text, actionIconContentColor = colors.text,
                ),
            )
        },
    ) { padding ->
        when (val s = state) {
            PreGradeResultState.Loading -> Unit
            PreGradeResultState.Missing -> EmptyState(SlablessIcons.Grade, "Not found", "This pre-grade was deleted.", Modifier.padding(padding))
            is PreGradeResultState.Loaded -> PreGradeResultContent(
                s.ui, Modifier.padding(padding), onAdjust,
                ResultActions(
                    onAddFlaw, viewModel.actions.onNotAFlaw, viewModel.actions.onRestore, viewModel.actions.onRemoveFlaw,
                    viewModel.actions.onAnswer, viewModel.actions.onClearAnswer,
                    onRememberSpot = viewModel.actions.onRememberSpot,
                    onFrontLayout = viewModel.actions.onFrontLayout,
                ),
                link = link,
                linkActions = LinkActions(
                    onPick = viewModel.linkActions.onPick,
                    onFind = { onFindCard(link?.searchQuery().orEmpty()) },
                    onOpenCard = onOpenCard,
                    onAddToCollection = viewModel.linkActions.onAddToCollection,
                    onChooseCopy = viewModel.linkActions.onChooseCopy,
                ),
                photoOf = viewModel::photoOf,
                onVideoCheck = { onVideoCheck(s.ui.row.card?.id) },
            )
        }
    }
    if (chooseShare) {
        ShareDialog(
            onDismiss = { chooseShare = false },
            onPick = { format ->
                chooseShare = false
                viewModel.share(
                    format,
                    onReady = { context.startActivity(it) },
                    onError = { Toast.makeText(context, "Couldn't make the file to share", Toast.LENGTH_SHORT).show() },
                )
            },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = colors.surface,
            title = { Text("Delete this pre-grade?", color = colors.text) },
            text = { Text("Its result and images are removed. Your cards are not affected.", color = colors.text) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; viewModel.delete(onClose) }) { Text("Delete", color = colors.warningText) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = colors.accentText) } },
        )
    }
}

/** Asks what to share; both are made on the phone. */
@Composable
fun ShareDialog(onDismiss: () -> Unit, onPick: (ShareFormat) -> Unit) {
    val colors = SlablessTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("Share pre-grade", color = colors.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ShareOption("Summary image", "One picture: card, estimate, sub-grades and main reasons.") { onPick(ShareFormat.IMAGE) }
                ShareOption("Full report (PDF)", "3 A4 pages: centering, corners, edges, findings and how it was estimated.") { onPick(ShareFormat.PDF) }
                Text(
                    "Made on your phone. Both say it's an estimate, not an official grade.",
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText, modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = colors.accentText) } },
    )
}

@Composable
private fun ShareOption(title: String, detail: String, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    Column(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = colors.accentText)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.text)
    }
}

/** Section anchors the sub-grade tiles and the reasons jump to. */
private object Anchor {
    const val CENTERING = "centering"
    const val CORNERS = "corners"
    const val EDGES = "edges"
    const val SURFACE = "surface"
    const val FINDINGS = "findings"
    fun of(category: GradeCategory) = when (category) {
        GradeCategory.CENTERING -> CENTERING
        GradeCategory.CORNERS -> CORNERS
        GradeCategory.EDGES -> EDGES
        GradeCategory.SURFACE -> SURFACE
    }
    fun finding(face: CardFace, spot: String) = "finding-${face.name}-$spot"
}

/** One flagged corner or edge under Findings, with the anchor its reason jumps to. */
private data class Finding(val r: ReportFinding, val anchor: String)

private fun findingsOf(e: GradeEstimate): List<Finding> =
    ReportContent.findings(e).map { Finding(it, Anchor.finding(it.face, (it.edge?.name ?: it.corner.name))) }

@Composable
fun PreGradeResultContent(
    ui: PreGradeResultUi,
    modifier: Modifier = Modifier,
    onAdjust: (back: Boolean) -> Unit = {},
    actions: ResultActions = ResultActions(),
    /** The Card section (at the end, or at the top while the user has to say which card it is); null while loading. */
    link: CardLink? = null,
    linkActions: LinkActions = LinkActions(),
    photoOf: (PreGradeEntity) -> File? = { null },
    onVideoCheck: () -> Unit = {},
) {
    val colors = SlablessTheme.colors
    val p = ui.row.preGrade
    val e = ui.estimate
    // a photo check (approved mockup): centering only; corners and edges to look at, not graded; no surface
    val photo = p.fromPhoto
    // a side's picture full screen (approved mockup), from the centering pictures, the corner/edge crops and Surface
    var zoom by remember { mutableStateOf<ZoomTarget?>(null) }
    val actions = remember(actions) {
        ResultActions(
            actions.onAddFlaw, actions.onNotAFlaw, actions.onRestore, actions.onRemoveFlaw, actions.onAnswer, actions.onClearAnswer,
            onZoom = { zoom = it; actions.onZoom(it) },
            onRememberSpot = actions.onRememberSpot,
            onFrontLayout = actions.onFrontLayout,
        )
    }
    zoom?.let { target ->
        val side = if (target.face == CardFace.BACK) ui.back else ui.front
        val bitmap = side?.bitmap
        val image = side?.image
        if (side != null && bitmap != null && image != null) {
            Dialog(
                onDismissRequest = { zoom = null },
                properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
            ) {
                PictureViewer(
                    bitmap, image.margin, target.face.label,
                    side.centering?.let { c -> "Border L %.1f · R %.1f · T %.1f · B %.1f mm".format(c.leftMm, c.rightMm, c.topMm, c.bottomMm) },
                    side.centering?.let { EdgeLines.of(it, image.margin) },
                    target, onClose = { zoom = null }, rings = target.rings,
                )
            }
        }
    }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val anchors = remember { mutableStateMapOf<String, Int>() }
    fun jump(key: String) {
        anchors[key]?.let { y -> scope.launch { scroll.animateScrollTo(y) } }
    }
    fun Modifier.anchor(key: String) = onGloballyPositioned { anchors[key] = it.positionInParent().y.toInt() }
    val findings = e?.let { findingsOf(it) }.orEmpty()
    val measured = remember(p.closeUps) { p.closeUpCorners() }
    val sides = listOfNotNull(CardFace.FRONT to ui.front, ui.back?.let { CardFace.BACK to it })

    Column(
        modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EstimateWarning(fromPhoto = photo)
        Column {
            Text(
                ui.row.card?.name ?: "Pre-grade",
                style = MaterialTheme.typography.headlineSmall, color = colors.text, modifier = Modifier.semantics { heading() },
            )
            Text(
                listOfNotNull(
                    ui.row.card?.setAndNumber(),
                    Instant.ofEpochMilli(p.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
                        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
            )
        }
        val needsCard = link?.status?.needsCard == true
        if (needsCard) CardLinkSection(link, linkActions, sharpensCentering = ui.centeringWaitsForCard)
        if (e == null) {
            Text(
                if (ui.front.centering != null && ui.front.edgesUnclear != null) ReportContent.NO_ESTIMATE_EDGES_UNCLEAR
                else "No estimate: the front's centering couldn't be measured.",
                style = MaterialTheme.typography.bodyMedium, color = colors.text,
            )
        } else if (photo) {
            PhotoEstimateCard(e, ui.front.graded, ui.back?.graded)
        } else {
            EstimateCard(e, sides.filter { it.second.edgesUnclear != null }.map { it.first }, ui.surface?.toCheck ?: 0) { jump(Anchor.SURFACE) }
            SubGradeTiles(e) { jump(Anchor.of(it)) }
        }

        SectionTitle("Centering", e?.categories?.get(GradeCategory.CENTERING), Modifier.anchor(Anchor.CENTERING))
        sides.forEach { (face, side) ->
            val grade = e?.takeIf { side.edgesUnclear == null }?.let { GradeEstimator.centeringGrade(side.graded ?: return@let null, face) }
            SideSection(face.label, side, grade, onZoom = { actions.onZoom(ZoomTarget(face)) }, onLayout = actions.onFrontLayout) { onAdjust(face == CardFace.BACK) }
        }

        val withPictures = sides.filter { it.second.bitmap != null }
        // why a corner or edge is below 10, under its grades; a tap shows its finding (or hand-added flaw)
        @Composable
        fun Reasons(category: GradeCategory, face: CardFace) {
            if (photo) return
            e?.reasons.orEmpty().filter { it.category == category && it.face == face }.forEach { r ->
                ReasonRow(r) {
                    val key = Anchor.finding(face, r.corner?.name ?: r.edge!!.name)
                    jump(if (anchors.containsKey(key)) key else Anchor.FINDINGS)
                }
            }
        }
        SectionTitle("Corners", e?.categories?.get(GradeCategory.CORNERS), Modifier.anchor(Anchor.CORNERS))
        val cornerGrades = e?.corners.orEmpty()
        FoldableSection(
            summary = when {
                photo -> PHOTO_NOT_GRADED
                cornerGrades.isEmpty() -> "Not checked up close (use the detailed check). Close-ups from the video:"
                cornerGrades.all { it.grade >= 10 } -> "Nothing flagged on any corner."
                else -> null
            },
            startOpen = cornerGrades.isEmpty() || cornerGrades.any { it.grade < 10 },
            enabled = withPictures.isNotEmpty(),
        ) {
            withPictures.forEach { (face, side) ->
                SlablessCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${face.label} corners", style = MaterialTheme.typography.labelLarge, color = colors.mutedText)
                        // after a detailed check, corners whose close-up couldn't be lined up show "–"
                        val labels = ReportContent.cornerGrades(face, cornerGrades, measured)
                        CornerCrops(side.bitmap!!, side.image!!.margin, face.label, grades = labels.grades) { actions.onZoom(ZoomTarget(face, it, CORNER_ZOOM)) }
                        Reasons(GradeCategory.CORNERS, face)
                        if (side.edgesUnclear != null) CropsMayBeOff()
                        val missing = labels.missing
                        if (missing.isNotEmpty()) {
                            Text(
                                "Not checked up close: ${missing.joinToString { it.label.lowercase() }}. The close-up couldn't be lined up " +
                                    "(the card's edge wasn't clear against the table), so it isn't part of the estimate.",
                                style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                            )
                        }
                    }
                }
            }
        }

        sides.filter { it.second.bitmap == null }.forEach { (face, _) -> Reasons(GradeCategory.CORNERS, face) }

        SectionTitle("Edges", e?.categories?.get(GradeCategory.EDGES), Modifier.anchor(Anchor.EDGES))
        val edgeGrades = e?.edges.orEmpty()
        FoldableSection(
            summary = when {
                photo -> PHOTO_NOT_GRADED
                edgeGrades.isEmpty() -> "Not checked up close (use the detailed check). Strips from the video:"
                edgeGrades.all { it.grade >= 10 } -> "Nothing flagged on any edge."
                else -> null
            },
            startOpen = edgeGrades.isEmpty() || edgeGrades.any { it.grade < 10 },
            enabled = withPictures.isNotEmpty(),
        ) {
            withPictures.forEach { (face, side) ->
                SlablessCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${face.label} edges", style = MaterialTheme.typography.labelLarge, color = colors.mutedText)
                        EdgeStrips(side.bitmap!!, side.image!!.margin, face.label, grades = edgeGrades.filter { it.face == face }.associate { it.edge to it.grade }) {
                            actions.onZoom(ZoomTarget(face, it, EDGE_ZOOM))
                        }
                        Reasons(GradeCategory.EDGES, face)
                        if (side.edgesUnclear != null) CropsMayBeOff()
                    }
                }
            }
        }
        sides.filter { it.second.bitmap == null }.forEach { (face, _) -> Reasons(GradeCategory.EDGES, face) }

        if (!photo) FullCheckSections(ui, e, findings, actions) { key -> Modifier.anchor(key) }

        if (!needsCard) link?.let { CardLinkSection(it, linkActions, photoOf = photoOf) }
        if (photo) {
            Button(
                onClick = onVideoCheck,
                shape = ControlShape,
                colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(top = 8.dp),
            ) { Text("Pre-grade it with a video") }
        }
    }
}

/** Surface and Findings: only a video check has them (a photo can't show what changes with the light). */
@Composable
private fun FullCheckSections(
    ui: PreGradeResultUi,
    e: GradeEstimate?,
    findings: List<Finding>,
    actions: ResultActions,
    anchor: (String) -> Modifier,
) {
    val colors = SlablessTheme.colors
    run {
        SurfaceSection(ui, e?.categories?.get(GradeCategory.SURFACE), actions, anchor(Anchor.SURFACE))

        SectionTitle("Findings", null, anchor(Anchor.FINDINGS))
        if (findings.isEmpty() && ui.userFlaws.isEmpty()) {
            Text(
                if (e?.corners.isNullOrEmpty()) "Findings come from the detailed check's close-ups, and from flaws you add." else "No flaws found in the close-ups.",
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText,
            )
        }
        ui.userFlaws.forEach { f ->
            val side = if (f.face == CardFace.FRONT) ui.front else ui.back
            UserFlawRow(f, side) { actions.onRemoveFlaw(f) }
        }
        findings.forEach { f ->
            val side = if (f.r.face == CardFace.FRONT) ui.front else ui.back
            FindingRow(f.r, side, anchor(f.anchor)) { actions.onNotAFlaw(DismissedMark.of(f.r.face, f.r.corner, f.r.mark)) }
        }
        if (ui.dismissed.isNotEmpty()) {
            Text("Marked as not a flaw", style = MaterialTheme.typography.titleSmall, color = colors.text, modifier = Modifier.padding(top = 4.dp))
            ui.dismissed.forEach { d ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${d.face.label}, ${d.corner.label.lowercase()} close-up: mark %.1f mm across, %.1f mm down".format(d.xMm, d.yMm),
                        style = MaterialTheme.typography.bodySmall, color = colors.mutedText, modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { actions.onRestore(d) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Restore", color = colors.accentText) }
                }
            }
        }
    }
}

private const val PHOTO_NOT_GRADED =
    "To look at yourself: from one photo, whitening and glare look alike, so these aren't graded. A video check grades them."

/** A photo check's estimate (approved mockup): the centering grade on a slab label, no overall grade. */
@Composable
private fun PhotoEstimateCard(e: GradeEstimate, front: Centering?, back: Centering?) {
    val colors = SlablessTheme.colors
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = colors.surface, border = BorderStroke(2.dp, colors.accent)) {
        Column {
            Row(Modifier.fillMaxWidth().background(colors.primary).padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Centering from a photo", style = MaterialTheme.typography.labelLarge, color = colors.onPrimary, modifier = Modifier.weight(1f))
                Text("1–10 scale", style = MaterialTheme.typography.bodySmall, color = colors.onPrimary)
            }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(
                        "${e.likely}",
                        style = MaterialTheme.typography.displayMedium.mono().copy(fontWeight = FontWeight.SemiBold, fontSize = 56.sp, lineHeight = 64.sp),
                        color = colors.text,
                        modifier = Modifier.semantics { contentDescription = "Centering grade ${e.likely}" },
                    )
                    Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            listOfNotNull(
                                front?.let { "Front ${ratioText(it.leftRightPercent)}" },
                                back?.let { "Back ${ratioText(it.leftRightPercent)}" },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = colors.text,
                        )
                        Text("Confidence low: one photo per side", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                    }
                }
            }
            HorizontalDivider(color = colors.border)
            Text(
                "No overall grade: corners, edges and surface can't be graded from a photo. A video check grades all four.",
                style = MaterialTheme.typography.bodyMedium, color = colors.mutedText, modifier = Modifier.padding(16.dp),
            )
        }
    }
}

/** What to search for when finding the card by hand: the linked card, else what was read on it. */
fun CardLink.searchQuery(): String = card?.let { "${it.name} ${it.number}" }
    ?: listOfNotNull(reading?.name?.let(app.slabless.scan.CardNameGuesser::tidy), reading?.collectorNumber?.toString()).joinToString(" ")

/** Under the crops of a side whose outline the views didn't agree on: they're cut from that outline. */
@Composable
private fun CropsMayBeOff() {
    Text(
        ReportContent.CROPS_MAY_BE_OFF,
        style = MaterialTheme.typography.bodySmall, color = SlablessTheme.colors.text,
    )
}

@Composable
private fun SectionTitle(title: String, grade: Int?, modifier: Modifier = Modifier) {
    val colors = SlablessTheme.colors
    Row(modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = colors.text, modifier = Modifier.weight(1f).semantics { heading() })
        grade?.let { Text("$it", style = MaterialTheme.typography.titleLarge.mono(), color = colors.text) }
    }
}

/** A section with nothing flagged folds to one line ([summary]) the user can open. */
@Composable
private fun FoldableSection(summary: String?, startOpen: Boolean, enabled: Boolean, content: @Composable () -> Unit) {
    val colors = SlablessTheme.colors
    var open by rememberSaveable { mutableStateOf(startOpen) }
    summary?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.mutedText) }
    if (!enabled) return
    if (!startOpen) {
        TextButton(onClick = { open = !open }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(if (open) "Hide close-ups" else "Show close-ups", color = colors.accentText)
        }
    }
    if (open) content()
}

@Composable
private fun EstimateCard(e: GradeEstimate, doubtful: List<CardFace>, toCheck: Int, onSurface: () -> Unit) {
    val colors = SlablessTheme.colors
    val range = ReportContent.range(e)
    // A big slab label: the accent frame and a filled strip, like the label on a graded card's case.
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = colors.surface, border = BorderStroke(2.dp, colors.accent)) {
      Column {
        Row(Modifier.fillMaxWidth().background(colors.primary).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text("Estimated grade", style = MaterialTheme.typography.labelLarge, color = colors.onPrimary, modifier = Modifier.weight(1f))
            Text("1–10 scale", style = MaterialTheme.typography.bodySmall, color = colors.onPrimary)
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                range,
                style = MaterialTheme.typography.displayMedium.mono().copy(fontWeight = FontWeight.SemiBold, fontSize = 56.sp, lineHeight = 64.sp),
                color = colors.text,
                modifier = Modifier.semantics { contentDescription = "Estimated grade ${e.low} to ${e.high}" },
            )
            Text("Most likely ${e.likely}", style = MaterialTheme.typography.titleMedium, color = colors.text)
            Text("Confidence ${e.confidence.label.lowercase()}", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
            ReportContent.centeringLeftOut(doubtful, e)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.text) }
            if (toCheck > 0) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = "Show") { onSurface() },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Surface: $toCheck possible ${if (toCheck == 1) "mark" else "marks"} to check",
                            style = MaterialTheme.typography.titleSmall, color = colors.text,
                        )
                        Text(
                            "Surface counts as ${GradeEstimator.SURFACE_CHECKED} until you check ${if (toCheck == 1) "it" else "them"}.",
                            style = MaterialTheme.typography.bodySmall, color = colors.text,
                        )
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.mutedText)
                }
            }
            ReportContent.scopeNote(e)?.let { note ->
                Text(
                    "$note You can add them under Surface.",
                    style = MaterialTheme.typography.bodySmall, color = colors.text,
                )
            }
            if (e.reasons.isEmpty()) Text("Nothing flagged.", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
        }
      }
    }
}

/** One line of why a corner or edge isn't a 10. */
@Composable
private fun ReasonRow(r: GradeReason, onClick: () -> Unit) {
    val colors = SlablessTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = "Show") { onClick() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("${r.grade}", style = MaterialTheme.typography.bodyMedium.mono().copy(fontWeight = FontWeight.Medium), color = colors.text)
        Text(r.text, style = MaterialTheme.typography.bodyMedium, color = colors.text, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.mutedText)
    }
}

@Composable
private fun SubGradeTiles(e: GradeEstimate, onTile: (GradeCategory) -> Unit) {
    val colors = SlablessTheme.colors
    // equal heights, whether or not a tile has the extra "Not checked" line
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GradeCategory.entries.forEach { c ->
            val grade = e.categories[c]
            Surface(
                onClick = { onTile(c) },
                shape = RoundedCornerShape(10.dp), color = Color.Transparent, border = BorderStroke(1.dp, colors.border),
                modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 72.dp)
                    .semantics { contentDescription = "${c.label}: ${grade?.toString() ?: "not checked"}" },
            ) {
                Column(Modifier.padding(10.dp)) {
                    Text(c.label, style = MaterialTheme.typography.labelSmall, color = colors.mutedText, maxLines = 1)
                    Text(grade?.toString() ?: "–", style = MaterialTheme.typography.headlineSmall.mono().copy(fontWeight = FontWeight.Medium), color = colors.text)
                    if (grade == null) Text("Not checked", style = MaterialTheme.typography.labelSmall, color = colors.mutedText, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun FindingRow(f: ReportFinding, side: SideUi?, modifier: Modifier = Modifier, onNotAFlaw: () -> Unit) {
    val colors = SlablessTheme.colors
    SlablessCard(modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val bitmap = side?.bitmap
            val image = side?.image
            if (bitmap != null && image != null) {
                val (spot, crop) = GradeEstimator.markInPicture(f.corner, f.mark, image.margin)
                FindingCrop(bitmap, crop, spot, image.margin, Modifier.width(88.dp).semantics { contentDescription = "Close-up of ${f.title}" })
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(f.title, style = MaterialTheme.typography.titleSmall, color = colors.text)
                Text(f.description, style = MaterialTheme.typography.bodySmall, color = colors.text)
                Text(
                    f.measurements,
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
                TextButton(onClick = onNotAFlaw, modifier = Modifier.heightIn(min = 48.dp)) { Text("Not a flaw", color = colors.accentText) }
            }
        }
    }
}

/** A flaw the user added: where it is on the picture, what it is, and a way to take it back. */
@Composable
private fun UserFlawRow(f: UserFlaw, side: SideUi?, onRemove: () -> Unit) {
    val colors = SlablessTheme.colors
    SlablessCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val bitmap = side?.bitmap
            val image = side?.image
            if (bitmap != null && image != null) {
                val (spot, crop) = UserFlawPicture.around(f, image.margin)
                FindingCrop(bitmap, crop, spot, image.margin, Modifier.width(88.dp).semantics { contentDescription = "Where you marked it" })
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val where = when (val p = UserFlaws.place(f)) {
                    is FlawPlace.Corner -> "${p.corner.label.lowercase()} corner"
                    is FlawPlace.Edge -> "${p.edge.label.lowercase()} edge"
                    FlawPlace.Surface -> "surface"
                }
                Text("${f.face.label} · $where", style = MaterialTheme.typography.titleSmall, color = colors.text)
                Text("${f.severity.label} ${f.type.label.lowercase()} · added by you", style = MaterialTheme.typography.bodySmall, color = colors.text)
                Text("Holds it to ${UserFlaws.grade(f.type, f.severity)}", style = MaterialTheme.typography.bodySmall, color = colors.mutedText)
                TextButton(onClick = onRemove, modifier = Modifier.heightIn(min = 48.dp)) { Text("Remove", color = colors.accentText) }
            }
        }
    }
}

/** Shown on every pre-grade result. */
@Composable
fun EstimateWarning(fromPhoto: Boolean = false) {
    val colors = SlablessTheme.colors
    Surface(shape = CardShape, color = colors.surface, border = BorderStroke(1.dp, colors.warning)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = colors.warning)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(ReportContent.WARNING_TITLE, style = MaterialTheme.typography.titleSmall, color = colors.warningText)
                Text(if (fromPhoto) ReportContent.WARNING_TEXT_PHOTO else ReportContent.WARNING_TEXT, style = MaterialTheme.typography.bodySmall, color = colors.text)
            }
        }
    }
}

@Composable
private fun SideSection(title: String, side: SideUi, grade: Int?, onZoom: () -> Unit, onLayout: (FrontLayout) -> Unit, onAdjust: () -> Unit) {
    val colors = SlablessTheme.colors
    SlablessCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(grade?.let { "$title · $it" } ?: title, style = MaterialTheme.typography.titleMedium, color = colors.text, modifier = Modifier.semantics { heading() })
            side.edgesUnclear?.takeIf { side.centering != null }?.let { check ->
                Surface(shape = CardShape, color = colors.surface, border = BorderStroke(1.dp, colors.warning)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = colors.warning)
                        Spacer(Modifier.width(10.dp))
                        Text(ReportContent.edgesUnclear(check), style = MaterialTheme.typography.bodySmall, color = colors.text)
                    }
                }
            }
            CenteringView(
                side.image, side.centering, Modifier.fillMaxWidth(0.8f).align(Alignment.CenterHorizontally),
                onZoom = onZoom.takeIf { side.bitmap != null },
            )
            val c = side.centering
            if (c == null) {
                Text("Centering couldn't be measured.", style = MaterialTheme.typography.bodyMedium, color = colors.mutedText)
            } else {
                Text("Centering", style = MaterialTheme.typography.labelLarge, color = colors.mutedText)
                val g = side.graded ?: c
                Text(
                    "Left/right ${ratioText(g.leftRightPercent)} · Top/bottom ${ratioText(g.topBottomPercent)}",
                    style = MaterialTheme.typography.titleMedium, color = colors.text,
                )
                side.layout?.let { LayoutNoteBox(it, onLayout) }
                Text(
                    (if (side.layout == LayoutNote.ECARD) "Borders as measured" else "Borders") +
                        ": left %.1f mm · right %.1f mm · top %.1f mm · bottom %.1f mm".format(c.leftMm, c.rightMm, c.topMm, c.bottomMm),
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
                Text(
                    "Dashed lines: card edge. Solid lines: where the border ends.",
                    style = MaterialTheme.typography.bodySmall, color = colors.mutedText,
                )
            }
            if (side.image != null && c != null) {
                OutlinedButton(shape = ControlShape, onClick = onAdjust, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Edit, contentDescription = null, tint = colors.accentText)
                    Spacer(Modifier.width(8.dp))
                    Text("Adjust lines", color = colors.accentText)
                }
            }
        }
    }
}

/** The e-Card note under the front's ratio (approved mockup), with the switch between the two ways of measuring. */
@Composable
private fun LayoutNoteBox(note: LayoutNote, onLayout: (FrontLayout) -> Unit) {
    val colors = SlablessTheme.colors
    val ecard = note == LayoutNote.ECARD
    Surface(shape = ControlShape, color = colors.background, border = BorderStroke(1.dp, colors.border)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.Info, contentDescription = null, tint = colors.text, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (ecard) ReportContent.ECARD_TITLE else ReportContent.USUAL_TITLE,
                    style = MaterialTheme.typography.titleSmall, color = colors.text,
                )
                Text(
                    if (ecard) ReportContent.ECARD_TEXT else ReportContent.USUAL_TEXT,
                    style = MaterialTheme.typography.bodySmall, color = colors.text,
                )
                TextButton(
                    onClick = { onLayout(if (ecard) FrontLayout.STANDARD else FrontLayout.ECARD) },
                    contentPadding = PaddingValues(horizontal = 0.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        if (ecard) ReportContent.ECARD_MEASURE_USUAL else ReportContent.USUAL_ALLOW,
                        color = colors.accentText, textDecoration = TextDecoration.Underline,
                    )
                }
            }
        }
    }
}
