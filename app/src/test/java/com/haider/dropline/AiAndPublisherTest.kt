package com.haider.dropline

import com.haider.dropline.data.Account
import com.haider.dropline.data.JobStatus
import com.haider.dropline.data.MediaType
import com.haider.dropline.data.Platform
import com.haider.dropline.data.PostJob
import com.haider.dropline.net.AiClient
import com.haider.dropline.net.AiException
import com.haider.dropline.data.AccountKind
import com.haider.dropline.net.MetaClient
import com.haider.dropline.net.TempHost
import com.haider.dropline.net.Updater
import com.haider.dropline.work.Publisher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File

class AiClientTest {
    private val server = MockWebServer()

    @After
    fun tearDown() = server.shutdown()

    private fun ai(): AiClient {
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        return AiClient(geminiBase = "$base/v1beta", pollinationsBase = "$base/gen", pollinationsLegacyBase = "$base/legacy")
    }

    private fun geminiReply(text: String) = MockResponse().setBody(
        JSONObject().put(
            "candidates",
            org.json.JSONArray().put(
                JSONObject().put("content", JSONObject().put("parts", org.json.JSONArray().put(JSONObject().put("text", text)))),
            ),
        ).toString(),
    )

    @Test
    fun captionSendsKeyAndImage() {
        server.enqueue(geminiReply("""{"caption":"Fresh fade Friday #barber"}"""))
        val c = ai().writeCaption("KEY1", "gemini-2.5-flash", "Barbershop in Lahore", "skin fade", byteArrayOf(1, 2, 3), true)
        assertEquals("Fresh fade Friday #barber", c)
        val r = server.takeRequest()
        assertEquals("/v1beta/models/gemini-2.5-flash:generateContent", r.requestUrl!!.encodedPath)
        assertEquals("KEY1", r.getHeader("x-goog-api-key"))
        val body = JSONObject(r.body.readUtf8())
        val parts = body.getJSONArray("contents").getJSONObject(0).getJSONArray("parts")
        assertTrue(parts.getJSONObject(0).getString("text").contains("Barbershop in Lahore"))
        assertEquals("AQID", parts.getJSONObject(1).getJSONObject("inline_data").getString("data"))
    }

    @Test
    fun fencedJsonIsAccepted() {
        server.enqueue(geminiReply("```json\n{\"image_prompt\":\"a barber chair at dusk\",\"caption\":\"New look\"}\n```"))
        val r = ai().remake("K", "m", "", "old", byteArrayOf(9))
        assertEquals("a barber chair at dusk", r.imagePrompt)
        assertEquals("New look", r.caption)
    }

    @Test
    fun missingKeyGivesClearError() {
        try {
            AiClient().writeCaption("", "m", "", "", null, false)
            fail()
        } catch (e: AiException) {
            assertTrue(e.message!!.contains("Gemini API key"))
        }
    }

    @Test
    fun geminiErrorSurfaces() {
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":{"message":"Quota exceeded"}}"""))
        try {
            ai().writeCaption("K", "m", "", "", null, false)
            fail()
        } catch (e: AiException) {
            assertTrue(e.message!!.contains("Quota exceeded"))
        }
    }

    @Test
    fun imageWithKeyUsesNewApi() {
        server.enqueue(MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(byteArrayOf(5, 6))))
        val bytes = ai().generateImage("a red chair", "PK", seed = 42)
        assertEquals(2, bytes.size)
        val r = server.takeRequest()
        assertEquals("/gen/image/a%20red%20chair", r.requestUrl!!.encodedPath)
        assertEquals("Bearer PK", r.getHeader("Authorization"))
        assertEquals("42", r.requestUrl!!.queryParameter("seed"))
        assertEquals("1350", r.requestUrl!!.queryParameter("height"))
    }

    @Test
    fun imageWithoutKeyUsesLegacy() {
        server.enqueue(MockResponse().setHeader("Content-Type", "image/jpeg").setBody("xx"))
        ai().generateImage("cat", "")
        val r = server.takeRequest()
        assertEquals("/legacy/prompt/cat", r.requestUrl!!.encodedPath)
        assertNull(r.getHeader("Authorization"))
    }

    @Test
    fun nonImageReplyIsAnError() {
        server.enqueue(MockResponse().setResponseCode(403).setHeader("Content-Type", "application/json").setBody("""{"error":"INVALID_API_KEY"}"""))
        try {
            ai().generateImage("cat", "bad")
            fail()
        } catch (e: AiException) {
            assertTrue(e.message!!.contains("INVALID_API_KEY"))
        }
    }
}

