package com.example.lyricsflow.data

import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal fun interface RepositoryTransport {
    suspend fun get(path: String, limit: Int): String
}

/** Public AMLL repository only; independent of GitHub login and its repo scope/token. */
internal class RepositoryHttp : RepositoryTransport {
    @Volatile private var mirrorUntil = 0L

    override suspend fun get(path: String, limit: Int): String {
        val isIndex = path == AmllClient.INDEX
        require(isIndex || Regex("raw-lyrics/[A-Za-z0-9_-]{1,160}\\.ttml").matches(path))
        val official = "https://raw.githubusercontent.com/amll-dev/amll-ttml-db/main/$path"
        // The mirror's old paths redirect to separate index and lyrics endpoints.
        val mirrorResource = if (isIndex) "index" else "lyrics"
        val mirror = "https://api.beta.amllhub.bikonoo.com/api/v1/$mirrorResource/$path"
        val mirrorsFirst = System.currentTimeMillis() < mirrorUntil
        val timeoutMs = if (isIndex) 12_000L else 6_000L
        val readTimeoutMs = if (isIndex) 10_000 else 5_000
        var last: Exception? = null
        for (url in if (mirrorsFirst) listOf(mirror, official) else listOf(official, mirror)) {
            try {
                return load(url, limit, timeoutMs, readTimeoutMs)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (url == official) mirrorUntil = System.currentTimeMillis() + 60 * 60 * 1000
                last = e
            }
        }
        throw last ?: ApiFailure("AMLL 仓库和镜像暂不可用")
    }

    private suspend fun load(url: String, limit: Int, timeoutMs: Long, readTimeoutMs: Int): String {
        try {
            return CancellableHttp.execute(timeoutMs, URL(url)) { c, _ ->
                c.connectTimeout = 3500
                c.readTimeout = readTimeoutMs
                c.instanceFollowRedirects = false
                c.setRequestProperty("User-Agent", "LyricsFlow/1.0 Android")
                val code = c.responseCode
                if (code !in 200..299) throw ApiFailure("AMLL 仓库暂不可用（HTTP $code）")
                c.inputStream.use { String(it.readBytesLimited(limit), Charsets.UTF_8) }
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw ApiFailure("AMLL 仓库连接超时，请稍后重试或使用其他来源")
        } catch (e: java.io.IOException) {
            throw ApiFailure("AMLL 仓库连接失败（${e.javaClass.simpleName}），请检查网络或使用其他来源", cause = e)
        }
    }
}
