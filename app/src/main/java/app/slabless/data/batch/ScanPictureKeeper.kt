package app.slabless.data.batch

import app.slabless.data.cards.OwnCardPictures
import app.slabless.di.ApplicationScope
import app.slabless.scan.GrayFrame
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Gives a scanned card with no picture the scan's camera frame as its picture ([OwnCardPictures.fromScan]). */
fun interface ScanPictureKeeper {
    /** Returns at once; the card is found in the frame and saved in the background. */
    fun keep(cardId: String, frame: GrayFrame)

    companion object {
        val NONE = ScanPictureKeeper { _, _ -> }
    }
}

class OwnScanPictureKeeper @Inject constructor(
    private val pictures: OwnCardPictures,
    @ApplicationScope private val scope: CoroutineScope,
) : ScanPictureKeeper {
    override fun keep(cardId: String, frame: GrayFrame) {
        // a frame the card finder can't use leaves the card as it was
        scope.launch { runCatching { pictures.fromScan(cardId, frame) } }
    }
}
