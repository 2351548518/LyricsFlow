package com.example.lyricsflow.data

import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout

/**
 * Shared bounded daemon pool for blocking HttpURLConnection calls.
 * Cancellation returns immediately and disconnects the socket off the caller thread.
 */
internal object CancellableHttp {
    private val workers = Executors.newFixedThreadPool(6) { task ->
        Thread(task, "LyricsFlow-http").apply { isDaemon = true }
    } as ThreadPoolExecutor
    private val disconnects = Executors.newFixedThreadPool(2) { task ->
        Thread(task, "LyricsFlow-http-cancel").apply { isDaemon = true }
    }

    suspend fun <T> execute(
        timeoutMs: Long,
        url: URL,
        open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
        block: (connection: HttpURLConnection, checkActive: () -> Unit) -> T,
    ): T = withTimeout(timeoutMs) {
        suspendCancellableCoroutine { continuation ->
            val connection = AtomicReference<HttpURLConnection>()
            val future = workers.submit {
                var c: HttpURLConnection? = null
                try {
                    fun checkActive() {
                        if (!continuation.isActive) throw CancellationException("Request cancelled")
                    }
                    checkActive()
                    c = open(url)
                    connection.set(c)
                    checkActive()
                    val result = block(c, ::checkActive)
                    checkActive()
                    continuation.resume(result)
                } catch (e: Exception) {
                    continuation.resumeWithException(e)
                } finally {
                    c?.disconnect()
                }
            }
            continuation.invokeOnCancellation {
                future.cancel(true)
                workers.remove(future as Runnable)
                connection.get()?.let { c -> disconnects.execute { c.disconnect() } }
            }
        }
    }
}
