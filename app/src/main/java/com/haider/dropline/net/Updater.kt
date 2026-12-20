package com.haider.dropline.net

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * Checks the GitHub repo's latest release. Tags look like v1.0.N, where N is the
 * build number (= the app's versionCode), so "newer" means a bigger N.
 */
class Updater(
    private val http: OkHttpClient = Http.client,
    private val api: String = "https://api.github.com",
    private val repo: String = REPO,
) {
    companion object {
        const val REPO = "fadekittemplates/dropline"

        fun buildNumber(tag: String): Int? = tag.trim().removePrefix("v").split('.').lastOrNull()?.toIntOrNull()
    }

    data class Release(val tag: String, val build: Int, val apkUrl: String, val notes: String, val sizeBytes: Long)

    /** Returns the latest release if it is newer than [currentBuild], else null. */
    fun check(currentBuild: Int): Release? {
        val req = Request.Builder().url("${api.trimEnd('/')}/repos/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        http.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (r.code == 404) throw IllegalStateException("No releases found (is the repo public?)")
            if (!r.isSuccessful) throw IllegalStateException("Update check failed (HTTP ${r.code})")
            val j = JSONObject(text)
            val tag = j.optString("tag_name")
            val build = buildNumber(tag) ?: throw IllegalStateException("Unexpected release tag: $tag")
            val assets = j.optJSONArray("assets")
            var url = ""
            var size = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk")) {
                        url = a.optString("browser_download_url")
                        size = a.optLong("size")
                        break
                    }
                }
            }
            if (url.isBlank()) throw IllegalStateException("The latest release has no APK file")
            return if (build > currentBuild) Release(tag, build, url, j.optString("body"), size) else null
        }
    }

    fun download(rel: Release, dest: File, onProgress: (Float) -> Unit = {}): File {
        dest.parentFile?.mkdirs()
        http.newCall(Request.Builder().url(rel.apkUrl).build()).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("Download failed (HTTP ${r.code})")
            val body = r.body ?: throw IllegalStateException("Empty download")
            val total = body.contentLength().takeIf { it > 0 } ?: rel.sizeBytes
            body.byteStream().use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
        }
        return dest
    }
}
