package com.haider.dropline.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.haider.dropline.R
import com.haider.dropline.data.Account
import com.haider.dropline.data.JobStatus
import com.haider.dropline.data.PlatformResult
import com.haider.dropline.data.PostJob
import com.haider.dropline.data.Store
import com.haider.dropline.net.MetaClient
import com.haider.dropline.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PostWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    companion object {
        const val KEY_JOB = "job"
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = Notifier.foregroundInfo(applicationContext)

    override suspend fun doWork(): Result {
        Store.init(applicationContext)
        val id = inputData.getString(KEY_JOB) ?: return Result.failure()
        val job = Store.job(id) ?: return Result.success()
        if (job.status == JobStatus.DONE) return Result.success()

        val acc = Store.account(job.accountId)
        if (acc == null) {
            val failed = job.copy(
                status = JobStatus.FAILED,
                results = job.pending().associateWith {
                    PlatformResult(false, null, "The account for this post was deleted", System.currentTimeMillis())
                },
            )
            Store.upsertJob(failed)
            Notifier.result(applicationContext, failed, null)
            return Result.success()
        }

        try {
            setForeground(getForegroundInfo())
        } catch (_: Exception) {
            // Not always allowed from the background; the upload still runs.
        }

        Store.upsertJob(job.copy(status = JobStatus.POSTING))
        val done = withContext(Dispatchers.IO) { Publisher(MetaClient()).publish(job, acc) }
        Store.upsertJob(done)
        Notifier.result(applicationContext, done, acc)
        return Result.success()
    }
}

object Notifier {
    private const val CHANNEL = "posts"
    private const val PROGRESS_ID = 7001

    fun createChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Posts", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    fun foregroundInfo(ctx: Context): ForegroundInfo {
        createChannel(ctx)
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_send)
            .setContentTitle("Posting…")
            .setContentText("Uploading your scheduled post")
            .setOngoing(true)
            .setContentIntent(openApp(ctx))
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(PROGRESS_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(PROGRESS_ID, n)
        }
    }

    fun result(ctx: Context, job: PostJob, acc: Account?) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        createChannel(ctx)
        val ok = job.platforms.filter { job.results[it]?.ok == true }.joinToString { it.label }
        val bad = job.platforms.filter { job.results[it]?.ok != true }
        val title = when (job.status) {
            JobStatus.DONE -> "Posted to $ok"
            JobStatus.PARTIAL -> "Posted to $ok, failed on ${bad.joinToString { it.label }}"
            else -> "Post failed"
        }
        val detail = bad.firstNotNullOfOrNull { job.results[it]?.error } ?: (acc?.name ?: "")
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_send)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(Notification.BigTextStyle().bigText(detail))
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx))
            .build()
        try {
            ctx.getSystemService(NotificationManager::class.java).notify(job.id.hashCode(), n)
        } catch (_: SecurityException) {
        }
    }
}
