package app.slabless.ui.updates

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.slabless.BuildConfig
import app.slabless.data.settings.SettingsRepository
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.install.model.UpdateAvailability
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Home's "Update available" banner, and "What's new" once after an update. */
@HiltViewModel
class UpdatesViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val freshInstall = context.packageManager.getPackageInfo(context.packageName, 0).let { it.firstInstallTime == it.lastUpdateTime }

    /** Empty: nothing to show. */
    val news: StateFlow<List<Release>> = settings.whatsNewSeen.map { unseenReleases(it, freshInstall) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _updateAvailable = MutableStateFlow(false)
    val updateAvailable: StateFlow<Boolean> = _updateAvailable
    private var later = false

    init {
        // so the next update shows its news even if this install never had any
        if (freshInstall) newsSeen()
    }

    /** Asks the Play Store app; copies it didn't install, or phones without it, get an error and no banner. */
    fun check() {
        if (later) return
        runCatching {
            AppUpdateManagerFactory.create(context).appUpdateInfo.addOnSuccessListener {
                _updateAvailable.value = !later && it.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE
            }
        }
    }

    /** "Later": no banner until the app is started again. */
    fun later() {
        later = true
        _updateAvailable.value = false
    }

    fun newsSeen() {
        viewModelScope.launch { settings.setWhatsNewSeen(BuildConfig.VERSION_CODE) }
    }
}
