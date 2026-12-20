package com.haider.dropline.work

import com.haider.dropline.data.Account
import com.haider.dropline.data.AccountKind
import com.haider.dropline.data.JobStatus
import com.haider.dropline.data.MediaType
import com.haider.dropline.data.Platform
import com.haider.dropline.data.PlatformResult
import com.haider.dropline.data.PostJob
import com.haider.dropline.net.MetaClient
import com.haider.dropline.net.TempHost
import java.io.File

/**
 * Posts one job to every platform it still needs. Instagram and Facebook can use
 * different accounts. Pure logic, no Android, so it is unit tested.
 */
class Publisher(
    private val meta: MetaClient,
    private val tempHost: TempHost = TempHost(),
    private val now: () -> Long = { System.currentTimeMillis() },
) {

    fun publish(job: PostJob, igAccount: Account?, fbAccount: Account?): PostJob {
        val file = File(job.mediaPath)
        val results = job.results.toMutableMap()
        if (!file.exists()) {
            job.pending().forEach { results[it] = PlatformResult(false, null, "The media file is missing from the phone", now()) }
            return job.copy(status = JobStatus.FAILED, results = results)
        }
        for (p in job.pending()) {
            results[p] = try {
                val id = when (p) {
                    Platform.INSTAGRAM -> postInstagram(job, igAccount ?: error("The Instagram account for this post was removed"), file)
                    Platform.FACEBOOK -> postFacebook(job, fbAccount ?: error("The Facebook Page for this post was removed"), file)
                }
                PlatformResult(true, id, null, now())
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

    private fun postFacebook(job: PostJob, acc: Account, file: File): String {
        require(acc.hasFacebook) { "${acc.name} has no Facebook Page" }
        return when {
            job.mediaType == MediaType.IMAGE -> meta.fbPhoto(acc.pageId, acc.token, file, job.caption)
            job.fbAsReel -> meta.fbReel(acc.pageId, acc.token, file, job.caption)
            else -> meta.fbVideo(acc.pageId, acc.token, file, job.caption)
        }
    }

    private fun postInstagram(job: PostJob, acc: Account, file: File): String {
        require(acc.hasInstagram) { "${acc.name} has no Instagram account" }
        return if (acc.kind == AccountKind.INSTAGRAM_ONLY) {
            val mime = if (job.mediaType == MediaType.VIDEO) "video/mp4" else "image/jpeg"
            val url = tempHost.upload(file, mime)
            if (job.mediaType == MediaType.VIDEO) meta.igReelFromUrl(acc.igUserId, acc.token, url, job.caption)
            else meta.igImageInstagramLogin(acc.igUserId, acc.token, url, job.caption)
        } else if (job.mediaType == MediaType.VIDEO) {
            meta.igReel(acc.igUserId, acc.token, file, job.caption)
        } else {
            val url = meta.fbHostedImageUrl(acc.pageId, acc.token, file)
            meta.igImage(acc.igUserId, acc.token, url, job.caption)
        }
    }
}
