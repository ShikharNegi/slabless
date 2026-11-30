package app.slabless.data.grading

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import app.slabless.MainActivity
import app.slabless.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The notifications of a pre-grade analysed in the background: an ongoing one while it runs (Android
 * requires one for long work that keeps going after the user leaves the app; it goes away by itself),
 * then "ready" or, after 3 failed tries, "couldn't finish". Tapping one opens that pre-grade.
 *
 * Nothing is shown without the user's permission (Android 13+ asks; see the notification sheet in the
 * pre-grade flow), and "ready" isn't shown while the user is watching that pre-grade's progress screen
 * ([watching]): the screen opens the result itself.
 */
@Singleton
class PreGradeNotifications @Inject constructor(@ApplicationContext private val context: Context) {

    /** Pre-grades whose progress screen is open right now. */
    val watching: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    private fun channels() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, "Pre-grade analysis", NotificationManager.IMPORTANCE_LOW).apply {
                description = "While a detailed check is analysed in the background"
                setShowBadge(false)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_RESULTS, "Pre-grade results", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When a pre-grade is ready, or couldn't be finished"
            },
        )
    }

    /** Opens the app on this pre-grade ([MainActivity] reads [EXTRA_PRE_GRADE_ID]). */
    private fun open(id: Long): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_PRE_GRADE_ID, id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(context, id.toInt(), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /**
     * The ongoing notification, as the foreground-service info WorkManager needs. Only used where
     * [runsAsForegroundService] (Android 15+): the service type is media processing.
     */
    @RequiresApi(35)
    fun progress(id: Long, done: Int, total: Int, minutesLeft: Int?): ForegroundInfo {
        channels()
        val text = buildString {
            append("Close-ups $done of $total")
            minutesLeft?.let { append(" · ").append(PreGradeAnalysisText.minutesLeft(it)) }
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_pregrade)
            .setContentTitle("Analysing your card")
            .setContentText(text)
            .setProgress(total, done, total == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open(id))
            .build()
        val notificationId = PROGRESS_ID_BASE + id.toInt()
        return ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
    }

    /** "Pre-grade ready: estimated 8–9", with the most likely grade and what holds it back. */
    fun ready(id: Long, range: String?, detail: String?) {
        if (id in watching) return
        notify(
            id,
            NotificationCompat.Builder(context, CHANNEL_RESULTS)
                .setSmallIcon(R.drawable.ic_stat_pregrade)
                .setContentTitle(range?.let { "Pre-grade ready: estimated $it" } ?: "Pre-grade ready")
                .setContentText(detail)
                .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
                .setAutoCancel(true)
                .setContentIntent(open(id))
                .build(),
        )
    }

    fun failed(id: Long) {
        notify(
            id,
            NotificationCompat.Builder(context, CHANNEL_RESULTS)
                .setSmallIcon(R.drawable.ic_stat_pregrade)
                .setContentTitle("Pre-grade couldn't finish")
                .setContentText("Tried 3 times. You can try again from Grades.")
                .setAutoCancel(true)
                .setContentIntent(open(id))
                .build(),
        )
    }

    /** Removes the ready/failed notification once the user has opened that pre-grade in the app. */
    fun dismiss(id: Long) = NotificationManagerCompat.from(context).cancel(RESULT_ID_BASE + id.toInt())

    private fun notify(id: Long, notification: android.app.Notification) {
        channels()
        val allowed = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!allowed || !NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        try {
            NotificationManagerCompat.from(context).notify(RESULT_ID_BASE + id.toInt(), notification)
        } catch (e: SecurityException) {
            // permission withdrawn between the check and the call: the result is under Grades anyway
        }
    }

    companion object {
        /**
         * Whether the analysis runs as a foreground service (ongoing notification). Android 15 added a type for
         * exactly this work (processing media the user recorded). Older versions have no fitting type (data sync
         * is for transfers, and Play review checks the type fits), so there it runs as ordinary background work:
         * Android may stop it, WorkManager then runs it again, and the result still arrives.
         */
        @ChecksSdkIntAtLeast(api = 35)
        fun runsAsForegroundService(): Boolean = Build.VERSION.SDK_INT >= 35

        const val EXTRA_PRE_GRADE_ID = "app.slabless.extra.PRE_GRADE_ID"
        private const val CHANNEL_PROGRESS = "pregrade_progress"
        private const val CHANNEL_RESULTS = "pregrade_results"
        private const val PROGRESS_ID_BASE = 10_000
        private const val RESULT_ID_BASE = 20_000
    }
}

/** Wording shared by the notifications, the progress screen and the Grades list. */
object PreGradeAnalysisText {
    fun minutesLeft(minutes: Int): String = if (minutes <= 1) "about 1 min left" else "about $minutes min left"

    /**
     * Minutes left, from how long the close-ups done so far took (null before the first is done):
     * rounded up, so it doesn't promise too little.
     */
    fun estimateMinutes(startedAt: Long?, now: Long, done: Int, total: Int): Int? {
        if (startedAt == null || done <= 0 || done >= total) return null
        val perCloseUp = (now - startedAt).toDouble() / done
        return kotlin.math.ceil(perCloseUp * (total - done) / 60_000.0).toInt().coerceAtLeast(1)
    }
}
