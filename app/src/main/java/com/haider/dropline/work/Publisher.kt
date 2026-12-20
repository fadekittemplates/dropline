package com.haider.dropline.work

import com.haider.dropline.data.Account
import com.haider.dropline.data.JobStatus
import com.haider.dropline.data.MediaType
import com.haider.dropline.data.Platform
import com.haider.dropline.data.PlatformResult
import com.haider.dropline.data.PostJob
import com.haider.dropline.net.MetaClient
import java.io.File

/** Posts one job to every platform it still needs. Pure logic, no Android, so it is unit tested. */
class Publisher(private val meta: MetaClient, private val now: () -> Long = { System.currentTimeMillis() }) {

    fun publish(job: PostJob, acc: Account): PostJob {
        val file = File(job.mediaPath)
        val results = job.results.toMutableMap()
        if (!file.exists()) {
            job.pending().forEach { results[it] = PlatformResult(false, null, "The media file is missing from the phone", now()) }
            return job.copy(status = JobStatus.FAILED, results = results)
        }
        for (p in job.pending()) {
            results[p] = try {
                PlatformResult(true, post(p, job, acc, file), null, now())
            } catch (e: Exception) {
                PlatformResult(false, null, e.message ?: e.javaClass.simpleName, now())
            }
        }
        val ok = job.platforms.count { results[it]?.ok == true }
        val status = when {
            ok == job.platforms.size -> JobStatus.DONE
            ok > 0 -> JobStatus.PARTIAL
            else -> JobStatus.FAILED
        }
        return job.copy(status = status, results = results)
    }

    private fun post(p: Platform, job: PostJob, acc: Account, file: File): String = when (p) {
        Platform.FACEBOOK -> {
            require(acc.pageId.isNotBlank()) { "This account has no Facebook Page" }
            when {
                job.mediaType == MediaType.IMAGE -> meta.fbPhoto(acc.pageId, acc.token, file, job.caption)
                job.fbAsReel -> meta.fbReel(acc.pageId, acc.token, file, job.caption)
                else -> meta.fbVideo(acc.pageId, acc.token, file, job.caption)
            }
        }
        Platform.INSTAGRAM -> {
            require(acc.igUserId.isNotBlank()) { "No Instagram account is linked to this Page" }
            if (job.mediaType == MediaType.VIDEO) {
                meta.igReel(acc.igUserId, acc.token, file, job.caption)
            } else {
                require(acc.pageId.isNotBlank()) { "Instagram photo posts need the linked Facebook Page" }
                val url = meta.fbHostedImageUrl(acc.pageId, acc.token, file)
                meta.igImage(acc.igUserId, acc.token, url, job.caption)
            }
        }
    }
}
