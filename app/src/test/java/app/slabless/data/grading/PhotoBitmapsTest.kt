package app.slabless.data.grading

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** Real decoding (Robolectric's native graphics), not its stand-in bitmaps. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoBitmapsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver

    private fun jpeg(width: Int, height: Int, orientation: Int? = null): Uri {
        val file = tmp.newFile("photo.jpg")
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40, 90, 160)) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        orientation?.let { ExifInterface(file.absolutePath).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "$it"); saveAttributes() } }
        return Uri.fromFile(file)
    }

    @Test
    fun `a large photo is read at a power-of-two reduction, as 8-bit pixels`() {
        val bitmap = PhotoBitmaps.decode(resolver, jpeg(4000, 3000), maxSide = 1920)!!
        assertThat(bitmap.config).isEqualTo(Bitmap.Config.ARGB_8888)
        assertThat(maxOf(bitmap.width, bitmap.height)).isIn(com.google.common.collect.Range.closed(1920, 3840))
        assertThat(bitmap.width).isGreaterThan(bitmap.height)
    }

    @Test
    fun `a photo stored sideways comes out the right way up`() {
        val bitmap = PhotoBitmaps.decode(resolver, jpeg(1600, 1200, ExifInterface.ORIENTATION_ROTATE_90), maxSide = 1920)!!
        assertThat(bitmap.height).isGreaterThan(bitmap.width)
    }

    @Test
    fun `a file that isn't a picture gives nothing`() {
        val file = tmp.newFile("notes.jpg").apply { writeText("not a picture") }
        assertThat(PhotoBitmaps.decode(resolver, Uri.fromFile(file), maxSide = 1920)).isNull()
    }

    @Test
    fun `the reduction keeps the long side at least the target`() {
        assertThat(PhotoBitmaps.sampleSize(4000, 3000, 1920)).isEqualTo(2)
        assertThat(PhotoBitmaps.sampleSize(8160, 6120, 1920)).isEqualTo(4) // 50 MP
        assertThat(PhotoBitmaps.sampleSize(1600, 1200, 1920)).isEqualTo(1)
    }
}
