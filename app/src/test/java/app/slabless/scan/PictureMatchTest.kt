package app.slabless.scan

import app.slabless.grading.OpenCvTestSupport
import app.slabless.grading.SyntheticCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

class PictureMatchTest {

    @Test
    fun `the card in the frame matches its own picture, not another one`() {
        OpenCvTestSupport.load()
        val borders = SyntheticCard.Borders(3.0, 3.0, 3.0, 3.0)
        val own = SyntheticCard.foil(borders)
        val other = SyntheticCard.flat(borders)
        val frame = gray(SyntheticCard.photo(own))
        // TCGdex's small pictures are ~245 px wide
        val ownPicture = gray(small(own))
        val otherPicture = gray(small(other))
        val ff = PictureMatch.features(frame)
        val ownScore = PictureMatch.inliers(ff, PictureMatch.features(ownPicture))
        val otherScore = PictureMatch.inliers(ff, PictureMatch.features(otherPicture))
        assertTrue("own $ownScore", ownScore >= PictureMatch.PICK_MIN)
        assertTrue("other $otherScore", otherScore < PictureMatch.DOUBTFUL_BELOW)
    }

    @Test
    fun `a clear winner is picked when every candidate has a picture`() {
        val v = PictureMatch.decide(listOf("a", "b", "c"), mapOf("a" to 20, "b" to 250, "c" to 40))
        assertEquals("b", v.picked)
        assertEquals(listOf("b", "c", "a"), v.order)
        assertFalse(v.doubtful)
    }

    @Test
    fun `a candidate without a picture blocks the pick and comes right after the best`() {
        val v = PictureMatch.decide(listOf("a", "b", "reprint"), mapOf("a" to 20, "b" to 250, "reprint" to null))
        assertNull(v.picked)
        assertEquals(listOf("b", "reprint", "a"), v.order)
        assertFalse(v.doubtful)
    }

    @Test
    fun `close scores are only sorted`() {
        // same art in two sets: both match about equally
        val v = PictureMatch.decide(listOf("a", "b", "c"), mapOf("a" to 128, "b" to 135, "c" to 29))
        assertNull(v.picked)
        assertEquals(listOf("b", "a", "c"), v.order)
    }

    @Test
    fun `a weak best match is not picked`() {
        assertNull(PictureMatch.decide(listOf("a", "b"), mapOf("a" to 71, "b" to 10)).picked)
    }

    @Test
    fun `nothing like the frame is doubtful, but only when every candidate has a picture`() {
        assertTrue(PictureMatch.decide(listOf("a", "b"), mapOf("a" to 11, "b" to 7)).doubtful)
        assertTrue(PictureMatch.decide(listOf("a"), mapOf("a" to 7)).doubtful)
        // a promo without a picture may be the card
        assertFalse(PictureMatch.decide(listOf("a", "promo"), mapOf("a" to 11, "promo" to null)).doubtful)
        assertFalse(PictureMatch.decide(listOf("a"), mapOf("a" to 71)).doubtful)
    }

    @Test
    fun `a single candidate is never 'picked', it already is the card`() {
        assertNull(PictureMatch.decide(listOf("a"), mapOf("a" to 300)).picked)
    }

    @Test
    fun `the closest group and the rest are sorted on their own`() {
        val v = PictureMatch.decide(listOf("a", "b", "c", "d"), mapOf("a" to 10, "b" to 50, "c" to 300, "d" to 20), closest = 2)
        assertEquals(listOf("b", "a", "c", "d"), v.order)
    }

    @Test
    fun `a reprint whose stamp shows is picked over its same-art original`() {
        val reprintOf = mapOf("reprint" to "orig")
        val scores = mapOf("orig" to 300, "other" to 20, "reprint" to null)
        val v = PictureMatch.decide(listOf("orig", "reprint", "other"), scores, reprintOf = reprintOf, stamped = setOf("reprint"))
        assertEquals("reprint", v.picked)
        assertEquals(listOf("reprint", "orig", "other"), v.order)
    }

    @Test
    fun `no stamp seen leaves the reprint and its original to pick by hand`() {
        // glare, or a stamp beside the original's yellow border: not proof it's the original
        val v = PictureMatch.decide(listOf("orig", "reprint"), mapOf("orig" to 300, "reprint" to null), reprintOf = mapOf("reprint" to "orig"))
        assertNull(v.picked)
        assertEquals(listOf("orig", "reprint"), v.order)
    }

    @Test
    fun `a reprint of a card the frame doesn't show counts as ruled out with it`() {
        val v = PictureMatch.decide(
            listOf("orig", "reprint", "b"), mapOf("orig" to 20, "reprint" to null, "b" to 250), reprintOf = mapOf("reprint" to "orig"),
        )
        assertEquals("b", v.picked)
        assertTrue(PictureMatch.decide(listOf("orig", "reprint"), mapOf("orig" to 9, "reprint" to null), reprintOf = mapOf("reprint" to "orig")).doubtful)
    }

    @Test
    fun `the stamp doesn't pick when another candidate has no picture or the match isn't clear`() {
        val reprintOf = mapOf("reprint" to "orig")
        val stamped = setOf("reprint")
        assertNull(PictureMatch.decide(listOf("orig", "reprint", "promo"), mapOf("orig" to 300, "reprint" to null, "promo" to null), reprintOf = reprintOf, stamped = stamped).picked)
        assertNull(PictureMatch.decide(listOf("orig", "reprint", "twin"), mapOf("orig" to 300, "reprint" to null, "twin" to 280), reprintOf = reprintOf, stamped = stamped).picked)
        assertNull(PictureMatch.decide(listOf("orig", "reprint"), mapOf("orig" to 80, "reprint" to null), reprintOf = reprintOf, stamped = stamped).picked)
    }

    @Test
    fun `of a two-half card's four printings, the half in the frame and its reprint come first`() {
        val v = PictureMatch.decide(
            listOf("reprint1", "reprint2", "half1", "half2"),
            mapOf("reprint1" to null, "reprint2" to null, "half1" to 9, "half2" to 260),
            reprintOf = mapOf("reprint1" to "half1", "reprint2" to "half2"),
        )
        assertNull(v.picked)
        assertEquals(listOf("half2", "reprint2", "reprint1", "half1"), v.order)
    }

    private fun gray(m: Mat) = Mat().also { Imgproc.cvtColor(m, it, Imgproc.COLOR_BGR2GRAY) }

    private fun small(m: Mat) = Mat().also { Imgproc.resize(m, it, Size(245.0, 342.0), 0.0, 0.0, Imgproc.INTER_AREA) }
}
