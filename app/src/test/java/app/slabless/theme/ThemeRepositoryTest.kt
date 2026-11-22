package app.slabless.theme

import app.slabless.data.settings.SettingsRepository
import app.slabless.testing.testPreferencesDataStore
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ThemeRepositoryTest {

    @get:Rule val tmp = TemporaryFolder()

    private val json = File("src/main/assets/themes.json").readText()

    private fun TestScope.repo(
        entitlements: ThemeEntitlements = AllThemesUnlocked(),
        source: ThemeCatalogSource = ThemeCatalogSource { json },
    ): Pair<ThemeRepository, SettingsRepository> {
        val settings = SettingsRepository(testPreferencesDataStore(tmp.root, backgroundScope))
        val dispatcher = StandardTestDispatcher(testScheduler)
        return ThemeRepository(source, settings, entitlements, dispatcher) to settings
    }

    @Test
    fun `loads the catalog once and caches it`() = runTest {
        var reads = 0
        val (repo, _) = repo(source = { reads++; json })
        repo.catalog(); repo.catalog()
        assertThat(reads).isEqualTo(1)
    }

    @Test
    fun `default selection is classic following the system`() = runTest {
        val (repo, _) = repo()
        val selection = repo.selection.first()
        assertThat(selection.theme.id).isEqualTo("classic")
        assertThat(selection.appearance).isEqualTo(Appearance.SYSTEM)
        assertThat(selection.palette(systemInDarkTheme = true).isDark).isTrue()
        assertThat(selection.palette(systemInDarkTheme = false).isDark).isFalse()
    }

    @Test
    fun `selecting a theme persists it`() = runTest {
        val (repo, settings) = repo()
        assertThat(repo.selectTheme("ember")).isTrue()
        assertThat(settings.settings.first().themeId).isEqualTo("ember")
        assertThat(repo.selection.first().theme.id).isEqualTo("ember")
    }

    @Test
    fun `unknown theme ids are rejected and stale stored ids fall back to default`() = runTest {
        val (repo, settings) = repo()
        assertThat(repo.selectTheme("does_not_exist")).isFalse()
        settings.setThemeId("removed_in_update")
        assertThat(repo.selection.first().theme.id).isEqualTo("classic")
    }

    @Test
    fun `locked themes cannot be selected and fall back if stored`() = runTest {
        val baseOnly = object : ThemeEntitlements {
            override fun isUnlocked(theme: ThemeDefinition) = theme.tier == ThemeTier.BASE
        }
        val (repo, settings) = repo(entitlements = baseOnly)
        assertThat(repo.selectTheme("spark")).isFalse()
        settings.setThemeId("spark")
        assertThat(repo.selection.first().theme.id).isEqualTo("classic")
    }

    @Test
    fun `dark-only themes stay dark even when light appearance is forced`() = runTest {
        val (repo, _) = repo()
        repo.selectTheme("moonlight")
        repo.setAppearance(Appearance.LIGHT)
        val selection = repo.selection.first()
        assertThat(selection.palette(systemInDarkTheme = false).isDark).isTrue()
        assertThat(selection.palette(systemInDarkTheme = false).background).isEqualTo(0x000000)
    }

    @Test
    fun `forced appearance overrides the system setting for two-variant themes`() = runTest {
        val (repo, _) = repo()
        repo.selectTheme("tidepool")
        repo.setAppearance(Appearance.DARK)
        assertThat(repo.selection.first().palette(systemInDarkTheme = false).isDark).isTrue()
    }
}
