package app.slabless.data.cards

import app.slabless.scan.CollectorNumber
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SearchQueryTest {
    @Test
    fun `name and number in any order`() {
        assertThat(SearchQuery.parse("greninja 100")).isEqualTo(SearchQuery("greninja", CollectorNumber("100", null)))
        assertThat(SearchQuery.parse("100 greninja")).isEqualTo(SearchQuery("greninja", CollectorNumber("100", null)))
        assertThat(SearchQuery.parse(" Greninja  100/086 ")).isEqualTo(SearchQuery("Greninja", CollectorNumber("100", "086")))
        assertThat(SearchQuery.parse("greninja 100 / 086")).isEqualTo(SearchQuery("greninja", CollectorNumber("100", "086")))
        assertThat(SearchQuery.parse("greninja 100").plainNumber).isEqualTo(100)
        assertThat(SearchQuery.parse("greninja 100/086").plainNumber).isNull()
    }

    @Test
    fun `names alone, numbers alone and codes`() {
        assertThat(SearchQuery.parse("mr. mime")).isEqualTo(SearchQuery("mr. mime", null))
        assertThat(SearchQuery.parse("7/100")).isEqualTo(SearchQuery("", CollectorNumber("7", "100")))
        assertThat(SearchQuery.parse("tg12")).isEqualTo(SearchQuery("", CollectorNumber("TG12", null)))
        assertThat(SearchQuery.parse("swsh123 leaf")).isEqualTo(SearchQuery("leaf", CollectorNumber("SWSH123", null)))
        assertThat(SearchQuery.parse("007").number).isEqualTo(CollectorNumber("007", null))
        assertThat(SearchQuery.parse("   ").isEmpty).isTrue()
    }

    @Test
    fun `only the first number is taken, other words stay in the name`() {
        assertThat(SearchQuery.parse("leaf 7 2")).isEqualTo(SearchQuery("leaf 2", CollectorNumber("7", null)))
    }
}
