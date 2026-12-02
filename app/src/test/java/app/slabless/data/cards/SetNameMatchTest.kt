package app.slabless.data.cards

import app.slabless.data.db.entity.SetEntity
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SetNameMatchTest {

    private fun set(id: String, name: String, code: String? = null, released: String? = null) =
        SetEntity(id, name, 100, 110, listedAt = 0, abbreviation = code, releaseDate = released)

    private val sets = listOf(
        set("s1", "Ember Crown", "EMC", "2025-02-01"),
        set("s2", "Frost Crown", "FRC", "2026-05-01"),
        set("s3", "Tidal Storm: 30th Celebration", null, "2026-09-01"),
        set("s4", "Expedition Base"),
    )

    @Test
    fun `set words at the end or the start, a prefix of a word in the set's name`() {
        val end = SetNameMatch.find("leafling ember", sets)!!
        assertThat(end.name).isEqualTo("leafling")
        assertThat(end.sets.map { it.id }).containsExactly("s1")
        val start = SetNameMatch.find("30th leafling", sets)!!
        assertThat(start.name).isEqualTo("leafling")
        assertThat(start.sets.map { it.id }).containsExactly("s3")
    }

    @Test
    fun `the most set words win, newest set first, and a set code works`() {
        assertThat(SetNameMatch.find("mossling crown", sets)!!.sets.map { it.id }).containsExactly("s2", "s1").inOrder()
        assertThat(SetNameMatch.find("mossling frost crown", sets)!!.sets.map { it.id }).containsExactly("s2")
        assertThat(SetNameMatch.find("mossling frost crown", sets)!!.name).isEqualTo("mossling")
        assertThat(SetNameMatch.find("mossling emc", sets)!!.sets.map { it.id }).containsExactly("s1")
    }

    @Test
    fun `short words, a single word and unknown words don't match`() {
        assertThat(SetNameMatch.find("mossling ex", sets)).isNull() // "ex" mustn't pick Expedition Base
        assertThat(SetNameMatch.find("ember", sets)).isNull() // nothing left for the card name
        assertThat(SetNameMatch.find("mossling quartz", sets)).isNull()
    }
}