class PublisherTest {
    private lateinit var fake: FakeGraph
    private lateinit var media: File
    private val v = MetaClient.VERSION
    private val acc = Account("A", "FadeKit", "P1", "IG1", "fk", "TOKEN", "")

    @Before
    fun setUp() {
        fake = FakeGraph()
        media = File.createTempFile("media", ".mp4").apply { writeBytes(ByteArray(10)) }
    }

    @After
    fun tearDown() {
        fake.shutdown()
        media.delete()
    }

    private fun publisher(base: String) = Publisher(
        MetaClient(graphRoot = base, graphVideoRoot = base, ruploadRoot = base, igRoot = "$base/ig", pollDelayMs = 0, maxPolls = 3),
        TempHost(endpoint = "$base/litter"),
        now = { 1000L },
    )

    private fun job(type: MediaType, reel: Boolean = true) = PostJob(
        id = "J", igAccountId = "A", fbAccountId = "A", mediaPath = media.absolutePath, mediaType = type, caption = "cap",
        platforms = setOf(Platform.INSTAGRAM, Platform.FACEBOOK), fbAsReel = reel, scheduledAt = 0,
    )

    @Test
    fun videoToBothPlatforms() {
        fake.on("POST", "/$v/IG1/media", """{"id":"C1"}""")
            .on("POST", "/ig-api-upload/$v/C1", """{"success":true}""")
            .on("GET", "/$v/C1", """{"status_code":"FINISHED"}""")
            .on("POST", "/$v/IG1/media_publish", """{"id":"IGPOST"}""")
            .on("POST", "/$v/P1/video_reels", """{"video_id":"V1"}""")
            .on("POST", "/$v/P1/video_reels", """{"success":true}""")
            .on("POST", "/video-upload/$v/V1", """{"success":true}""")
        val done = publisher(fake.start()).publish(job(MediaType.VIDEO), acc, acc)
        assertEquals(JobStatus.DONE, done.status)
        assertEquals("IGPOST", done.results[Platform.INSTAGRAM]!!.postId)
        assertEquals("V1", done.results[Platform.FACEBOOK]!!.postId)
    }

    @Test
    fun partialFailureThenRetryOnlyRedoesFailedPlatform() {
        fake.on("POST", "/$v/IG1/media", """{"error":{"message":"API access blocked."}}""", 400)
            .on("POST", "/$v/P1/videos", """{"id":"FBV"}""")
        val base = fake.start()
        val first = publisher(base).publish(job(MediaType.VIDEO, reel = false), acc, acc)
        assertEquals(JobStatus.PARTIAL, first.status)
        assertTrue(first.results[Platform.INSTAGRAM]!!.error!!.contains("API access blocked."))
        assertEquals(setOf(Platform.INSTAGRAM), first.pending())

        val before = fake.paths().count { it == "POST /$v/P1/videos" }
        publisher(base).publish(first, acc, acc)
        assertEquals(before, fake.paths().count { it == "POST /$v/P1/videos" }) // Facebook not posted twice
    }

    @Test
    fun imageToInstagramGoesThroughHostedUrl() {
        fake.on("POST", "/$v/P1/photos", """{"id":"PH1"}""") // hosting upload
            .on("POST", "/$v/P1/photos", """{"id":"PH2","post_id":"P1_55"}""") // the real FB post
            .on("GET", "/$v/PH1", """{"images":[{"width":1080,"source":"https://cdn/x.jpg"}]}""")
            .on("POST", "/$v/IG1/media", """{"id":"C9"}""")
            .on("GET", "/$v/C9", """{"status_code":"FINISHED"}""")
            .on("POST", "/$v/IG1/media_publish", """{"id":"IGIMG"}""")
        val j = job(MediaType.IMAGE).copy(platforms = linkedSetOf(Platform.INSTAGRAM, Platform.FACEBOOK))
        val done = publisher(fake.start()).publish(j, acc, acc)
        assertEquals(JobStatus.DONE, done.status)
        val igCreate = fake.requests.first { it.requestUrl!!.encodedPath == "/$v/IG1/media" }.body.readUtf8()
        assertTrue(igCreate.contains("image_url=https%3A%2F%2Fcdn%2Fx.jpg"))
        assertEquals("P1_55", done.results[Platform.FACEBOOK]!!.postId)
    }

