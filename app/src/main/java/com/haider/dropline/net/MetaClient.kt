package com.haider.dropline.net

import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class GraphException(message: String) : Exception(message)

object Http {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.MINUTES)
            .writeTimeout(15, TimeUnit.MINUTES)
            .build()
    }
}

/**
 * Talks to Meta's Graph API with a Facebook Page token.
 * Base URLs are parameters so tests can point them at a fake server.
 */
class MetaClient(
    private val http: OkHttpClient = Http.client,
    graphRoot: String = "https://graph.facebook.com",
    graphVideoRoot: String = "https://graph-video.facebook.com",
    private val ruploadRoot: String = "https://rupload.facebook.com",
    private val igRoot: String = "https://graph.instagram.com",
    private val pollDelayMs: Long = 5000,
    private val maxPolls: Int = 120,
) {
    companion object {
        const val VERSION = "v26.0"
    }

    private val graph = "${graphRoot.trimEnd('/')}/$VERSION"
    private val graphVideo = "${graphVideoRoot.trimEnd('/')}/$VERSION"
    private val igGraph = "${igRoot.trimEnd('/')}/$VERSION"

    data class PageInfo(
        val pageId: String,
        val pageName: String,
        val pageToken: String,
        val igUserId: String,
        val igUsername: String,
    )

    data class IgMedia(
        val id: String,
        val caption: String,
        val mediaType: String,
        val imageUrl: String,
        val permalink: String,
        val timestamp: String,
    )

    // ---------- account lookup ----------

    /**
     * Works with either token kind:
     * a user token lists every Page the user manages (with each Page's own token);
     * a Page token returns just that Page.
     */
    fun lookupPages(token: String): List<PageInfo> {
        val fields = "id,name,access_token,instagram_business_account{id,username}"
        val userPages = try {
            val j = get("/me/accounts", token, mapOf("fields" to fields, "limit" to "100"))
            val arr = j.optJSONArray("data")
            if (arr == null) null else (0 until arr.length()).map { pageInfo(arr.getJSONObject(it), token) }
        } catch (e: GraphException) {
            null // a Page token can't read /me/accounts
        }
        if (!userPages.isNullOrEmpty()) return userPages
        val me = get("/me", token, mapOf("fields" to "id,name,instagram_business_account{id,username}"))
        if (!me.has("instagram_business_account") && userPages != null) {
            throw GraphException("This token isn't for a Facebook Page, and it doesn't manage any Pages.")
        }
        return listOf(pageInfo(me, token))
    }

    private fun pageInfo(j: JSONObject, fallbackToken: String): PageInfo {
        val ig = j.optJSONObject("instagram_business_account")
        return PageInfo(
            pageId = j.getString("id"),
            pageName = j.optString("name"),
            pageToken = j.optString("access_token").ifBlank { fallbackToken },
            igUserId = ig?.optString("id").orEmpty(),
            igUsername = ig?.optString("username").orEmpty(),
        )
    }

    // ---------- Facebook ----------

    fun fbPhoto(pageId: String, token: String, file: File, caption: String): String {
        val j = postMultipart(graph, "/$pageId/photos", token, mapOf("caption" to caption), file, "image/jpeg")
        return j.optString("post_id").ifBlank { j.getString("id") }
    }

    /** Uploads an unpublished photo to the Page and returns its Facebook CDN URL (used for Instagram image posts). */
    fun fbHostedImageUrl(pageId: String, token: String, file: File): String {
        val j = postMultipart(
            graph, "/$pageId/photos", token,
            mapOf("published" to "false", "temporary" to "true"), file, "image/jpeg",
        )
        val info = get("/${j.getString("id")}", token, mapOf("fields" to "images"))
        val images = info.optJSONArray("images") ?: throw GraphException("Facebook returned no image URL")
        var best: JSONObject? = null
        for (i in 0 until images.length()) {
            val im = images.getJSONObject(i)
            if (best == null || im.optInt("width") > best.optInt("width")) best = im
        }
        return best?.optString("source")?.takeIf { it.isNotBlank() }
            ?: throw GraphException("Facebook returned no image URL")
    }

    fun fbVideo(pageId: String, token: String, file: File, description: String): String {
        val j = postMultipart(graphVideo, "/$pageId/videos", token, mapOf("description" to description), file, "video/mp4")
        return j.getString("id")
    }

    fun fbReel(pageId: String, token: String, file: File, description: String): String {
        val start = postForm("/$pageId/video_reels", token, mapOf("upload_phase" to "start"))
        val videoId = start.getString("video_id")
        val up = uploadBinary("$ruploadRoot/video-upload/$VERSION/$videoId", token, file)
        if (!up.optBoolean("success", false)) throw GraphException("Facebook reel upload failed: $up")
        val fin = postForm(
            "/$pageId/video_reels", token,
            mapOf(
                "upload_phase" to "finish",
                "video_id" to videoId,
                "video_state" to "PUBLISHED",
                "description" to description,
            ),
        )
        if (!fin.optBoolean("success", false)) throw GraphException("Facebook didn't accept the reel: $fin")
        return videoId
    }

    // ---------- Instagram ----------

    fun igImage(igUserId: String, token: String, imageUrl: String, caption: String): String {
        val c = postForm("/$igUserId/media", token, mapOf("image_url" to imageUrl, "caption" to caption))
        val id = c.getString("id")
        waitReady(id, token)
        return publish(igUserId, id, token)
    }

    fun igReel(igUserId: String, token: String, file: File, caption: String): String {
        val c = postForm(
            "/$igUserId/media", token,
            mapOf(
                "media_type" to "REELS",
                "upload_type" to "resumable",
                "caption" to caption,
                "share_to_feed" to "true",
            ),
        )
        val id = c.getString("id")
        val up = uploadBinary("$ruploadRoot/ig-api-upload/$VERSION/$id", token, file)
        if (up.has("success") && !up.optBoolean("success")) throw GraphException("Instagram video upload failed: $up")
        waitReady(id, token)
        return publish(igUserId, id, token)
    }

    fun igRecentMedia(igUserId: String, token: String, instagramLogin: Boolean = false, limit: Int = 24): List<IgMedia> {
        val j = get(
            "/$igUserId/media", token,
            mapOf(
                "fields" to "id,caption,media_type,media_url,thumbnail_url,permalink,timestamp",
                "limit" to limit.toString(),
            ),
            if (instagramLogin) igGraph else graph,
        )
        val arr = j.optJSONArray("data") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val m = arr.getJSONObject(i)
            val type = m.optString("media_type")
            val url = if (type == "VIDEO") m.optString("thumbnail_url") else m.optString("media_url")
            IgMedia(
                id = m.getString("id"),
                caption = m.optString("caption"),
                mediaType = type,
                imageUrl = url.ifBlank { m.optString("media_url") },
                permalink = m.optString("permalink"),
                timestamp = m.optString("timestamp"),
            )
        }.filter { it.imageUrl.isNotBlank() }
    }

    // ---------- Instagram without Facebook (Instagram Login token, graph.instagram.com) ----------

    data class IgAccountInfo(val igUserId: String, val username: String, val accountType: String)

    fun lookupInstagram(token: String): IgAccountInfo {
        val j = get("/me", token, mapOf("fields" to "user_id,username,account_type"), igGraph)
        val id = j.optString("user_id").ifBlank { j.optString("id") }
        if (id.isBlank()) throw GraphException("Instagram didn't return an account for this token")
        return IgAccountInfo(id, j.optString("username"), j.optString("account_type"))
    }

    /** Long-lived Instagram tokens last 60 days; refreshing gives a fresh 60 days (token must be at least 24h old). */
    fun refreshInstagramToken(token: String): String {
        val url = "${igRoot.trimEnd('/')}/refresh_access_token".toHttpUrl().newBuilder()
            .addQueryParameter("grant_type", "ig_refresh_token")
            .addQueryParameter("access_token", token)
            .build()
        val j = call(Request.Builder().url(url).get().build())
        return j.optString("access_token").ifBlank { throw GraphException("Instagram didn't return a new token") }
    }

    /** Instagram Login can't take a direct upload, so media goes in by public URL. */
    fun igReelFromUrl(igUserId: String, token: String, videoUrl: String, caption: String): String {
        val c = postForm(
            "/$igUserId/media", token,
            mapOf("media_type" to "REELS", "video_url" to videoUrl, "caption" to caption, "share_to_feed" to "true"),
            igGraph,
        )
        val id = c.getString("id")
        waitReady(id, token, igGraph)
        return publish(igUserId, id, token, igGraph)
    }

    fun igImageInstagramLogin(igUserId: String, token: String, imageUrl: String, caption: String): String {
        val c = postForm("/$igUserId/media", token, mapOf("image_url" to imageUrl, "caption" to caption), igGraph)
        val id = c.getString("id")
        waitReady(id, token, igGraph)
        return publish(igUserId, id, token, igGraph)
    }

    fun download(url: String): ByteArray {
        http.newCall(Request.Builder().url(url).get().build()).execute().use { r ->
            if (!r.isSuccessful) throw GraphException("Couldn't download image (HTTP ${r.code})")
            return r.body?.bytes() ?: ByteArray(0)
        }
    }

    private fun waitReady(containerId: String, token: String, base: String = graph) {
        repeat(maxPolls) {
            val s = get("/$containerId", token, mapOf("fields" to "status_code,status"), base)
            when (s.optString("status_code")) {
                "FINISHED" -> return
                "ERROR", "EXPIRED" -> throw GraphException(
                    "Instagram couldn't process the media: ${s.optString("status").ifBlank { s.optString("status_code") }}",
                )
            }
            if (pollDelayMs > 0) Thread.sleep(pollDelayMs)
        }
        throw GraphException("Instagram took too long to process the media")
    }

    private fun publish(igUserId: String, creationId: String, token: String, base: String = graph): String =
        postForm("/$igUserId/media_publish", token, mapOf("creation_id" to creationId), base).getString("id")

    // ---------- HTTP helpers ----------

    private fun call(req: Request): JSONObject {
        http.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            val json = try {
                JSONObject(body)
            } catch (e: Exception) {
                throw GraphException("${req.url.encodedPath} failed (HTTP ${r.code}): ${body.take(200)}")
            }
            if (!r.isSuccessful || json.has("error")) {
                val err = json.optJSONObject("error")
                val msg = err?.optString("error_user_msg")?.takeIf { it.isNotBlank() }
                    ?: err?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: body.take(200)
                throw GraphException("${req.url.encodedPath} failed (${r.code}): $msg")
            }
            return json
        }
    }

    private fun get(path: String, token: String, params: Map<String, String> = emptyMap(), base: String = graph): JSONObject {
        val b = (base + path).toHttpUrl().newBuilder()
        params.forEach { (k, v) -> b.addQueryParameter(k, v) }
        b.addQueryParameter("access_token", token)
        return call(Request.Builder().url(b.build()).get().build())
    }

    private fun postForm(path: String, token: String, params: Map<String, String>, base: String = graph): JSONObject {
        val fb = FormBody.Builder()
        params.forEach { (k, v) -> fb.add(k, v) }
        fb.add("access_token", token)
        return call(Request.Builder().url(base + path).post(fb.build()).build())
    }

    private fun postMultipart(
        base: String, path: String, token: String, params: Map<String, String>, file: File, mime: String,
    ): JSONObject {
        val mb = MultipartBody.Builder().setType(MultipartBody.FORM)
        params.forEach { (k, v) -> mb.addFormDataPart(k, v) }
        mb.addFormDataPart("access_token", token)
        mb.addFormDataPart("source", file.name, file.asRequestBody(mime.toMediaType()))
        return call(Request.Builder().url(base + path).post(mb.build()).build())
    }

    private fun uploadBinary(url: String, token: String, file: File): JSONObject {
        val req = Request.Builder().url(url)
            .header("Authorization", "OAuth $token")
            .header("offset", "0")
            .header("file_size", file.length().toString())
            .post(file.asRequestBody("application/octet-stream".toMediaType()))
            .build()
        return call(req)
    }
}
