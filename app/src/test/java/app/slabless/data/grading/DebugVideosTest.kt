package app.slabless.data.grading

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DebugVideosTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun video(name: String) = File(tmp.root, name).apply { writeText(name) }

    @Test
    fun `keeps copies of the newest five, the original stays for deletion`() {
        val out = tmp.newFolder("debug-videos")
        val keeper = DebugVideos({ out }, enabled = true, keep = 5)
        (1..7).forEach { i ->
            val v = video(RecordingFiles.newFile(tmp.root, i.toLong(), "front").name)
            keeper.keep(v)
            File(out, v.name).setLastModified(i * 1000L)
            assertThat(v.exists()).isTrue()
        }
        assertThat(out.list()!!.sorted()).containsExactly(
            "scan_3_front.mp4", "scan_4_front.mp4", "scan_5_front.mp4", "scan_6_front.mp4", "scan_7_front.mp4",
        ).inOrder()
    }

    @Test
    fun `a note is kept next to the video and pruned with it`() {
        val out = tmp.newFolder("debug-videos")
        val keeper = DebugVideos({ out }, enabled = true, keep = 1)
        keeper.keep(video("scan_1_front.mp4"), "total: 900 ms\n")
        File(out, "scan_1_front.mp4").setLastModified(1000)
        assertThat(File(out, "scan_1_front.txt").readText()).isEqualTo("total: 900 ms\n")
        keeper.keep(video("scan_2_back.mp4"))
        assertThat(out.list()!!.toList()).containsExactly("scan_2_back.mp4")
    }

    @Test
    fun `the motion log recorded with a video is kept and pruned with it, and cleaned up as stale`() {
        val out = tmp.newFolder("debug-videos")
        val keeper = DebugVideos({ out }, enabled = true, keep = 1)
        val v = video("scan_1_front.mp4")
        RecordingFiles.motionFile(v).writeText("r,1,0,0,0,1\n")
        keeper.keep(v)
        File(out, "scan_1_front.mp4").setLastModified(1000)
        assertThat(File(out, "scan_1_front_motion.csv").readText()).isEqualTo("r,1,0,0,0,1\n")
        keeper.keep(video("scan_2_back.mp4"))
        assertThat(out.list()!!.toList()).containsExactly("scan_2_back.mp4")
        // left in the cache by a crash: removed at app start like the videos
        assertThat(RecordingFiles.deleteStale(tmp.root)).isEqualTo(3)
        assertThat(RecordingFiles.motionFile(v).exists()).isFalse()
    }

    @Test
    fun `the motion log lists readings in time order with when the video started`() {
        val text = MotionLog.csv(
            listOf(
                MotionLog.Sample('g', 300, floatArrayOf(0.1f, 0.2f, 0.3f)),
                MotionLog.Sample('r', 100, floatArrayOf(0f, 0f, 0.5f, 0.866f)),
                MotionLog.Sample('r', 200, floatArrayOf(0f, 0f, 0.5f)), // no w on some phones
            ),
            videoStartNs = 150, startedNs = 50, rotationName = "Game Rotation Vector", gyroName = "Gyroscope",
        )
        val lines = text.lines().filter { it.isNotEmpty() }
        assertThat(lines.filter { it.startsWith("#") }).contains("# video_start_event_ns=150")
        assertThat(lines.filterNot { it.startsWith("#") }).containsExactly(
            "r,100,0.0,0.0,0.5,0.866", "r,200,0.0,0.0,0.5,0.0", "g,300,0.1,0.2,0.3",
        ).inOrder()
    }

    @Test
    fun `release builds keep nothing and a missing folder is harmless`() {
        val out = tmp.newFolder("debug-videos")
        DebugVideos({ out }, enabled = false).keep(video("scan_1.mp4"))
        assertThat(out.list()!!.toList()).isEmpty()
        DebugVideos({ null }, enabled = true).keep(video("scan_2.mp4"))
    }

    @Test
    fun `recordings name their side and are still cleaned up as stale`() {
        val f = RecordingFiles.newFile(tmp.root, 5, "back").apply { writeText("x") }
        assertThat(f.name).isEqualTo("scan_5_back.mp4")
        assertThat(RecordingFiles.deleteStale(tmp.root)).isEqualTo(1)
    }

    @Test
    fun `each note starts with which phone made the recording and how`() {
        val out = tmp.newFolder("debug-videos")
        val keeper = DebugVideos({ out }, enabled = true, header = { "phone: Test phone\nvideo: 3840x2160 at 30 fps\n" })
        keeper.keep(video("scan_1_front.mp4"), "total: 900 ms\n")
        assertThat(File(out, "scan_1_front.txt").readText()).isEqualTo("phone: Test phone\nvideo: 3840x2160 at 30 fps\ntotal: 900 ms\n")
        // a header alone is still worth a note
        keeper.keep(video("scan_2_back.mp4"))
        assertThat(File(out, "scan_2_back.txt").readText()).startsWith("phone: Test phone")
    }

    @Test
    fun `the real header names the phone and camera set-up, even when the file can't be read as a video`() {
        DebugVideos.cameraSetup = "live check on, video 3840x2160"
        try {
            val header = DebugVideos.recordingHeader(video("scan_9_front.mp4"))
            assertThat(header).startsWith("phone: ")
            // the build's commit, so a recording from an older test build can be told apart
            assertThat(header).containsMatch("app: \\S+, built from \\S+")
            assertThat(header).contains("camera: live check on, video 3840x2160")
        } finally {
            DebugVideos.cameraSetup = ""
        }
    }
}
