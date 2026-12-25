package com.example.lyricsflow.data

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class MusicResponse(val status: Int, val retryAfter: String?, val bytes: ByteArray)

/** Bounded network workers; cancellation releases the caller and disconnects the old request. */
internal class MusicHttp(
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    suspend fun send(url: URL, body: String?, bearer: String?, readTimeoutMs: Int): MusicResponse {
        val timeout = readTimeoutMs.coerceIn(1000, 120000)
        try {
            return CancellableHttp.execute(timeout + 10_000L, url, open) { c, checkActive ->
                c.connectTimeout = 5000
                c.readTimeout = timeout
                c.instanceFollowRedirects = false
                c.setRequestProperty("User-Agent", "LyricsFlow/1.0 Android")
                c.setRequestProperty("Accept", "application/json")
                if (url.host == "qq.com" || url.host.endsWith(".qq.com"))
                    c.setRequestProperty("Referer", "https://y.qq.com/")
                if (url.host == "music.163.com")
                    c.setRequestProperty("Referer", "https://music.163.com/")
                if (bearer != null) c.setRequestProperty("Authorization", "Bearer $bearer")
                if (body != null) {
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { output ->
                        checkActive()
                        output.write(body.toByteArray(Charsets.UTF_8))
                    }
                }
                checkActive()
                val status = c.responseCode
                val retry = c.getHeaderField("Retry-After")
                val bytes = if (status in 200..299) {
                    require(c.contentLengthLong <= 4_000_000) { "响应过大" }
                    c.inputStream.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(16_384)
                        while (true) {
                            checkActive()
                            val size = input.read(buffer)
                            if (size < 0) break
                            require(output.size() + size <= 4_000_000) { "响应过大" }
                            output.write(buffer, 0, size)
                        }
                        output.toByteArray()
                    }
                } else byteArrayOf()
                MusicResponse(status, retry, bytes)
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw ApiFailure("${url.host} 连接超时，请稍后重试")
        }
    }
}
