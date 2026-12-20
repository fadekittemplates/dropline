package com.haider.dropline.data

import org.json.JSONArray
import org.json.JSONObject

enum class MediaType { VIDEO, IMAGE }

enum class Platform(val label: String) { INSTAGRAM("Instagram"), FACEBOOK("Facebook") }

enum class JobStatus(val label: String) {
    SCHEDULED("Scheduled"),
    POSTING("Posting"),
    DONE("Posted"),
    PARTIAL("Partly posted"),
    FAILED("Failed"),
}

/** One Facebook Page, plus the Instagram account linked to it (if any). */
data class Account(
    val id: String,
    val name: String,
    val pageId: String,
    val igUserId: String,
    val igUsername: String,
    val token: String,
    val notes: String,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("pageId", pageId)
        .put("igUserId", igUserId).put("igUsername", igUsername)
        .put("token", token).put("notes", notes)

    companion object {
        fun fromJson(j: JSONObject) = Account(
            id = j.getString("id"),
            name = j.optString("name"),
            pageId = j.optString("pageId"),
            igUserId = j.optString("igUserId"),
            igUsername = j.optString("igUsername"),
            token = j.optString("token"),
            notes = j.optString("notes"),
        )
    }
}

data class PlatformResult(val ok: Boolean, val postId: String?, val error: String?, val at: Long) {
    fun toJson(): JSONObject = JSONObject().put("ok", ok).put("postId", postId ?: JSONObject.NULL)
        .put("error", error ?: JSONObject.NULL).put("at", at)

    companion object {
        fun fromJson(j: JSONObject) = PlatformResult(
            ok = j.optBoolean("ok"),
            postId = if (j.isNull("postId")) null else j.optString("postId"),
            error = if (j.isNull("error")) null else j.optString("error"),
            at = j.optLong("at"),
        )
    }
}

data class PostJob(
    val id: String,
    val accountId: String,
    val mediaPath: String,
    val mediaType: MediaType,
    val caption: String,
    val platforms: Set<Platform>,
    val fbAsReel: Boolean,
    val scheduledAt: Long,
    val status: JobStatus = JobStatus.SCHEDULED,
    val results: Map<Platform, PlatformResult> = emptyMap(),
    val source: String = "upload",
) {
    /** Platforms that still need posting (so a retry never double-posts). */
    fun pending(): Set<Platform> = platforms.filter { results[it]?.ok != true }.toSet()

    fun toJson(): JSONObject {
        val res = JSONObject()
        results.forEach { (p, r) -> res.put(p.name, r.toJson()) }
        return JSONObject()
            .put("id", id).put("accountId", accountId).put("mediaPath", mediaPath)
            .put("mediaType", mediaType.name).put("caption", caption)
            .put("platforms", JSONArray(platforms.map { it.name }))
            .put("fbAsReel", fbAsReel).put("scheduledAt", scheduledAt)
            .put("status", status.name).put("results", res).put("source", source)
    }

    companion object {
        fun fromJson(j: JSONObject): PostJob {
            val plats = j.optJSONArray("platforms") ?: JSONArray()
            val res = j.optJSONObject("results") ?: JSONObject()
            val results = mutableMapOf<Platform, PlatformResult>()
            res.keys().forEach { k ->
                val p = Platform.entries.firstOrNull { it.name == k }
                if (p != null) results[p] = PlatformResult.fromJson(res.getJSONObject(k))
            }
            return PostJob(
                id = j.getString("id"),
                accountId = j.optString("accountId"),
                mediaPath = j.optString("mediaPath"),
                mediaType = MediaType.valueOf(j.optString("mediaType", "VIDEO")),
                caption = j.optString("caption"),
                platforms = (0 until plats.length()).mapNotNull { i ->
                    Platform.entries.firstOrNull { it.name == plats.getString(i) }
                }.toSet(),
                fbAsReel = j.optBoolean("fbAsReel", true),
                scheduledAt = j.optLong("scheduledAt"),
                status = JobStatus.entries.firstOrNull { it.name == j.optString("status") } ?: JobStatus.SCHEDULED,
                results = results,
                source = j.optString("source", "upload"),
            )
        }
    }
}
