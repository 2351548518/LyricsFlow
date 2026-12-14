package com.example.lyricsflow.data

import android.content.Context
import android.util.Log
import com.example.lyricsflow.core.Lyrics
import com.example.lyricsflow.core.LyricLineMotion
import com.example.lyricsflow.core.SongMotionNotes
import com.example.lyricsflow.core.SongMotionPlan
import com.example.lyricsflow.core.Track
import com.example.lyricsflow.core.digest
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

internal sealed interface SongMotionResult {
    data class Ready(val plan: SongMotionPlan) : SongMotionResult
    data object Loading : SongMotionResult
    data class Failed(val reason: SongMotionFailure, val plan: SongMotionPlan? = null) : SongMotionResult
    data object NeedsConfiguration : SongMotionResult
    data object Untimed : SongMotionResult
}

internal enum class SongMotionFailure(
    val label: String,
    val retryAutomatically: Boolean = false,
    val openSettings: Boolean = false,
) {
    EMPTY("模型返回空内容", retryAutomatically = true),
    TRUNCATED("模型输出被截断", retryAutomatically = true),
    FORMAT("动效格式校验失败", retryAutomatically = true),
    SERVICE("模型服务暂不可用", retryAutomatically = true),
    CONNECTION("模型服务连接失败", retryAutomatically = true),
    TIMEOUT("模型服务响应超时"),
    RATE_LIMIT("模型服务限流"),
    AUTH("模型凭证或权限有误", openSettings = true),
    BALANCE("模型账号余额不足"),
    REQUEST("模型拒绝请求", openSettings = true),
    INTERRUPTED("模型生成中断"),
    UNKNOWN("动效生成未完成"),
    ;

    companion object {
        fun from(error: Exception): SongMotionFailure = when (error) {
            is SongMotionResponseFailure -> error.reason
            is ApiFailure -> when (error.httpStatus) {
                401, 403 -> AUTH
                402 -> BALANCE
                408, 504 -> TIMEOUT
                429 -> RATE_LIMIT
                in 400..499 -> REQUEST
                in 500..599 -> SERVICE
                else -> when (error.cause) {
                    is SocketTimeoutException -> TIMEOUT
                    is IOException -> CONNECTION
                    is JSONException, is IllegalArgumentException -> FORMAT
                    else -> UNKNOWN
                }
            }
            is SocketTimeoutException -> TIMEOUT
            is IOException -> CONNECTION
            else -> UNKNOWN
        }
    }
}

internal class SongMotionResponseFailure(val reason: SongMotionFailure, cause: Exception? = null) :
    Exception(reason.label, cause)