    @Test
    fun missingFileFailsWithoutCallingMeta() {
        media.delete()
        val done = publisher(fake.start()).publish(job(MediaType.VIDEO), acc, acc)
        assertEquals(JobStatus.FAILED, done.status)
        assertTrue(fake.requests.isEmpty())
    }

    @Test
    fun accountWithoutInstagram() {
        fake.on("POST", "/$v/P1/video_reels", """{"video_id":"V1"}""")
            .on("POST", "/$v/P1/video_reels", """{"success":true}""")
            .on("POST", "/video-upload/$v/V1", """{"success":true}""")
        val done = publisher(fake.start()).publish(job(MediaType.VIDEO), acc.copy(igUserId = ""), acc)
        assertEquals(JobStatus.PARTIAL, done.status)
        assertFalse(done.results[Platform.INSTAGRAM]!!.ok)
    }

    @Test
    fun jobJsonRoundTrip() {
        val j = job(MediaType.IMAGE).copy(status = JobStatus.PARTIAL, source = "remake")
        val done = publisher(fake.start()).publish(j.copy(mediaPath = "/nope"), acc, acc)
        val back = PostJob.fromJson(JSONObject(done.toJson().toString()))
        assertEquals(done, back)
    }

    private val igOnly = Account("B", "@solo", "", "IGX", "solo", "IGTOKEN", "", AccountKind.INSTAGRAM_ONLY)
    private val fbOnly = Account("C", "Shop Page", "P9", "", "", "PT9", "")

    @Test
    fun instagramOnlyVideoGoesByTempLinkOnInstagramHost() {
        fake.on("POST", "/litter", "https://litter.catbox.moe/abc.mp4")
            .on("POST", "/ig/$v/IGX/media", """{"id":"C5"}""")
            .on("GET", "/ig/$v/C5", """{"status_code":"FINISHED"}""")
            .on("POST", "/ig/$v/IGX/media_publish", """{"id":"IGV"}""")
            .on("POST", "/$v/P9/video_reels", """{"video_id":"V9"}""")
            .on("POST", "/$v/P9/video_reels", """{"success":true}""")
            .on("POST", "/video-upload/$v/V9", """{"success":true}""")
        val j = job(MediaType.VIDEO).copy(igAccountId = "B", fbAccountId = "C")
        val done = publisher(fake.start()).publish(j, igOnly, fbOnly)
        assertEquals(JobStatus.DONE, done.status)
        assertEquals("IGV", done.results[Platform.INSTAGRAM]!!.postId)
        assertEquals("V9", done.results[Platform.FACEBOOK]!!.postId)
        val create = fake.requests.first { it.requestUrl!!.encodedPath == "/ig/$v/IGX/media" }
        val form = create.body.readUtf8()
        assertTrue(form.contains("video_url=https%3A%2F%2Flitter.catbox.moe%2Fabc.mp4"))
        assertTrue(form.contains("access_token=IGTOKEN"))
        // the Facebook part used the Page's own token, not the Instagram one
        val fbStart = fake.requests.first { it.requestUrl!!.encodedPath == "/$v/P9/video_reels" }
        assertTrue(fbStart.body.readUtf8().contains("access_token=PT9"))
        // nothing went through Facebook-login Instagram endpoints
        assertTrue(fake.paths().none { it.startsWith("POST /ig-api-upload") || it == "POST /$v/IGX/media" })
    }

    @Test
    fun instagramOnlyImage() {
        fake.on("POST", "/litter", "https://litter.catbox.moe/p.jpg")
            .on("POST", "/ig/$v/IGX/media", """{"id":"C6"}""")
            .on("GET", "/ig/$v/C6", """{"status_code":"FINISHED"}""")
            .on("POST", "/ig/$v/IGX/media_publish", """{"id":"IGP"}""")
        val j = job(MediaType.IMAGE).copy(igAccountId = "B", fbAccountId = null, platforms = setOf(Platform.INSTAGRAM))
        val done = publisher(fake.start()).publish(j, igOnly, null)
        assertEquals(JobStatus.DONE, done.status)
        assertTrue(fake.requests.first { it.requestUrl!!.encodedPath == "/ig/$v/IGX/media" }.body.readUtf8()
            .contains("image_url=https%3A%2F%2Flitter.catbox.moe%2Fp.jpg"))
    }

