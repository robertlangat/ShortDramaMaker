package com.shortdramamaker.ai.core.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.shortdramamaker.ai.core.database.WatchedJobDao
import com.shortdramamaker.ai.core.domain.DraftRepository
import com.shortdramamaker.ai.core.network.ApiService
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

const val CHANNEL_GENERATION = "generation"

object Notifier {
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_GENERATION, "Video generation", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "Tells you when your drama is ready" },
            )
        }
    }

    fun show(context: Context, id: Int, title: String, body: String, projectId: String?) {
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            projectId?.let { putExtra("project_id", it) }
        }
        val pi = intent?.let {
            PendingIntent.getActivity(context, id, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val n = NotificationCompat.Builder(context, CHANNEL_GENERATION)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        NotificationManagerCompat.from(context).notify(id, n)
    }
}

/** Polls jobs the user started, so they learn the result even with the app closed and even
 * if push (FCM) isn't configured. The server keeps generating regardless. */
@HiltWorker
class JobWatchWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val api: ApiService,
    private val watched: WatchedJobDao,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val pending = watched.all()
        for (w in pending) {
            val job = runCatching { api.job(w.jobId) }.getOrNull() ?: continue
            if (!job.isTerminal) continue
            watched.remove(w.jobId)
            val (title, body) = when (job.status) {
                "succeeded" -> "Your drama is ready 🎬" to "Tap to watch, edit and share."
                "failed" -> "Generation failed" to "Credits for this job were refunded."
                else -> "Generation cancelled" to "Unused credits were refunded."
            }
            Notifier.show(applicationContext, w.jobId.hashCode(), title, body, job.projectId)
        }
        return if (watched.all().isEmpty()) Result.success() else Result.retry()
    }
}

@HiltWorker
class DraftSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val drafts: DraftRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = runCatching { drafts.sync() }
        .fold({ Result.success() }, { Result.retry() })
}

@Singleton
class JobWatchScheduler @Inject constructor(@ApplicationContext private val context: Context) {
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedule() {
        val req = OneTimeWorkRequestBuilder<JobWatchWorker>()
            .setConstraints(online)
            .setInitialDelay(20, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("job-watch", ExistingWorkPolicy.KEEP, req)
    }

    fun scheduleDraftSync() {
        val periodic = PeriodicWorkRequestBuilder<DraftSyncWorker>(6, TimeUnit.HOURS).setConstraints(online).build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork("draft-sync", ExistingPeriodicWorkPolicy.KEEP, periodic)
        val now = OneTimeWorkRequestBuilder<DraftSyncWorker>().setConstraints(online).build()
        WorkManager.getInstance(context).enqueueUniqueWork("draft-sync-now", ExistingWorkPolicy.REPLACE, now)
    }
}

