package app.slabless.ui

import android.graphics.drawable.AnimatedVectorDrawable
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.slabless.R
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The launch animation is only seen on a phone; this at least checks it builds and loads as an animation. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class SplashLogoTest {
    @Test
    fun `the splash logo loads as an animation`() {
        val logo = ContextCompat.getDrawable(ApplicationProvider.getApplicationContext(), R.drawable.splash_logo_animated)
        assertThat(logo).isInstanceOf(AnimatedVectorDrawable::class.java)
        (logo as AnimatedVectorDrawable).start()
    }
}