    @Test
    fun tempHostFailureIsReported() {
        fake.on("POST", "/litter", "File too large", 413)
        val j = job(MediaType.VIDEO).copy(igAccountId = "B", fbAccountId = null, platforms = setOf(Platform.INSTAGRAM))
        val done = publisher(fake.start()).publish(j, igOnly, null)
        assertEquals(JobStatus.FAILED, done.status)
        assertTrue(done.results[Platform.INSTAGRAM]!!.error!!.contains("temporary link"))
    }

    @Test
    fun facebookTargetWithoutPageIsRejected() {
        val j = job(MediaType.VIDEO).copy(igAccountId = null, fbAccountId = "B", platforms = setOf(Platform.FACEBOOK))
        val done = publisher(fake.start()).publish(j, null, igOnly)
        assertEquals(JobStatus.FAILED, done.status)
        assertTrue(done.results[Platform.FACEBOOK]!!.error!!.contains("no Facebook Page"))
    }

    @Test
    fun oldSavedJobsStillLoad() {
        val old = JSONObject("""{"id":"J1","accountId":"A","mediaPath":"/x","mediaType":"VIDEO","caption":"c",
            "platforms":["INSTAGRAM"],"fbAsReel":true,"scheduledAt":5,"status":"SCHEDULED","results":{}}""")
        val j = PostJob.fromJson(old)
        assertEquals("A", j.igAccountId)
        assertNull(j.fbAccountId)
    }
}

class InstagramLoginAndUpdaterTest {
    private val fake = FakeGraph()
    private val v = MetaClient.VERSION

    @After
    fun tearDown() = fake.shutdown()

    @Test
    fun lookupInstagramUsesUserId() {
        fake.on("GET", "/ig/$v/me", """{"id":"APPSCOPED","user_id":"1784","username":"solo","account_type":"BUSINESS"}""")
        val base = fake.start()
        val info = MetaClient(igRoot = "$base/ig").lookupInstagram("T")
        assertEquals("1784", info.igUserId)
        assertEquals("solo", info.username)
    }

    @Test
    fun refreshInstagramToken() {
        fake.on("GET", "/ig/refresh_access_token", """{"access_token":"NEW","token_type":"bearer","expires_in":5183944}""")
        val base = fake.start()
        assertEquals("NEW", MetaClient(igRoot = "$base/ig").refreshInstagramToken("OLD"))
        val r = fake.requests.first().requestUrl!!
        assertEquals("ig_refresh_token", r.queryParameter("grant_type"))
        assertEquals("OLD", r.queryParameter("access_token"))
    }

    private val release = """{"tag_name":"v1.0.7","body":"Separate Instagram and Facebook accounts",
        "assets":[{"name":"Dropline-1.0.7.apk","size":7500000,"browser_download_url":"https://github.com/x/releases/download/v1.0.7/Dropline-1.0.7.apk"}]}"""

    @Test
    fun updaterFindsNewerBuild() {
        fake.on("GET", "/repos/${Updater.REPO}/releases/latest", release)
        val base = fake.start()
        val rel = Updater(api = base).check(currentBuild = 4)!!
        assertEquals(7, rel.build)
        assertTrue(rel.apkUrl.endsWith("Dropline-1.0.7.apk"))
    }

    @Test
    fun updaterSaysUpToDate() {
        fake.on("GET", "/repos/${Updater.REPO}/releases/latest", release)
        val base = fake.start()
        assertNull(Updater(api = base).check(currentBuild = 7))
    }

    @Test
    fun updaterReportsPrivateOrMissingRepo() {
        fake.on("GET", "/repos/${Updater.REPO}/releases/latest", """{"message":"Not Found"}""", 404)
        val base = fake.start()
        try {
            Updater(api = base).check(1)
            fail()
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("public"))
        }
    }

    @Test
    fun buildNumberParsing() {
        assertEquals(12, Updater.buildNumber("v1.0.12"))
        assertNull(Updater.buildNumber("latest"))
    }
}