internal class SongMotionRepository(
    context: Context,
    private val store: Store,
    private val secrets: Secrets,
    private val post: suspend (url: String, body: JSONObject, key: String) -> JSONObject,
) {
    private val lock = Mutex()
    private val protocol = SongMotionProtocol(context)
    // Keep only the last incomplete song in memory. Never present a partial plan as a cache hit.
    private data class Checkpoint(
        val id: String, val batch: SongMotionProtocol.Batch, val limit: Int, val structured: Boolean,
    )
    private var checkpoint: Checkpoint? = null

    suspend fun clearCache() = withContext(Dispatchers.IO) {
        lock.withLock {
            checkpoint = null
            store.clearCache("motion")
        }
    }

    suspend fun load(
        track: Track,
        lyrics: Lyrics,
        notes: SongMotionNotes,
        baseUrl: String,
        model: String,
        consent: Boolean,
    ): SongMotionResult = withContext(Dispatchers.IO) {
        lock.withLock {
            val inputs = SongMotionProtocol.inputs(lyrics)
            if (inputs.isEmpty()) return@withLock SongMotionResult.Untimed
            val song = SongMotionProtocol.song(track, notes)
            val contextHash = digest(song.toString())
            fun cacheId(version: Int) =
                digest("song-motion:$version:${track.key}:$contextHash:${lyrics.source}:${lyrics.hash}:$baseUrl:$model")
            fun cached(version: Int): SongMotionPlan? = store.get("motion", cacheId(version))?.let { saved ->
                runCatching { protocol.decode(jsonObject(saved), inputs, lyrics.lines.size) }.getOrNull()
                    ?.lines?.takeIf { it.isNotEmpty() }?.let(::SongMotionPlan)
            }
            val id = cacheId(SongMotionProtocol.FORMAT_VERSION)
            val resume = checkpoint?.takeIf { it.id == id }
            checkpoint = null
            cached(SongMotionProtocol.FORMAT_VERSION)?.let { return@withLock SongMotionResult.Ready(it) }

            fun withoutConfiguration() = cached(SongMotionProtocol.LEGACY_FORMAT_VERSION)
                ?.let { SongMotionResult.Ready(it) } ?: SongMotionResult.NeedsConfiguration
            if (!consent || model.isBlank()) return@withLock withoutConfiguration()
            val uri = modelApiUri(baseUrl) ?: return@withLock withoutConfiguration()
            val key = secrets.read(baseUrl)
            if (key.isBlank()) return@withLock withoutConfiguration()

            // Brief track changes should not start a paid request.
            delay(400)
            var design = resume?.batch?.design
            val lines = resume?.batch?.lines.orEmpty().toMutableMap()
            val accepted = resume?.batch?.rows.orEmpty().toMutableList()
            val endpoint = baseUrl.trimEnd('/')
            var structured = resume?.structured ?: SongMotionProtocol.supportsStructuredOutput(uri)
            suspend fun generate(batch: List<SongMotionProtocol.Input>, repairResponse: Boolean = false): SongMotionProtocol.Batch {
                suspend fun send(): JSONObject {
                    currentCoroutineContext().ensureActive()
                    val body = protocol.request(uri, model, song, lyrics, batch, design, repairResponse, structured)
                    val path = if (structured) "/responses" else "/chat/completions"
                    return post(endpoint + path, body, key)
                }
                val response = try {
                    send()
                } catch (e: ApiFailure) {
                    if (!structured || e.httpStatus !in UNSUPPORTED_RESPONSE_STATUSES) throw e
                    Log.i(TAG, "Structured output unavailable, trying Chat Completions")
                    structured = false
                    send()
                }
                return if (structured) protocol.decodeResponse(response, batch, lyrics.lines.size, design)
                else protocol.decodeCompletion(response, batch, lyrics.lines.size, design)
            }

            var offset = accepted.size
            var batchLimit = resume?.limit ?: 100
            fun failure(reason: SongMotionFailure): SongMotionResult.Failed {
                Log.i(TAG, "Model batch did not complete: ${reason.name}")
                val plan = design?.let { validated ->
                    checkpoint = Checkpoint(id, SongMotionProtocol.Batch(validated, lines, accepted), batchLimit, structured)
                    val inherited = protocol.withInheritedStyles(inputs.subList(offset, inputs.size), validated)
                    SongMotionPlan(lines + inherited)
                } ?: cached(SongMotionProtocol.LEGACY_FORMAT_VERSION)
                return SongMotionResult.Failed(reason, plan)
            }
            while (offset < inputs.size) {
                var count = minOf(batchLimit, inputs.size - offset)
                val plan = try {
                    generate(inputs.subList(offset, offset + count))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val reason = SongMotionFailure.from(e)
                    if (!reason.retryAutomatically) return@withLock failure(reason)
                    if (reason == SongMotionFailure.TRUNCATED) {
                        count = (count / 2).coerceAtLeast(1)
                        batchLimit = count
                    }
                    Log.i(TAG, "Retrying a model batch after ${reason.name}")
                    delay(900)
                    val repairResponse = reason == SongMotionFailure.FORMAT || reason == SongMotionFailure.EMPTY ||
                        reason == SongMotionFailure.TRUNCATED
                    try {
                        generate(inputs.subList(offset, offset + count), repairResponse)
                    } catch (retryCancelled: CancellationException) {
                        throw retryCancelled
                    } catch (retryFailed: Exception) {
                        return@withLock failure(SongMotionFailure.from(retryFailed))
                    }
                }
                design = plan.design
                lines.putAll(plan.lines)
                accepted.addAll(plan.rows)
                offset += count
            }
            val completeDesign = design ?: return@withLock failure(SongMotionFailure.FORMAT)
            currentCoroutineContext().ensureActive()
            store.put("motion", id,
                SongMotionProtocol.document(completeDesign, accepted).toString())
            SongMotionResult.Ready(SongMotionPlan(lines))
        }
    }

    private companion object {
        const val TAG = "LyricsFlowSongMotion"
        val UNSUPPORTED_RESPONSE_STATUSES = setOf(400, 404, 405, 415, 422, 501)
    }
}
