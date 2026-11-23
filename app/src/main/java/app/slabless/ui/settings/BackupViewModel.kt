package app.slabless.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.data.backup.BackupFile
import app.slabless.data.backup.BackupRepository
import app.slabless.data.backup.BackupSummary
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
data class RestorePreview(val summary: BackupSummary, internal val file: BackupFile)

data class BackupUiState(val busy: Boolean = false, val preview: RestorePreview? = null)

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
    fun backupFileName() = "slabless-backup-${LocalDate.now(clock.withZone(ZoneId.systemDefault()))}.json"
    fun csvFileName() = "slabless-collection-${LocalDate.now(clock.withZone(ZoneId.systemDefault()))}.csv"

    fun export(uri: Uri) = work {
        val summary = backups.exportTo(uri)
        BackupMessage("Backup saved: ${summary.distinctCards} ${plural(summary.distinctCards, "card")}, ${summary.totalCopies} ${plural(summary.totalCopies, "copy", "copies")}.")
    }

    fun exportCsv(uri: Uri) = work {
        val rows = backups.exportCsvTo(uri)
        BackupMessage("Spreadsheet saved with $rows ${plural(rows, "row")}.")
    }

    /** The user picked a file to restore: validate it and ask for confirmation. */
    fun pickForRestore(uri: Uri) = work {
        val file = backups.read(uri)
        _state.value = _state.value.copy(preview = RestorePreview(backups.summarize(file), file))
        null
    }

    fun cancelRestore() {
        _state.value = _state.value.copy(preview = null)
    }

    fun confirmRestore() {
        val preview = _state.value.preview ?: return
        _state.value = _state.value.copy(preview = null)
        work {
            backups.restore(preview.file)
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
