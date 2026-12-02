package app.slabless.ui.grades

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GradeSearchTest {

    private fun item(id: Long, vararg parts: String?) =
        PreGradeListItem(id, "x", 0, null, "", null, searchText = GradeSearch.haystack(*parts))

    private val items = listOf(
        item(1, "Voltwing ex", "Ember Crown", "EMC", "089/197", GradeSearch.numberWithoutZeros("089"), "8–9", "1 Dec 2026", "detailed check", "Light whitening, top-left corner"),
        item(2, "Mossling", "Verdant Path", "VDP", "007/098", "7", "6–7", "3 Nov 2026", "detailed check", "A crease line across the border (4 mm from the corner)"),
        item(3, "Quillfox", "Verdant Path", "VDP", "061/098", "61", "9–10", "9 Nov 2026", "photo check"),
        item(4, null, null, null, null, null, "8–10", "30 Oct 2026", "quick check"),
    )

    private fun ids(q: String) = GradeSearch.filter(items, q).map { it.id }

    @Test
    fun `every word has to match, in any field, any case`() {
        assertThat(ids("")).containsExactly(1L, 2L, 3L, 4L).inOrder()
        assertThat(ids("verdant")).containsExactly(2L, 3L)
        assertThat(ids("VERDANT quill")).containsExactly(3L)
        assertThat(ids("emc")).containsExactly(1L)
        assertThat(ids("nothing here")).isEmpty()
    }

    @Test
    fun `numbers without zeros, grades with either dash, reasons, dates and kinds`() {
        assertThat(ids("89")).containsExactly(1L)
        assertThat(ids("089/197")).containsExactly(1L)
        assertThat(ids("9-10")).containsExactly(3L)
        assertThat(ids("9–10")).containsExactly(3L)
        assertThat(ids("crease")).containsExactly(2L)
        assertThat(ids("whitening")).containsExactly(1L)
        assertThat(ids("oct")).containsExactly(4L)
        assertThat(ids("photo")).containsExactly(3L)
    }

    @Test
    fun `accents don't matter`() {
        val accented = listOf(item(1, "Flabébé"))
        assertThat(GradeSearch.filter(accented, "flabebe")).hasSize(1)
    }
}
