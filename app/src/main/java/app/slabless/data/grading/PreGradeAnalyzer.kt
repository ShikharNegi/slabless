package app.slabless.data.grading

import app.slabless.grading.SideAnalysis
import app.slabless.grading.SideAnalyzer
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader

/** Analyses one side's tilt video. An interface so ViewModels can be tested without OpenCV. */
fun interface SideVideoAnalyzer {
    suspend fun analyze(video: File, onProgress: (Float) -> Unit): SideAnalysis
}

@Singleton
class PreGradeAnalyzer @Inject constructor(private val debugVideos: DebugVideos) : SideVideoAnalyzer {

    /**
     * Runs the pipeline over the video's frames on a background thread. The video is always
     * deleted afterwards (finally), whether analysis succeeds, fails or is cancelled; debug
     * builds first keep a copy for testing ([DebugVideos]).
     */
    override suspend fun analyze(video: File, onProgress: (Float) -> Unit): SideAnalysis = withContext(Dispatchers.Default) {
        try {
            check(OpenCVLoader.initLocal()) { "Couldn't load OpenCV" }
            val analyzer = SideAnalyzer()
            VideoFrames(video).forEach(onProgress) { frame ->
                ensureActive() // stop promptly if the user leaves the screen
                analyzer.offer(frame)
            }
            analyzer.finish()
        } finally {
            debugVideos.keep(video)
            video.delete()
        }
    }
}
