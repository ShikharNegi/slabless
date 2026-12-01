package app.slabless.ui.settings

import app.slabless.BuildConfig
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class VersionLineTest {
    @Test
    fun `test builds name the commit they were built from, release builds only the version`() {
        assertThat(versionLine("0.1.0", "f6a9d03")).isEqualTo("Version 0.1.0 · test build f6a9d03")
        assertThat(versionLine("0.1.0", "f6a9d03-dirty")).isEqualTo("Version 0.1.0 · test build f6a9d03-dirty")
        assertThat(versionLine("0.1.0", "")).isEqualTo("Version 0.1.0")
    }

    @Test
    fun `this debug build knows its commit`() {
        assertThat(BuildConfig.GIT_COMMIT).isNotEmpty()
    }
}
