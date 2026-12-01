package app.slabless.data.settings

import app.cash.turbine.test
import app.slabless.testing.testPreferencesDataStore
import app.slabless.theme.Appearance
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsRepositoryTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `defaults to classic and system appearance`() = runTest {
        val repo = SettingsRepository(testPreferencesDataStore(tmp.root, backgroundScope))
        assertThat(repo.settings.first()).isEqualTo(AppSettings("classic", Appearance.SYSTEM))
    }

    @Test
    fun `persists theme and appearance`() = runTest {
        val repo = SettingsRepository(testPreferencesDataStore(tmp.root, backgroundScope))
        repo.settings.test {
            assertThat(awaitItem().themeId).isEqualTo("classic")
            repo.setThemeId("tidepool")
            assertThat(awaitItem().themeId).isEqualTo("tidepool")
            repo.setAppearance(Appearance.DARK)
            assertThat(awaitItem()).isEqualTo(AppSettings("tidepool", Appearance.DARK))
        }
    }

    @Test
    fun `the collection shows as a list until the grid is chosen, and the choice is kept`() = runTest {
        val repo = SettingsRepository(testPreferencesDataStore(tmp.root, backgroundScope))
        repo.settings.test {
            assertThat(awaitItem().collectionView).isEqualTo(app.slabless.data.collection.CollectionView.LIST)
            repo.setCollectionView(app.slabless.data.collection.CollectionView.GRID)
            assertThat(awaitItem().collectionView).isEqualTo(app.slabless.data.collection.CollectionView.GRID)
        }
    }

    @Test
    fun `vibration is on by default and can be turned off`() = runTest {
        val repo = SettingsRepository(testPreferencesDataStore(tmp.root, backgroundScope))
        repo.settings.test {
            assertThat(awaitItem().vibration).isTrue()
            repo.setVibration(false)
            assertThat(awaitItem().vibration).isFalse()
        }
    }

    @Test
    fun `debug builds record for analysis by default, and it can be turned off to compare`() = runTest {
        val repo = SettingsRepository(testPreferencesDataStore(tmp.root, backgroundScope))
        repo.settings.test {
            assertThat(awaitItem().analysisVideo).isTrue()
            repo.setAnalysisVideo(false)
            assertThat(awaitItem().analysisVideo).isFalse()
        }
    }

    @Test
    fun `the scan tutorial is remembered once seen`() = runTest {
        val repo = SettingsRepository(testPreferencesDataStore(tmp.root, backgroundScope))
        repo.settings.test {
            assertThat(awaitItem().preGradeTutorialSeen).isFalse()
            repo.setPreGradeTutorialSeen()
            assertThat(awaitItem().preGradeTutorialSeen).isTrue()
        }
    }
}
