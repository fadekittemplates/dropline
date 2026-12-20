package com.haider.dropline

import com.haider.dropline.net.GraphException
import com.haider.dropline.net.MetaClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** A fake Graph API: routes are "METHOD /path" -> list of bodies served in order (last one repeats). */
class FakeGraph {
    val server = MockWebServer()
    val requests = CopyOnWriteArrayList<RecordedRequest>()
    private val routes = mutableMapOf<String, MutableList<Pair<Int, String>>>()

    fun on(method: String, path: String, body: String, code: Int = 200): FakeGraph {
        routes.getOrPut("$method $path") { mutableListOf() }.add(code to body)
        return this
    }

    fun start(): String {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                val key = "${request.method} ${request.requestUrl!!.encodedPath}"
                val list = routes[key] ?: return MockResponse().setResponseCode(404)
                    .setBody("""{"error":{"message":"no fake route for $key"}}""")
                val (code, body) = if (list.size > 1) list.removeAt(0) else list[0]
                return MockResponse().setResponseCode(code).setBody(body)
            }
        }
        server.start()
        return server.url("/").toString().trimEnd('/')
    }

    fun paths(): List<String> = requests.map { "${it.method} ${it.requestUrl!!.encodedPath}" }
    fun shutdown() = server.shutdown()
}

class MetaClientTest {
    private lateinit var fake: FakeGraph
    private lateinit var file: File
    private val v = MetaClient.VERSION

    @Before
    fun setUp() {
        fake = FakeGraph()
        file = File.createTempFile("clip", ".mp4").apply { writeBytes(ByteArray(2048) { 7 }) }
    }

    @After
    fun tearDown() {
        fake.shutdown()
        file.delete()
    }

    private fun client(base: String) = MetaClient(
        graphRoot = base, graphVideoRoot = base, ruploadRoot = base, pollDelayMs = 0, maxPolls = 5,
    )

    @Test
    fun igReelUploadsBytesWaitsAndPublishes() {
        fake.on("POST", "/$v/IG1/media", """{"id":"C1","uri":"https://rupload.facebook.com/ig-api-upload/$v/C1"}""")
            .on("POST", "/ig-api-upload/$v/C1", """{"success":true,"message":"Upload successful."}""")
            .on("GET", "/$v/C1", """{"status_code":"IN_PROGRESS"}""")
            .on("GET", "/$v/C1", """{"status_code":"FINISHED"}""")
            .on("POST", "/$v/IG1/media_publish", """{"id":"M99"}""")
        val c = client(fake.start())

        val id = c.igReel("IG1", "TOKEN", file, "hello #reel")

        assertEquals("M99", id)
        val create = fake.requests.first()
        val form = create.body.readUtf8()
        assertTrue(form.contains("media_type=REELS"))
        assertTrue(form.contains("upload_type=resumable"))
        val upload = fake.requests.first { it.requestUrl!!.encodedPath.startsWith("/ig-api-upload") }
        assertEquals("OAuth TOKEN", upload.getHeader("Authorization"))
        assertEquals("0", upload.getHeader("offset"))
        assertEquals("2048", upload.getHeader("file_size"))
        assertEquals(2048L, upload.bodySize)
        assertEquals(2, fake.paths().count { it == "GET /$v/C1" })
        assertTrue(fake.requests.last().body.readUtf8().contains("creation_id=C1"))
    }

    @Test
    fun igReelProcessingErrorIsReported() {
        fake.on("POST", "/$v/IG1/media", """{"id":"C1"}""")
            .on("POST", "/ig-api-upload/$v/C1", """{"success":true}""")
            .on("GET", "/$v/C1", """{"status_code":"ERROR","status":"Error: video too long"}""")
        val c = client(fake.start())
        try {
            c.igReel("IG1", "T", file, "x")
            fail("expected error")
        } catch (e: GraphException) {
            assertTrue(e.message!!.contains("video too long"))
        }
        assertTrue(fake.paths().none { it.endsWith("media_publish") })
    }

