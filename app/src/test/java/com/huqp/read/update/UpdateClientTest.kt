package com.huqp.read.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class UpdateClientTest {
    @get:Rule val cache = TemporaryFolder()
    private val main = "https://primary.example/app.apk"
    private val mirror = "https://mirror.example/app.apk"
    private val payload = ByteArray(180_000) { it.toByte() }
    private val digest = MessageDigest.getInstance("SHA-256").digest(payload)
        .joinToString("") { "%02x".format(it) }
    private val release = UpdateRelease(2, "1.1", main, payload.size.toLong(), digest, "修复亮度", listOf(mirror))
    private val manifest = """
        {"versionCode":2,"versionName":"1.1","apkUrl":"$main","size":${payload.size},
         "sha256":"$digest","changelog":"修复亮度","mirrors":["$mirror"]}
    """.trimIndent()

    private fun client(handler: (Interceptor.Chain) -> Response) = UpdateClient(
        OkHttpClient.Builder().addInterceptor { chain -> handler(chain) }.build(),
    )

    private fun Request.reply(
        data: ResponseBody = "".toResponseBody(),
        code: Int = 200,
        location: String? = null,
    ) = Response.Builder()
        .request(this).protocol(Protocol.HTTP_1_1).code(code).message("test")
        .apply { if (location != null) header("Location", location) }
        .body(data).build()

    private suspend fun expectFailure(action: suspend () -> Unit) {
        try {
            action()
            fail("应当拒绝无效的更新响应")
        } catch (error: IOException) {
            assertTrue(error.message.orEmpty().contains("失败"))
        }
    }

    @Test fun strictManifestRejectsAmbiguousOrUnsafeFields() = runBlocking {
        val invalid = listOf(
            manifest.replace("\"sha256\":\"$digest\",", ""),
            manifest.replace(digest, "z".repeat(64)),
            manifest.replace("\"size\":${payload.size},", ""),
            manifest.replace(payload.size.toString(), "-1"),
            manifest.replace(payload.size.toString(), "9999999999"),
            manifest.replace("\"versionCode\":2", "\"versionCode\":1.1"),
            manifest.replace("\"versionCode\":2", "\"versionCode\":2,\"versionCode\":3"),
            manifest.replace(main, "http://example.org/app.apk"),
            manifest.replace(mirror, "https://admin:password@example.org/other.apk"),
            manifest + "{}",
            " ".repeat(65_537) + manifest,
        )
        for (json in invalid) {
            val api = client { it.request().reply(json.toResponseBody()) }
            expectFailure { api.check(listOf(main)) }
        }
    }

    @Test fun missingAndInvalidManifestsFallBackToMirror() = runBlocking {
        val seen = mutableListOf<String>()
        val api = client {
            val req = it.request()
            seen += req.url.encodedPath
            when (req.url.encodedPath) {
                "/first" -> req.reply(code = 503)
                "/second" -> req.reply("{}".toResponseBody())
                "/third" -> req.reply(code = 302, location = "/latest.json")
                else -> req.reply(manifest.toResponseBody())
            }
        }
        val urls = listOf("first", "second", "third").map { "https://updates.example/$it" }
        assertEquals(release, api.check(urls))
        assertEquals(listOf("/first", "/second", "/third", "/latest.json"), seen)
    }

    @Test fun blocksDowngradesAndRedirectLoops() = runBlocking {
        val seen = mutableListOf<String>()
        val api = client {
            val req = it.request()
            seen += req.url.toString()
            req.reply(code = 307, location = if (req.url.toString() == main) "http://unsafe.example/" else mirror)
        }
        expectFailure { api.check(listOf("http://unsafe.example/", main)) }
        assertEquals(listOf(main), seen)
        seen.clear()
        expectFailure { api.check(listOf(mirror)) }
        assertEquals(List(6) { mirror }, seen)
    }

    @Test fun checksumFailureRetriesMirrorAndOnlyReusesVerifiedCache() = runBlocking {
        val seen = mutableListOf<String>()
        val progress = mutableListOf<Pair<Long, Int>>()
        val api = client {
            val req = it.request()
            seen += req.url.toString()
            val data = if (req.url.toString() == main) ByteArray(payload.size) else payload
            req.reply(data.toResponseBody())
        }
        val apk = api.download(cache.root, release) { size, index -> progress += size to index }
        assertArrayEquals(payload, apk.readBytes())
        assertEquals(listOf(main, mirror), seen)
        assertTrue(progress.contains(0L to 1))
        assertEquals(release.size to 1, progress.last())
        assertEquals(listOf(apk), cache.root.listFiles()!!.toList())
        assertEquals(apk, api.download(cache.root, release) { _, _ -> })
        assertEquals(2, seen.size)
        apk.writeBytes(ByteArray(payload.size))
        api.download(cache.root, release) { _, _ -> }
        assertEquals(4, seen.size)
        verifyPayload(apk, release)
    }

    @Test fun truncationOversizeAndBadDigestLeaveNoPartialApk() = runBlocking {
        for (length in listOf(payload.size - 1, payload.size + 1, payload.size)) {
            val api = client {
                it.request().reply(object : ResponseBody() {
                    private val buffer = Buffer().write(ByteArray(length))
                    override fun contentType() = null
                    override fun contentLength() = -1L
                    override fun source() = buffer
                })
            }
            expectFailure { api.download(cache.root, release) { _, _ -> } }
            assertTrue(cache.root.listFiles()!!.isEmpty())
        }
    }

    @Test fun cancellationStopsTheCallWithoutTryingMirrors() = runBlocking {
        val started = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        val requests = AtomicInteger()
        val api = client { chain ->
            requests.incrementAndGet()
            started.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4)
            while (!chain.call().isCanceled() && System.nanoTime() < deadline) Thread.sleep(5)
            if (chain.call().isCanceled()) cancelled.countDown()
            throw IOException("interrupted")
        }
        val job = launch(Dispatchers.Default) { api.download(cache.root, release) { _, _ -> } }
        try {
            assertTrue(started.await(3, TimeUnit.SECONDS))
        } finally {
            job.cancelAndJoin()
        }
        assertEquals(0L, cancelled.count)
        assertEquals(1, requests.get())
        assertTrue(cache.root.listFiles()!!.isEmpty())
    }
}
