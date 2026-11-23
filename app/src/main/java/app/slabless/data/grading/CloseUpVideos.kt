package app.slabless.data.grading

import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Receives the close-up videos of a detailed check (one per quarter of a side). An interface
 * so the flow can be tested without files or OpenCV.
 */
fun interface CloseUpVideos {
    suspend fun accept(video: File)
}

/**
 * For now close-ups are only collected for tuning: debug builds keep a copy ([DebugVideos]),
 * then the video is deleted, like the full-card video. Analysing them (sharper corners and
 * edges, surface) comes next.
 */
@Singleton
class CollectedCloseUps @Inject constructor(private val debugVideos: DebugVideos) : CloseUpVideos {
    override suspend fun accept(video: File) = withContext(Dispatchers.IO) {
        try {
            debugVideos.keep(video)
        } finally {
            video.delete()
        }
    }
}