    @Test
    fun fbReelStartUploadFinish() {
        fake.on("POST", "/$v/P1/video_reels", """{"video_id":"V7","upload_url":"x"}""")
            .on("POST", "/$v/P1/video_reels", """{"success":true}""")
            .on("POST", "/video-upload/$v/V7", """{"success":true}""")
        val c = client(fake.start())
        assertEquals("V7", c.fbReel("P1", "T", file, "desc"))
        val bodies = fake.requests.filter { it.requestUrl!!.encodedPath.endsWith("video_reels") }.map { it.body.readUtf8() }
        assertTrue(bodies[0].contains("upload_phase=start"))
        assertTrue(bodies[1].contains("upload_phase=finish"))
        assertTrue(bodies[1].contains("video_state=PUBLISHED"))
        assertTrue(bodies[1].contains("description=desc"))
    }

    @Test
    fun hostedImageUrlPicksLargest() {
        fake.on("POST", "/$v/P1/photos", """{"id":"PH1"}""")
            .on("GET", "/$v/PH1", """{"images":[{"width":320,"source":"https://cdn/small.jpg"},{"width":1440,"source":"https://cdn/big.jpg"}]}""")
        val c = client(fake.start())
        assertEquals("https://cdn/big.jpg", c.fbHostedImageUrl("P1", "T", file))
        val upload = fake.requests.first().body.readUtf8()
        assertTrue(upload.contains("name=\"published\""))
        assertTrue(upload.contains("false"))
    }

    @Test
    fun graphErrorMessageSurfaces() {
        fake.on("POST", "/$v/P1/photos", """{"error":{"message":"Invalid OAuth access token.","code":190}}""", 400)
        val c = client(fake.start())
        try {
            c.fbPhoto("P1", "bad", file, "cap")
            fail("expected error")
        } catch (e: GraphException) {
            assertTrue(e.message!!.contains("Invalid OAuth access token."))
        }
    }

    @Test
    fun lookupWithUserTokenListsPages() {
        fake.on(
            "GET", "/$v/me/accounts",
            """{"data":[{"id":"P1","name":"FadeKit","access_token":"PAGETOKEN","instagram_business_account":{"id":"IG1","username":"fadekit.templates"}},
               {"id":"P2","name":"Klip Haus","access_token":"PT2"}]}""",
        )
        val pages = client(fake.start()).lookupPages("USER")
        assertEquals(2, pages.size)
        assertEquals("PAGETOKEN", pages[0].pageToken)
        assertEquals("IG1", pages[0].igUserId)
        assertEquals("fadekit.templates", pages[0].igUsername)
        assertEquals("", pages[1].igUserId)
    }

    @Test
    fun lookupWithPageTokenFallsBackToMe() {
        fake.on("GET", "/$v/me/accounts", """{"error":{"message":"(#100) Tried accessing nonexisting field (accounts)"}}""", 400)
            .on("GET", "/$v/me", """{"id":"P1","name":"FadeKit","instagram_business_account":{"id":"IG1","username":"fk"}}""")
        val pages = client(fake.start()).lookupPages("PAGE")
        assertEquals(1, pages.size)
        assertEquals("P1", pages[0].pageId)
        assertEquals("PAGE", pages[0].pageToken)
        assertEquals("IG1", pages[0].igUserId)
    }

    @Test
    fun recentMediaUsesThumbnailForVideos() {
        fake.on(
            "GET", "/$v/IG1/media",
            """{"data":[{"id":"1","media_type":"IMAGE","media_url":"https://i/1.jpg","caption":"a"},
               {"id":"2","media_type":"VIDEO","media_url":"https://v/2.mp4","thumbnail_url":"https://i/2.jpg"},
               {"id":"3","media_type":"CAROUSEL_ALBUM","media_url":"https://i/3.jpg"}]}""",
        )
        val m = client(fake.start()).igRecentMedia("IG1", "T")
        assertEquals(listOf("https://i/1.jpg", "https://i/2.jpg", "https://i/3.jpg"), m.map { it.imageUrl })
    }
}
