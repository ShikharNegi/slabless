package app.slabless.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.backup.BackupRepository
import app.slabless.data.backup.BackupSummary
import app.slabless.data.backup.ReadBackup
import app.slabless.data.backup.ExportSizes
import app.slabless.data.backup.InvalidBackupException
import app.slabless.data.pending.PendingScanRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** A backup the user picked, waiting for "Replace" to be confirmed. */
data class RestorePreview(val summary: BackupSummary, internal val read: ReadBackup? = null)

data class BackupUiState(
    val busy: Boolean = false,
    val preview: RestorePreview? = null,
    /** Non-null while the export choice (with or without pictures) is open. */
    val exportChoice: ExportSizes? = null,
)

/** One-off message; [offerUndo] adds an "Undo" action that rolls a restore back. */
data class BackupMessage(val text: String, val offerUndo: Boolean = false)

@HiltViewModel
class BackupViewModel @Inject constructor(
    private val backups: BackupRepository,
    private val pendingScans: PendingScanRepository,
    private val clock: Clock,
) : ViewModel() {

    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    private val _messages = Channel<BackupMessage>(Channel.BUFFERED)
    val messages: Flow<BackupMessage> = _messages.receiveAsFlow()

    /** Suggested file names for the system "Save as" dialog. */
    fun backupFileName(withPictures: Boolean = false) =
        "slabless-backup-${LocalDate.now(clock.withZone(ZoneId.systemDefault()))}.${if (withPictures) "zip" else "json"}"
    fun csvFileName() = "slabless-collection-${LocalDate.now(clock.withZone(ZoneId.systemDefault()))}.csv"

    /** Opens the export choice, with the size of each kind worked out from what's on the phone. */
    fun openExport() = work {
        _state.value = _state.value.copy(exportChoice = backups.exportSizes())
        null
    }

    fun closeExport() {
        _state.value = _state.value.copy(exportChoice = null)
    }

    fun export(uri: Uri, withPictures: Boolean = false) = work {
        _state.value = _state.value.copy(exportChoice = null)
        val summary = backups.exportTo(uri, withPictures)
        BackupMessage(
            "Backup saved: ${summary.distinctCards} ${plural(summary.distinctCards, "card")}, ${summary.totalCopies} ${plural(summary.totalCopies, "copy", "copies")}" +
                (if (withPictures && summary.preGradesWithPictures > 0) ", pictures of ${summary.preGradesWithPictures} ${plural(summary.preGradesWithPictures, "pre-grade")}" else "") + ".",
        )
    }

    fun exportCsv(uri: Uri) = work {
        val rows = backups.exportCsvTo(uri)
        BackupMessage("Spreadsheet saved with $rows ${plural(rows, "row")}.")
    }

    /** The user picked a file to restore: validate it and ask for confirmation. */
    fun pickForRestore(uri: Uri) = work {
        val read = backups.read(uri)
        _state.value = _state.value.copy(preview = RestorePreview(backups.summarize(read.file, read.preGradesWithPictures), read))
        null
    }

    fun cancelRestore() {
        _state.value.preview?.read?.pictures?.deleteRecursively()
        _state.value = _state.value.copy(preview = null)
    }

    fun confirmRestore() {
        val preview = _state.value.preview ?: return
        _state.value = _state.value.copy(preview = null)
        work {
            val read = preview.read ?: return@work null
            backups.restore(read.file, read.pictures)
            pendingScans.scheduleIfNeeded() // restored waiting scans get looked up when online
            BackupMessage("Collection restored.", offerUndo = true)
        }
    }

    fun undoRestore() = work {
        if (backups.undoLastRestore()) {
            pendingScans.scheduleIfNeeded()
            BackupMessage("Restore undone. Your previous collection is back.")
        } else {
            BackupMessage("Nothing to undo.")
        }
    }

    private fun work(block: suspend () -> BackupMessage?) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.value = _state.value.copy(busy = true)
            val message = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: InvalidBackupException) {
                BackupMessage(e.message ?: "This file can't be restored.")
            } catch (e: Exception) {
                BackupMessage("Something went wrong: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                _state.value = _state.value.copy(busy = false)
            }
            message?.let { _messages.send(it) }
        }
    }

    private fun plural(n: Int, one: String, many: String = one + "s") = if (n == 1) one else many
}
