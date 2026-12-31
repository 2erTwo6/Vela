package com.vela.browser.download

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class RangeDownloadTest {
    private val data = ByteArray(512 * 1024 + 13) { (it * 31 + it / 711).toByte() }
    private val file = File.createTempFile("vela-test", ".bin")
    private val pool = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = pool
        start()
    }
    private val url = "http://127.0.0.1:${server.address.port}/file"

    @After fun cleanup() {
        server.stop(0)
        pool.shutdownNow()
        file.delete()
    }

    private fun serve(handler: HttpExchange.(String?) -> Unit) {
        server.createContext("/file") { exchange ->
            exchange.use { it.handler(it.requestHeaders.getFirst("Range")) }
        }
    }

    private fun HttpExchange.partial(range: String, tag: String = "\"v1\"") {
        val (start, end) = range.removePrefix("bytes=").split('-').map { it.toInt() }
        responseHeaders.add("Content-Range", "bytes $start-$end/${data.size}")
        responseHeaders.add("ETag", tag)
        sendResponseHeaders(206, (end - start + 1).toLong())
        responseBody.write(data, start, end - start + 1)
    }

    private fun download(threads: Int = DEFAULT_THREADS, expected: ByteArray = data) {
        val task = RangeDownload(url, threads, "Vela", "https://example.org/", "session=test")
        val size = file.outputStream().use { task.download(it.channel, pool) }
        assertEquals(expected.size.toLong(), size)
        assertEquals(size, task.downloaded)
        assertEquals(size, task.total)
        assertArrayEquals(expected, file.readBytes())
    }

    @Test fun defaultEightParallelRequestsReassembleUnevenRanges() {
        val ready = CountDownLatch(8)
        val parallel = AtomicInteger()
        serve { range ->
            if (range != "bytes=0-0") {
                ready.countDown()
                if (ready.await(5, TimeUnit.SECONDS) &&
                    requestHeaders.getFirst("Cookie") == "session=test" &&
                    requestHeaders.getFirst("If-Range") == "\"v1\"") parallel.incrementAndGet()
            }
            partial(checkNotNull(range))
        }
        download()
        assertEquals(8, parallel.get())
    }

    @Test fun maximumAndInvalidCounts() {
        val requests = AtomicInteger()
        serve { range ->
            requests.incrementAndGet()
            partial(checkNotNull(range))
        }
        download(64)
        assertEquals(65, requests.get()) // Probe plus 64 parts.
        for (invalid in listOf(0, 65)) assertThrows(IllegalArgumentException::class.java) { download(invalid) }
    }

    @Test fun ignoredRangeReusesChunkedResponse() {
        val requests = AtomicInteger()
        serve {
            requests.incrementAndGet()
            sendResponseHeaders(200, 0)
            responseBody.write(data)
        }
        download()
        assertEquals(1, requests.get())
    }

    @Test fun changedEntityDiscardsAllPartsBeforeShorterFullRetry() {
        val newer = byteArrayOf(4, 3, 2, 1)
        serve { range ->
            when {
                range == null -> {
                    sendResponseHeaders(200, newer.size.toLong())
                    responseBody.write(newer)
                }
                range.startsWith("bytes=0-") -> partial(range)
                else -> partial(range, "\"v2\"")
            }
        }
        download(expected = newer)
    }

    @Test fun wrongRangeRequiresFullRetry() {
        val full = AtomicInteger()
        serve { range ->
            when (range) {
                null -> {
                    full.incrementAndGet()
                    sendResponseHeaders(200, data.size.toLong())
                    responseBody.write(data)
                }
                "bytes=0-0" -> partial(range)
                else -> partial("bytes=1-2")
            }
        }
        download()
        assertEquals(1, full.get())
    }

    @Test fun crossOriginRedirectDropsCredentials() {
        val destination = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        destination.createContext("/target") { exchange ->
            exchange.use {
                if (it.requestHeaders.containsKey("Cookie") || it.requestHeaders.containsKey("Referer")) {
                    it.sendResponseHeaders(403, -1)
                } else {
                    it.sendResponseHeaders(200, data.size.toLong())
                    it.responseBody.write(data)
                }
            }
        }
        destination.start()
        try {
            serve {
                responseHeaders.add("Location", "http://127.0.0.1:${destination.address.port}/target")
                sendResponseHeaders(302, -1)
            }
            download()
        } finally {
            destination.stop(0)
        }
    }

    @Test fun incompleteBodyFails() {
        serve {
            sendResponseHeaders(200, 50)
            responseBody.write(1)
        }
        assertThrows(IOException::class.java) { download() }
    }

    @Test fun cancelledTransferCannotFallBackOrFinish() {
        val task = RangeDownload(url, DEFAULT_THREADS, "", "", "")
        val requests = AtomicInteger()
        serve {
            requests.incrementAndGet()
            task.cancel()
            sendResponseHeaders(416, -1)
        }
        assertThrows(IOException::class.java) { file.outputStream().use { task.download(it.channel, pool) } }
        assertTrue(task.cancelled)
        assertEquals(1, requests.get())
    }
}
