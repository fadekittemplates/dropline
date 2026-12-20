package com.haider.dropline.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.haider.dropline.data.JobStatus
import com.haider.dropline.data.PostJob
import com.haider.dropline.data.Store

/**
 * An exact alarm wakes the phone at the scheduled minute, then an expedited
 * WorkManager job does the upload (it waits for internet if there is none).
 */
object Scheduler {

    fun canExact(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    }

    fun schedule(ctx: Context, job: PostJob) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val at = maxOf(job.scheduledAt, System.currentTimeMillis() + 2000)
        val pi = alarmIntent(ctx, job.id)
        if (canExact(ctx)) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun runNow(ctx: Context, jobId: String) {
        val req = OneTimeWorkRequestBuilder<PostWorker>()
            .setInputData(workDataOf(PostWorker.KEY_JOB to jobId))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("post-$jobId", ExistingWorkPolicy.KEEP, req)
    }

    fun cancel(ctx: Context, jobId: String) {
        ctx.getSystemService(AlarmManager::class.java).cancel(alarmIntent(ctx, jobId))
        WorkManager.getInstance(ctx).cancelUniqueWork("post-$jobId")
    }

    /** After a reboot or app update, alarms are gone: set them again, and post anything overdue. */
    fun rescheduleAll(ctx: Context) {
        val now = System.currentTimeMillis()
        Store.jobs.value.forEach { j ->
            when (j.status) {
                JobStatus.SCHEDULED -> if (j.scheduledAt <= now) runNow(ctx, j.id) else schedule(ctx, j)
                JobStatus.POSTING -> runNow(ctx, j.id)
                else -> Unit
            }
        }
    }

    private fun alarmIntent(ctx: Context, jobId: String): PendingIntent {
        val i = Intent(ctx, AlarmReceiver::class.java)
            .setAction("com.haider.dropline.POST")
            .putExtra(PostWorker.KEY_JOB, jobId)
        return PendingIntent.getBroadcast(
            ctx, jobId.hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Store.init(context)
        val id = intent.getStringExtra(PostWorker.KEY_JOB) ?: return
        Scheduler.runNow(context, id)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Store.init(context)
        Scheduler.rescheduleAll(context)
    }
}
