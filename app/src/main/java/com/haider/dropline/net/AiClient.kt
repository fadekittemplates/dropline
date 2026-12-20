package com.haider.dropline.net

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

class AiException(message: String) : Exception(message)

/**
 * Gemini (free API key) writes captions and image prompts.
 * Pollinations draws the images (free key from enter.pollinations.ai, or the keyless legacy endpoint).
 */
class AiClient(
    private val http: OkHttpClient = Http.client,
    private val geminiBase: String = "https://generativelanguage.googleapis.com/v1beta",
    private val pollinationsBase: String = "https://gen.pollinations.ai",
    private val pollinationsLegacyBase: String = "https://image.pollinations.ai",
) {
    data class Remake(val imagePrompt: String, val caption: String)

    fun writeCaption(
        key: String, model: String, notes: String, hint: String, frameJpeg: ByteArray?, isVideo: Boolean,
    ): String {
        val what = if (isVideo) "a frame from the video" else "the image"
        val prompt = """
            You write social media captions for Instagram and Facebook.
            About this account: ${notes.ifBlank { "(no notes)" }}
            What the user says this post is about: ${hint.ifBlank { "(nothing, work it out from the picture)" }}
            The attached picture is $what.
            Write one caption: a strong first line, then 1 to 3 short lines, a call to action if the account notes mention a link or shop,
            then 5 to 8 relevant hashtags on the last line. Plain text, no quotes around it, no more than 2 emojis.
            Reply as JSON: {"caption": "..."}
        """.trimIndent()
        val j = gemini(key, model, prompt, frameJpeg)
        return j.optString("caption").trim().ifBlank { throw AiException("Gemini returned an empty caption") }
    }

    fun remake(key: String, model: String, notes: String, oldCaption: String, oldImageJpeg: ByteArray): Remake {
        val prompt = """
            The attached picture is one of this account's past posts. Its caption was:
            "${oldCaption.take(1500)}"
            About this account: ${notes.ifBlank { "(no notes)" }}
            Plan a NEW, original post in the same style, subject area and color mood. Do not copy it.
            1. image_prompt: a prompt for an image generator, at most 70 words, vertical 4:5 photo or illustration,
               describe subject, setting, lighting, colors and style. Avoid text and letters in the image.
            2. caption: a fresh caption in the account's voice with 5 to 8 hashtags on the last line.
            Reply as JSON: {"image_prompt": "...", "caption": "..."}
        """.trimIndent()
        val j = gemini(key, model, prompt, oldImageJpeg)
        val ip = j.optString("image_prompt").trim()
        if (ip.isBlank()) throw AiException("Gemini didn't return an image prompt")
        return Remake(ip, j.optString("caption").trim())
    }

    fun gemini(key: String, model: String, prompt: String, jpeg: ByteArray?): JSONObject {
        if (key.isBlank()) throw AiException("Add your free Gemini API key in Settings first")
        val parts = JSONArray().put(JSONObject().put("text", prompt))
        if (jpeg != null) {
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject().put("mime_type", "image/jpeg").put("data", Base64.getEncoder().encodeToString(jpeg)),
                ),
            )
        }
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", 0.9))
        val req = Request.Builder()
            .url("${geminiBase.trimEnd('/')}/models/${model.trim()}:generateContent")
            .header("x-goog-api-key", key.trim())
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                throw AiException("Gemini error (HTTP ${r.code}): ${text.take(200)}")
            }
            if (!r.isSuccessful || json.has("error")) {
                val msg = json.optJSONObject("error")?.optString("message").orEmpty().ifBlank { text.take(200) }
                throw AiException("Gemini error (HTTP ${r.code}): $msg")
            }
            val cand = json.optJSONArray("candidates")?.optJSONObject(0)
                ?: throw AiException("Gemini returned nothing (it may have blocked the request)")
            val ps = cand.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
            val out = StringBuilder()
            for (i in 0 until ps.length()) out.append(ps.getJSONObject(i).optString("text"))
            return parseLooseJson(out.toString())
        }
    }

    fun generateImage(prompt: String, pollinationsKey: String, width: Int = 1080, height: Int = 1350, seed: Int = 0): ByteArray {
        val useKey = pollinationsKey.isNotBlank()
        val base = (if (useKey) pollinationsBase else pollinationsLegacyBase).trimEnd('/').toHttpUrl().newBuilder()
        if (useKey) base.addPathSegment("image") else base.addPathSegment("prompt")
        base.addPathSegment(prompt)
            .addQueryParameter("width", width.toString())
            .addQueryParameter("height", height.toString())
            .addQueryParameter("seed", seed.toString())
            .addQueryParameter("nologo", "true")
        if (useKey) base.addQueryParameter("model", "flux")
        val rb = Request.Builder().url(base.build()).get()
        if (useKey) rb.header("Authorization", "Bearer ${pollinationsKey.trim()}")
        http.newCall(rb.build()).execute().use { r ->
            val type = r.header("Content-Type").orEmpty()
            if (!r.isSuccessful || !type.startsWith("image/")) {
                val t = r.body?.string().orEmpty().take(200)
                throw AiException("Image generator error (HTTP ${r.code}): $t")
            }
            return r.body?.bytes() ?: throw AiException("Image generator returned nothing")
        }
    }

    companion object {
        /** Gemini sometimes wraps JSON in ```json fences even when asked not to. */
        fun parseLooseJson(text: String): JSONObject {
            val t = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            return try {
                JSONObject(t)
            } catch (e: Exception) {
                val s = t.indexOf('{')
                val e2 = t.lastIndexOf('}')
                if (s >= 0 && e2 > s) {
                    try {
                        return JSONObject(t.substring(s, e2 + 1))
                    } catch (_: Exception) {
                    }
                }
                throw AiException("Gemini's answer wasn't in the expected format")
            }
        }
    }
}
