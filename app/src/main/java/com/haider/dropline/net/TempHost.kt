package com.haider.dropline.net

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File

/**
 * Temporary public link for a file (Litterbox by catbox.moe, deleted after 24h).
 * Only used for Instagram accounts without a Facebook Page, because Instagram Login
 * can't accept a direct upload and fetches the media from a URL instead.
 * The file is uploaded at posting time, not before.
 */
class TempHost(
    private val http: OkHttpClient = Http.client,
    private val endpoint: String = "https://litterbox.catbox.moe/resources/internals/api.php",
) {
    fun upload(file: File, mime: String): String {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("reqtype", "fileupload")
            .addFormDataPart("time", "24h")
            .addFormDataPart("fileToUpload", file.name, file.asRequestBody(mime.toMediaType()))
            .build()
        http.newCall(Request.Builder().url(endpoint).post(body).build()).execute().use { r ->
            val text = r.body?.string().orEmpty().trim()
            if (!r.isSuccessful || !text.startsWith("https://")) {
                throw GraphException("Couldn't make a temporary link for Instagram (HTTP ${r.code}): ${text.take(150)}")
            }
            return text
        }
    }
}
