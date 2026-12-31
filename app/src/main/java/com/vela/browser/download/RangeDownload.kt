package com.vela.browser.download

import java.io.IOException
import java.io.InterruptedIOException
import java.io.UncheckedIOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal const val DEFAULT_THREADS = 4
internal const val MAX_THREADS = 64

/** One transfer. The coordinator runs outside the shared pool used for byte ranges. */
internal class RangeDownload(
    private val url: String,
    private val threads: Int,
    private val userAgent: String,
    private val referer: String,
    private val cookie: String
) {
    private val connections = ConcurrentHashMap.newKeySet<HttpURLConnection>()
    private val bytes = AtomicLong()
    val downloaded get() = bytes.get()
    @Volatile var total = -1L
        private set
    @Volatile var cancelled = false
        private set

    fun cancel() {
        cancelled = true
        // Android may block in disconnect while another thread is reading.
        if (connections.isNotEmpty()) {
            Thread { connections.forEach { runCatching { it.disconnect() } } }.start()
        }
    }

    private fun checkActive() {
        if (cancelled) throw InterruptedIOException()
    }

    private fun <T> request(range: LongRange?, validator: String?, read: (HttpURLConnection) -> T): T {
        val origin = URL(url)
        require(origin.protocol == "http" || origin.protocol == "https")
        var target = origin
        repeat(10) {
            checkActive()
            val http = target.openConnection() as HttpURLConnection
            connections.add(http)
            try {
                checkActive()
                http.connectTimeout = 15_000
                http.readTimeout = 30_000
                http.useCaches = false
                http.instanceFollowRedirects = false
                http.setRequestProperty("Accept-Encoding", "identity")
                if (userAgent.isNotBlank()) http.setRequestProperty("User-Agent", userAgent)
                if (target.protocol == origin.protocol && target.host.equals(origin.host, true) &&
                    target.effectivePort == origin.effectivePort) {
                    if (cookie.isNotBlank()) http.setRequestProperty("Cookie", cookie)
                    if (referer.isNotBlank()) http.setRequestProperty("Referer", referer)
                }
                if (range != null) http.setRequestProperty("Range", "bytes=${range.first}-${range.last}")
                if (validator != null) http.setRequestProperty("If-Range", validator)
                when (http.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        val location = http.getHeaderField("Location") ?: throw IOException()
                        val next = URL(target, location)
                        if (next.protocol != "https" && !(target.protocol == "http" && next.protocol == "http")) {
                            throw IOException("Invalid redirect")
                        }
                        target = next
                    }
                    else -> return read(http)
                }
            } finally {
                connections.remove(http)
                http.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    private val URL.effectivePort get() = if (port == -1) defaultPort else port

    private fun HttpURLConnection.rangeSize(range: LongRange): Long? {
        if (responseCode != 206 || !identityEncoding()) return null
        val header = getHeaderField("Content-Range") ?: return null
        val prefix = "bytes ${range.first}-${range.last}/"
        if (!header.startsWith(prefix, ignoreCase = true)) return null
        return header.substring(prefix.length).toLongOrNull()?.takeIf { it > range.last }
    }

    private fun HttpURLConnection.identityEncoding() =
        contentEncoding == null || contentEncoding.equals("identity", true)

    private fun HttpURLConnection.validator(): String? =
        getHeaderField("ETag")?.takeIf { it.startsWith('"') } ?: getHeaderField("Last-Modified")

    fun download(output: FileChannel, workers: ExecutorService): Long {
        require(threads in 1..MAX_THREADS)
        checkActive()
        // A server ignoring Range has already sent the whole file. Reuse that response.
        val probe = 0L..0L
        var validator: String? = null
        if (threads > 1) {
            val complete = request(probe, null) { http ->
                total = http.rangeSize(probe) ?: -1
                validator = http.validator()
                when {
                    http.responseCode == 200 && http.getHeaderField("Content-Range") == null -> {
                        fullResponse(http, output)
                        true
                    }
                    total == 1L -> {
                        copy(http, output, 0, 1)
                        true
                    }
                    else -> false
                }
            }
            if (complete) return downloaded
            if (total > 1 && downloadRanges(output, workers, validator)) return downloaded
        }
        // All range writers have stopped before a full retry can truncate their data.
        checkActive()
        output.truncate(0)
        bytes.set(0)
        total = -1
        request(null, null) { fullResponse(it, output) }
        return downloaded
    }

    private fun fullResponse(http: HttpURLConnection, output: FileChannel) {
        if (http.responseCode != 200 || !http.identityEncoding() || http.getHeaderField("Content-Range") != null) {
            throw IOException("Unexpected download response: ${http.responseCode}")
        }
        total = http.contentLengthLong
        copy(http, output, 0, total)
        total = downloaded
    }

    private fun downloadRanges(output: FileChannel, workers: ExecutorService, validator: String?): Boolean {
        val count = minOf(threads.toLong(), total).toInt()
        val length = total / count
        val extra = total % count
        val failed = AtomicBoolean()
        val parts = List(count) { index ->
            val offset = length * index + minOf(index.toLong(), extra)
            val size = length + if (index < extra) 1 else 0
            val range = offset until offset + size
            Callable {
                if (!failed.get()) {
                    try {
                        request(range, validator) { http ->
                            if (http.rangeSize(range) != total || validator != http.validator()) {
                                throw IOException("Inconsistent download range")
                            }
                            copy(http, output, offset, size, failed)
                        }
                    } catch (_: IOException) {
                        failed.set(true)
                    }
                }
            }
        }
        workers.invokeAll(parts).forEach { it.get() }
        checkActive()
        return !failed.get() && downloaded == total
    }

    private fun copy(
        http: HttpURLConnection, output: FileChannel, offset: Long, expected: Long,
        failed: AtomicBoolean? = null
    ) {
        val buffer = ByteBuffer.allocate(64 * 1024)
        var written = 0L
        http.inputStream.use { input ->
            while (failed?.get() != true) {
                checkActive()
                val n = input.read(buffer.array())
                if (n == -1) break
                if (expected >= 0 && n > expected - written) throw IOException("Excess data")
                buffer.clear().limit(n)
                try {
                    while (buffer.hasRemaining()) {
                        val size = output.write(buffer, offset + written)
                        if (size <= 0) throw IOException("Write failed")
                        written += size
                    }
                } catch (e: IOException) {
                    // A full network retry cannot recover a failed local write.
                    failed?.set(true)
                    throw UncheckedIOException(e)
                }
                bytes.addAndGet(n.toLong())
            }
        }
        if (expected >= 0 && written != expected) throw IOException("Incomplete download")
    }
}
