package com.example.lyricsflow.core

import android.app.Application
import android.os.SystemClock
import com.example.lyricsflow.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

data class Preferences(
    val translation: Boolean = true,
    val romanization: Boolean = false,
    val free: Boolean = false,
    val fontSize: Float = 30f,
    val dark: String = "system",
    val palette: Int = 4,
    val reduced: Boolean = false,
    val overlaySize: Float = 22f,
    val overlayAlpha: Float = .85f,
    val overlayTranslation: Boolean = true,
    val translationUrl: String = "",
    val model: String = "",
    val consent: Boolean = false,
    val gateway: String = "",
    val playbackApp: String = "",
    val background: String = "cover",
    val autoTranslate: Boolean = false,
    val autoSources: Boolean = true,
    val coverBlur: Float = 8f,
    val overlayColor: String = "",
    val coverMesh: Boolean = true,
    val translationSize: Float = 18f,
    val romanizationSize: Float = 13f,
    val songMotion: Boolean = false,
    val overlaySizeExplicit: Boolean = false,
)

data class ScreenState(
    val playback: Playback = Playback(),
    val lyrics: Lyrics? = null,
    val binding: Track? = null,
    val source: Provider = Provider.QQ,
    val busy: Boolean = false,
    val message: String = "",
    val matchNotice: String = "",
    val demo: Boolean = false,
    val browsing: Boolean = false,
    val delay: Long = 0,
    val prefs: Preferences = Preferences(),
    val overlay: Boolean = false,
    val locked: Boolean = false,
    val saved: Boolean = false,
    val styleRaw: String = "",
    val overlayStyleRaw: String = "",
    val toast: String = "",
    val imageRevision: Int = 0,
    val selectionMode: String = "auto",
    val requestedSource: Provider? = null,
    val romanizationBusy: Boolean = false,
    val modelRevision: Int = 0,
)

class LyricsFlowApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        StyleSchema.load(
            assets.open("lyricsflow.style.schema.json").bufferedReader().use { it.readText() }
        )
        graph = AppGraph(this)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::graph.isInitialized && level >= TRIM_MEMORY_RUNNING_LOW)
            graph.scope.launch(Dispatchers.IO) { graph.api.trimMemory() }
    }
}

class AppGraph internal constructor(
    val app: Application,
    lookup: LyricsLookup? = null,
    private val monitorPlayback: Boolean = true,
    musicHttp: MusicHttp = MusicHttp(),
    val store: Store = Store(app),
    val secrets: Secrets = Secrets(app),
    songMotionPost: (suspend (String, JSONObject, String) -> JSONObject)? = null,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val api = MusicApi(store, musicHttp)
    internal val songMotion = SongMotionRepository(
        app, store, secrets, songMotionPost ?: { url, body, key ->
            api.request(url, body, key, readTimeoutMs = 120_000)
        },
    )
    private var motionTask: Deferred<SongMotionResult>? = null
    private var motionWatcher: Job? = null

    // AppGraph owns one current-song task. Detaching a screen must not cancel a paid request.
    // Start only on demand; changing songs in the background never starts another one.
    internal suspend fun currentMotion(snapshot: ScreenState, notes: SongMotionNotes) =
        withContext(Dispatchers.Main.immediate) {
            val track = requireNotNull(snapshot.playback.track)
            val lyrics = requireNotNull(snapshot.lyrics)
            val prefs = snapshot.prefs
            val revision = snapshot.modelRevision
            val source = lyrics.source
            val hash = lyrics.hash
            fun matches(current: ScreenState): Boolean =
                current.prefs.songMotion && current.playback.track == track &&
                    current.lyrics?.source == source && current.lyrics.hash == hash &&
                    current.prefs.translationUrl == prefs.translationUrl && current.prefs.model == prefs.model &&
                    current.prefs.consent == prefs.consent && current.modelRevision == revision

            if (!matches(state.value) || songMotionNotes(track.key) != notes) throw CancellationException()
            val task = motionTask ?: scope.async {
                songMotion.load(track, lyrics, notes, prefs.translationUrl, prefs.model, prefs.consent)
            }.also {
                motionTask = it
                motionWatcher = scope.launch {
                    state.first { current -> !matches(current) }
                    cancelMotion()
                }
            }
            task.await()
        }

    internal fun cancelMotion() {
        motionWatcher?.cancel()
        motionWatcher = null
        motionTask?.cancel()
        motionTask = null
    }
    private val songLyrics = SongLyrics(store, lookup ?: api)
    val github by lazy { GitHubSync(this) }
    internal val updates by lazy { AppUpdates(app, scope) }
    private val prefs = app.getSharedPreferences("settings", 0)
    private val motionNotes by lazy { app.getSharedPreferences("song-motion-notes", 0) }
    private val mutable = MutableStateFlow(ScreenState(prefs = readPrefs()))
    val state = mutable.asStateFlow()
    private var loadJob: Job? = null
    @Volatile private var generation = 0L

    private data class LyricRequest(val action: String, val source: Provider?, val record: Track?)

    private var pendingLyrics: LyricRequest? = null
    private var lastReal = Playback()
    private var clockJob: Job? = null
    private val translationLock = Mutex()
    private val modelSettingsLock = Mutex()
    private var annotationSaveJob: Job? = null
    val playback = com.example.lyricsflow.playback.PlaybackMonitor(app, alternativeArtwork = { track ->
        val loader = com.example.lyricsflow.playback.ArtworkLoader(app, cacheNamespace = track.key)
        var image: android.graphics.Bitmap? = null
        for (provider in listOf(Provider.QQ, Provider.NETEASE)) {
            try { image = loader.load(api.artworkUrls(track, provider)) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Try the next independent catalogue. */ }
            if (image != null) break
        }
        image
    }) { if (monitorPlayback) onPlayback(it) }

    init {
        CalibrationOffsets.repairAccidental300(prefs)
        api.neteaseGateway = state.value.prefs.gateway
        playback.preferred = state.value.prefs.playbackApp
        reloadStyles()
        scope.launch {
            state
                .map { it.annotationRequestKey(romanization = false) }
                .distinctUntilChanged()
                .collectLatest { key ->
                    if (!key.enabled || !key.missing) return@collectLatest
                    val captured = state.value
                    val l = captured.lyrics ?: return@collectLatest
                    val track = captured.playback.track ?: return@collectLatest
                    try {
                        val rows = translate(captured)
                        applyTranslation(rows, l.hash, track.key, l.source)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        message("自动翻译未完成：${e.message}")
                    }
                }
        }
        // Changing visibility or song cancels the previous pronunciation request.
        scope.launch {
            state.map { it.annotationRequestKey(romanization = true) }.distinctUntilChanged().collectLatest { key ->
                if (!key.enabled || !key.missing) return@collectLatest
                val captured = state.value
                val l = captured.lyrics ?: return@collectLatest
                val track = captured.playback.track ?: return@collectLatest
                mutable.update { it.copy(romanizationBusy = true) }
                try {
                    val rows = translate(captured, romanization = true)
                    applyTranslation(rows, l.hash, track.key, l.source, romanization = true)
                    if (rows.any { it.needsAlignment() })
                        message("部分词组对应未通过校验，已保留整句标注；可关闭再开启“罗”重试")
                } catch (e: CancellationException) { throw e }
                  catch (e: Exception) { message("罗马音生成未完成：${e.message}；可关闭后重新开启重试") }
                finally { mutable.update { it.copy(romanizationBusy = false) } }
            }
        }
    }

    fun style(raw: String) {
        val spec = StyleCodec.parse(raw)
        val o = jsonObject(raw)
        val a = o.getJSONArray("targets")
        val targets = (0 until a.length()).map { a.getString(it) }
        mutable.update {
            it.copy(
                styleRaw = if ("home" in targets) raw else it.styleRaw,
                overlayStyleRaw = if ("overlay" in targets) raw else it.overlayStyleRaw,
            )
        }
        if ("home" in targets)
            preferences(state.value.prefs.copy(free = spec.mode == "free", fontSize = spec.size,
                translationSize = o.optJSONObject("text")?.optJSONObject("translation")
                    ?.optDouble("textSizeSp", state.value.prefs.translationSize.toDouble())?.toFloat()
                    ?.coerceIn(8f, 48f) ?: state.value.prefs.translationSize,
                romanizationSize = o.optJSONObject("text")?.optJSONObject("romanization")
                    ?.optDouble("textSizeSp", state.value.prefs.romanizationSize.toDouble())?.toFloat()
                    ?.coerceIn(8f, 40f) ?: state.value.prefs.romanizationSize))
        scope.launch(Dispatchers.IO) {
            for (target in targets) store.put("style", target, raw)
            store.put("style", "user:${o.getString("id")}", raw)
        }
    }

    fun reloadStyles() {
        scope.launch {
            val pair =
                withContext(Dispatchers.IO) {
                    val legacy = store.get("style", "active").orEmpty()
                    (store.get("style", "home") ?: legacy) to
                        (store.get("style", "overlay") ?: legacy)
                }
            mutable.update { it.copy(styleRaw = pair.first, overlayStyleRaw = pair.second) }
        }
    }

    private fun readPrefs() =
        Preferences(
            prefs.getBoolean("translation", true),
            prefs.getBoolean("romanization", false),
            prefs.getBoolean("free", false),
            prefs.getFloat("fontSize", 30f),
            prefs.getString("dark", "system")!!,
            prefs.getInt("palette", 4),
            prefs.getBoolean("reduced", false),
            prefs.getFloat("overlaySize", 22f),
            prefs.getFloat("overlayAlpha", .85f).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: .85f,
            prefs.getBoolean("overlayTranslation", true),
            prefs.getString("url", "")!!,
            prefs.getString("model", "")!!,
            prefs.getBoolean("consent", false),
            prefs.getString("gateway", "")!!,
            prefs.getString("playbackApp", "")!!,
            prefs.getString("background", "cover")!!,
            prefs.getBoolean("autoTranslate", false),
            prefs.getBoolean("autoSources", true),
            prefs.getFloat("coverBlur", 8f).takeIf { it.isFinite() }?.coerceIn(0f, 24f) ?: 8f,
            OverlayColors.normalize(prefs.getString("overlayColor", "").orEmpty()).orEmpty(),
            prefs.getBoolean("coverMesh", true),
            prefs.getFloat("translationSize", (prefs.getFloat("fontSize", 30f) * .6f).coerceAtLeast(16f))
                .takeIf { it.isFinite() }?.coerceIn(8f, 48f) ?: 18f,
            prefs.getFloat("romanizationSize", 13f).takeIf { it.isFinite() }?.coerceIn(8f, 40f) ?: 13f,
            prefs.getBoolean("songMotion", false),
            if (prefs.contains("overlaySizeExplicit")) prefs.getBoolean("overlaySizeExplicit", false)
            else prefs.contains("overlaySize") && prefs.getFloat("overlaySize", 22f) != 22f,
        )

    internal fun hasModelKey(url: String): Boolean = secrets.read(url).isNotBlank()

    internal fun songMotionNotes(trackKey: String) = SongMotionNotes(
        motionNotes.getString("genre:$trackKey", "").orEmpty(),
        motionNotes.getString("background:$trackKey", "").orEmpty(),
    )

    internal fun saveSongMotionNotes(trackKey: String, notes: SongMotionNotes) {
        if (state.value.playback.track?.key == trackKey && songMotionNotes(trackKey) != notes)
            cancelMotion()
        motionNotes.edit().apply {
            fun save(field: String, value: String) {
                val key = "$field:$trackKey"
                if (value.isBlank()) remove(key) else putString(key, value.trim())
            }
            save("genre", notes.genre.take(SongMotionNotes.GENRE_LIMIT))
            save("background", notes.background.take(SongMotionNotes.BACKGROUND_LIMIT))
        }.apply()
    }

    internal suspend fun saveModelSettings(url: String, model: String, key: String, consent: Boolean) =
        modelSettingsLock.withLock {
            val base = url.trim().trimEnd('/')
            val service = requireNotNull(modelServiceId(base)) { "请输入有效的 HTTPS API 地址" }
            require(model.isNotBlank()) { "请输入模型名称" }
            val old = state.value.prefs.translationUrl
            val changed = service != modelServiceId(old)
            require(!changed || old.isBlank() || key.isNotBlank()) { "更换服务后请重新填写 API Key" }
            withContext(Dispatchers.IO) {
                if (key.isNotBlank()) secrets.write(key.trim(), base)
                else if (consent) require(secrets.read(base).isNotBlank()) { "请填写 API Key" }
            }
            preferences(state.value.prefs.copy(translationUrl = base, model = model.trim(), consent = consent),
                credentialsChanged = key.isNotBlank())
        }

    internal suspend fun revokeModel() = modelSettingsLock.withLock {
        preferences(state.value.prefs.copy(consent = false), credentialsChanged = true)
        withContext(Dispatchers.IO) { secrets.write("") }
    }

    fun preferences(p: Preferences, credentialsChanged: Boolean = false) {
        val playbackSelectionChanged = state.value.prefs.playbackApp != p.playbackApp
        prefs
            .edit()
            .putBoolean("translation", p.translation)
            .putBoolean("romanization", p.romanization)
            .putBoolean("songMotion", p.songMotion)
            .putBoolean("free", p.free)
            .putFloat("fontSize", p.fontSize)
            .putFloat("translationSize", p.translationSize)
            .putFloat("romanizationSize", p.romanizationSize)
            .putString("dark", p.dark)
            .putInt("palette", p.palette)
            .putBoolean("reduced", p.reduced)
            .putFloat("overlaySize", p.overlaySize)
            .putBoolean("overlaySizeExplicit", p.overlaySizeExplicit)
            .putFloat("overlayAlpha", p.overlayAlpha)
            .putBoolean("overlayTranslation", p.overlayTranslation)
            .putString("overlayColor", p.overlayColor)
            .putString("url", p.translationUrl)
            .putString("model", p.model)
            .putBoolean("consent", p.consent)
            .putString("gateway", p.gateway)
            .putString("playbackApp", p.playbackApp)
            .putString("background", p.background)
            .putFloat("coverBlur", p.coverBlur)
            .putBoolean("coverMesh", p.coverMesh)
            .putBoolean("autoTranslate", p.autoTranslate)
            .putBoolean("autoSources", p.autoSources)
            .apply()
        api.neteaseGateway = p.gateway
        mutable.update { it.copy(prefs = p, modelRevision = it.modelRevision + if (credentialsChanged) 1 else 0) }
        playback.preferred = p.playbackApp
        if (playbackSelectionChanged) playback.refresh()
    }

    fun message(value: String) {
        mutable.update { it.copy(message = value, toast = value) }
    }

    fun consumeToast(value: String) {
        mutable.update { if (it.toast == value) it.copy(toast = "") else it }
    }

    fun backgroundChanged() {
        mutable.update { it.copy(imageRevision = it.imageRevision + 1) }
    }

    fun onPlayback(p: Playback) {
        lastReal = p
        if (state.value.demo || state.value.browsing) return
        val old = state.value
        val changed = p.track?.key != old.playback.track?.key
        val durationArrived =
            !changed &&
                p.track != null &&
                p.track.duration > 0 &&
                (old.playback.track?.duration ?: 0) <= 0 &&
                old.lyrics == null
        mutable.update { it.copy(playback = p) }
        if (changed) {
            resetContent()
            if (p.track != null) {
                reloadSaved(p.track)
                val source = runCatching {
                    Provider.valueOf(
                        prefs.getString(
                            "source:${p.track.key}",
                            prefs.getString("lyricPriority", "QQ"),
                        )!!
                    )
                }
                    .getOrDefault(Provider.QQ)
                mutable.update { it.copy(source = source) }
                loadAutomatic(p.track)
            }
        } else if (durationArrived) {
            val pending = pendingLyrics
            loadAutomatic(p.track!!, pending?.action ?: "load", pending?.source, pending?.record)
        }
    }

    fun live() {
        clockJob?.cancel()
        val source = runCatching {
            Provider.valueOf(
                prefs.getString(
                    "source:${lastReal.track?.key}",
                    prefs.getString("lyricPriority", "QQ"),
                )!!
            )
        }
            .getOrDefault(Provider.QQ)
        mutable.update {
            it.copy(demo = false, browsing = false, playback = lastReal, source = source)
        }
        resetContent()
        lastReal.track?.let {
            reloadSaved(it)
            loadAutomatic(it)
        }
        playback.refresh()
    }

    fun preview() {
        resetContent()
        clockJob?.cancel()
        mutable.update {
            it.copy(
                demo = true,
                browsing = false,
                source = Provider.LOCAL,
                playback =
                    Playback(Demo.track, "预览 · 自有示例", false, 27000, SystemClock.elapsedRealtime()),
                lyrics = Demo.lyrics,
                binding = null,
                busy = false,
                message = "预览模式 · 示例歌词由 LyricsFlow 创作，不播放音频",
                delay = 0,
            )
        }
    }

    fun demoPlay() {
        if (!state.value.demo) return
        val p = state.value.playback
        val now = SystemClock.elapsedRealtime()
        val at = p.at(now)
        val restart = !p.playing && at >= Demo.track.duration
        mutable.update {
            it.copy(
                playback =
                    p.copy(
                        position = if (restart) 0 else at,
                        updatedAt = now,
                        playing = !p.playing,
                    )
            )
        }
    }

    fun demoSeek(position: Long) {
        if (state.value.demo)
            mutable.update {
                it.copy(
                    playback =
                        it.playback.copy(
                            position = position,
                            updatedAt = SystemClock.elapsedRealtime(),
                        )
                )
            }
    }

    private fun resetContent() {
        generation++
        loadJob?.cancel()
        pendingLyrics = null
        mutable.update {
            it.copy(
                lyrics = null,
                binding = null,
                busy = false,
                delay = 0,
                message = "",
                matchNotice = "",
                saved = false,
                selectionMode = "auto",
                requestedSource = null,
            )
        }
    }

    fun selectSource(p: Provider) {
        require(p in LYRIC_PROVIDERS)
        val s = state.value
        if (!s.busy && s.lyrics?.source == p && s.selectionMode == "record") return
        state.value.playback.track?.let { loadAutomatic(it, "select", p) }
    }

    fun browse(t: Track) {
        clockJob?.cancel()
        mutable.update {
            it.copy(demo = false, browsing = true, playback = Playback(t, "手动浏览 · 未播放音频"))
        }
        resetContent()
        bind(t)
    }

    fun browseLocal(t: Track, l: Lyrics) {
        resetContent()
        mutable.update {
            it.copy(
                demo = false,
                browsing = true,
                playback = Playback(t, "本地歌词库"),
                lyrics = l,
                source = l.source,
                delay = offset(t, l.source),
            )
        }
        reloadSaved(t)
    }

    private fun reloadSaved(t: Track) {
        scope.launch {
            val saved = withContext(Dispatchers.IO) { store.get("saved", t.key) != null }
            mutable.update { if (it.playback.track?.key == t.key) it.copy(saved = saved) else it }
        }
    }

    fun bind(t: Track) {
        if (state.value.playback.track == null) {
            browse(t)
            return
        }
        loadAutomatic(state.value.playback.track ?: t, "bind", t.provider, t)
    }

    private fun loadAutomatic(
        track: Track,
        action: String = "load",
        requested: Provider? = null,
        record: Track? = null,
    ) {
        val token = ++generation
        loadJob?.cancel()
        pendingLyrics = LyricRequest(action, requested, record)
        val old = state.value
        val busyText =
            when (action) {
                "select" -> "正在切换到 ${requested?.label}…"
                "bind" -> "正在绑定 ${requested?.label} 歌词…"
                "refresh" -> "正在刷新 ${requested?.label} 歌词…"
                "auto" -> "正在重新匹配…"
                else -> "正在匹配歌词…"
            }
        mutable.update {
            it.copy(
                busy = true,
                message = busyText,
                matchNotice = if (it.lyrics != null) busyText else "",
                requestedSource = requested,
            )
        }
        var target = requested ?: old.source
        fun currentRequest() = token == generation && state.value.playback.track?.key == track.key
        fun failed(reason: String) {
            if (!currentRequest()) return
            val label =
                when (action) {
                    "select" -> "切换到 ${target.label} 失败"
                    "bind" -> "绑定 ${target.label} 失败"
                    "refresh" -> "刷新 ${target.label} 失败"
                    else -> "歌词匹配未完成"
                }
            mutable.update {
                val kept = it.lyrics?.source
                val text = "$label（$reason）" +
                    if (kept != null) "，仍显示 ${kept.label} 歌词" else ""
                it.copy(
                    busy = false,
                    source = kept ?: target,
                    message = text,
                    matchNotice = if (kept != null) text else "",
                    requestedSource = target,
                )
            }
            // Retain the request for one retry if missing duration metadata arrives later.
        }
        loadJob = scope.launch {
            try {
                if (action == "load") delay(300)
                val current = state.value.playback.track?.takeIf { it.key == track.key } ?: track
                val choice =
                    withContext(Dispatchers.IO) {
                        songLyrics.selection(current)
                            ?: prefs
                                .getString("source:${current.key}", null)
                                ?.let { runCatching { Provider.valueOf(it) }.getOrNull() }
                                ?.let { songLyrics.legacy(current, it) }
                    }
                val pinned = choice?.takeIf { it.pinned && action == "load" }
                target =
                    requested
                        ?: pinned?.source
                        ?: if (state.value.prefs.autoSources || action == "auto") Provider.QQ
                        else
                            runCatching {
                                    Provider.valueOf(prefs.getString("lyricPriority", "QQ")!!)
                                }
                                .getOrDefault(Provider.QQ)
                val fallback =
                    action == "auto" ||
                        action == "load" && pinned == null && state.value.prefs.autoSources
                val exact = action in listOf("refresh", "bind") || pinned?.mode == "record"
                val wanted = record ?: pinned?.record
                suspend fun lookup(source: Provider) =
                    withContext(Dispatchers.IO) {
                        songLyrics.lookup(
                            current,
                            source,
                            action == "refresh",
                            exact,
                            wanted?.takeIf { it.provider == source },
                            action == "auto",
                        )
                    }
                val result =
                    withTimeout(56000) {
                        if (target == Provider.LOCAL) {
                            val local = lookup(target)
                            LyricsResolution(
                                local.resolved,
                                if (local.resolved == null)
                                    listOf(SourceAttempt(target, local.reason))
                                else emptyList(),
                            )
                        } else
                            AutomaticLyrics.resolve(
                                target,
                                fallback,
                                { source, index, total ->
                                    if (currentRequest())
                                        mutable.update {
                                            it.copy(
                                                message = "正在匹配 ${source.label}（$index/$total）…"
                                            )
                                        }
                                },
                            ) {
                                lookup(it)
                            }
                    }
                if (!currentRequest()) return@launch
                val found = result.resolved
                if (found == null) {
                    failed(
                        result.attempts
                            .joinToString("；") { "${it.source.label}：${it.reason}" }
                            .ifBlank { "没有可用歌词" }
                    )
                    return@launch
                }
                val actual = found.lyrics.source
                val mode =
                    when (action) {
                        "select" -> "source"
                        "bind" -> "record"
                        "auto" -> "auto"
                        else -> choice?.mode ?: "auto"
                    }
                val candidateChoice = SongSelection(current, actual, found.binding, mode)
                val selected =
                    choice?.takeIf {
                        it.copy(updatedAt = 0) == candidateChoice.copy(updatedAt = 0)
                    } ?: candidateChoice
                val saved =
                    withContext(Dispatchers.IO) {
                        val rows =
                            mutableListOf(
                                Triple(
                                    "lyrics",
                                    "${track.key}:${actual.name}",
                                    lyricsJson(found.lyrics).toString(),
                                ),
                                Triple("selection", track.key, selected.json().toString()),
                            )
                        found.binding?.let {
                            rows +=
                                Triple(
                                    "binding",
                                    "${track.key}:${actual.name}",
                                    trackJson(it).toString(),
                                )
                        }
                        store.restore(rows) { token == generation }
                        store.get("saved", track.key) != null
                    }
                if (!currentRequest()) return@launch
                prefs
                    .edit()
                    .apply {
                        if (selected.pinned) putString("source:${track.key}", actual.name)
                        else remove("source:${track.key}")
                    }
                    .apply()
                val feedback =
                    if (found.notice.isNotBlank()) ""
                    else when (action) {
                        "select", "bind" -> "已保存 ${actual.label} 歌词选择"
                        "refresh" -> "已刷新 ${actual.label} 歌词"
                        "auto" -> "已重新自动匹配到 ${actual.label}"
                        else -> ""
                    }
                mutable.update {
                    it.copy(
                        binding = found.binding,
                        lyrics = found.lyrics,
                        source = actual,
                        busy = false,
                        delay = offset(track, actual),
                        message = if (found.cached) "已载入本地歌词" else "",
                        matchNotice = found.notice,
                        toast = feedback.ifBlank { it.toast },
                        selectionMode = mode,
                        requestedSource = null,
                        saved = saved,
                    )
                }
                pendingLyrics = null
            } catch (_: TimeoutCancellationException) {
                failed("请求超时，请稍后重试")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(e.message ?: "请求失败")
            }
        }
    }

    /** Refresh the displayed record; never restart global provider matching. */
    fun refresh() {
        if (monitorPlayback) playback.retryArtwork()
        val s = state.value
        s.playback.track?.let {
            loadAutomatic(
                it,
                "refresh",
                s.lyrics?.source ?: s.requestedSource ?: s.source,
                s.binding,
            )
        }
    }

    fun matchAutomatically() {
        state.value.playback.track?.let { loadAutomatic(it, "auto") }
    }

    fun reloadRememberedLyrics() {
        val s = state.value
        if (!s.demo && !s.browsing) s.playback.track?.let { loadAutomatic(it) }
    }

    private fun offset(t: Track, p: Provider) = prefs.getLong("delay:${t.key}:${p.name}", 0)

    fun setLyricOffset(value: Long) {
        val v = value.coerceIn(-10000, 10000)
        state.value.playback.track?.let {
            prefs.edit().putLong("delay:${it.key}:${state.value.source}", v).apply()
        }
        mutable.update { it.copy(delay = v) }
    }

    fun overlay(active: Boolean, locked: Boolean = state.value.locked) {
        mutable.update { it.copy(overlay = active, locked = locked) }
    }

    fun installLyrics(track: Track?, lyrics: Lyrics) {
        val t = track ?: state.value.playback.track ?: Track("导入的歌词")
        val switching = t.key != state.value.playback.track?.key
        val token = ++generation
        loadJob?.cancel()
        pendingLyrics = null
        mutable.update { it.copy(busy = true) }
        val local = lyrics.copy(source = Provider.LOCAL)
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    store.restore(
                        listOf(
                            Triple("lyrics", "${t.key}:LOCAL", lyricsJson(local).toString()),
                            Triple(
                                "selection",
                                t.key,
                                SongSelection(t, Provider.LOCAL, null, "record").json().toString(),
                            ),
                        )
                    ) {
                        token == generation
                    }
                    store.get("saved", t.key) != null
                }
                if (token == generation) {
                    prefs.edit().putString("source:${t.key}", "LOCAL").apply()
                    mutable.update {
                        it.copy(
                            demo = !switching && it.demo,
                            browsing = switching || it.browsing,
                            playback = if (switching) Playback(t, "本地导入") else it.playback,
                            lyrics = local,
                            delay = offset(t, Provider.LOCAL),
                            saved = saved,
                            binding = null,
                            source = Provider.LOCAL,
                            busy = false,
                            message = "已导入本地歌词",
                            matchNotice = "",
                            toast = "已导入本地歌词",
                            selectionMode = "record",
                            requestedSource = null,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token == generation) {
                    mutable.update { it.copy(busy = false) }
                    message("导入未完成：${e.message}")
                }
            }
        }
    }

    fun commentPreference(key: String) = prefs.getString("comments:$key", "").orEmpty()

    fun commentPreference(key: String, value: String) {
        prefs.edit().putString("comments:$key", value).apply()
    }

    suspend fun commentBinding(track: Track, source: Provider): Track? =
        withContext(Dispatchers.IO) {
            require(source in listOf(Provider.QQ, Provider.NETEASE))
            val key = "${track.key}:${source.name}"
            (store.get("commentBinding", key) ?: store.get("binding", key))
                ?.let { readTrack(JSONObject(it)) }
                ?.takeIf { it.provider == source }
        }

    suspend fun bindComments(track: Track, record: Track) =
        withContext(Dispatchers.IO) {
            require(record.provider in listOf(Provider.QQ, Provider.NETEASE))
            store.put(
                "commentBinding",
                "${track.key}:${record.provider.name}",
                trackJson(record).toString(),
            )
        }

    fun trackPreferences(): JSONObject =
        JSONObject().apply {
            prefs.all.forEach { (k, v) ->
                if (k.startsWith("source:") || k.startsWith("delay:") || k.startsWith("comments:"))
                    put(k, v)
            }
        }

    fun restoreTrackPreferences(o: JSONObject) {
        val edit = prefs.edit()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            require(k.length <= 200)
            when {
                k.startsWith("delay:") -> {
                    val v = o.getLong(k)
                    require(v in -10000L..10000L)
                    edit.putLong(k, v)
                }
                k.startsWith("source:") -> {
                    val v = o.getString(k)
                    Provider.valueOf(v)
                    edit.putString(k, v)
                }
                k.startsWith("comments:") -> {
                    val v = o.getString(k)
                    require(v in listOf("QQ", "NETEASE"))
                    edit.putString(k, v)
                }
                else -> error("未知逐曲配置")
            }
        }
        edit.apply()
    }

    fun saveCurrent() {
        val s = state.value
        val t = s.playback.track ?: return
        val l = s.lyrics ?: return
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    store.put(
                        "saved",
                        t.key,
                        JSONObject()
                            .put("track", trackJson(t))
                            .put("lyrics", lyricsJson(l))
                            .toString(),
                    )
                }
                mutable.update {
                    if (it.playback.track?.key == t.key)
                        it.copy(saved = true, message = "已保存到本地歌词库")
                    else it
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message("保存歌词失败：${e.message}")
            }
        }
    }

    suspend fun removeSaved(track: Track) {
        withContext(Dispatchers.IO) { store.remove("saved", track.key) }
        mutable.update { if (it.playback.track?.key == track.key) it.copy(saved = false) else it }
    }

    fun applyTranslation(
        rows: List<Line>,
        hash: String,
        trackKey: String,
        source: Provider,
        romanization: Boolean = false,
    ): Boolean {
        if (
            state.value.playback.track?.key == trackKey &&
                state.value.lyrics?.hash == hash &&
                state.value.lyrics?.source == source
        ) {
            val current = state.value.lyrics!!
            if (rows.size != current.lines.size || rows.indices.any {
                    rows[it].text != current.lines[it].text || rows[it].start != current.lines[it].start
                }) return false
            val l = current.copy(lines = current.lines.mapIndexed { i, line ->
                if (romanization) line.copy(romanization = line.romanization.ifBlank { rows[i].romanization },
                    alignment = line.alignment.ifEmpty { rows[i].alignment })
                else if (line.translation.isBlank()) line.copy(translation = rows[i].translation,
                    translationKind = rows[i].translationKind, translationModel = rows[i].translationModel)
                else line
            })
            mutable.update { it.copy(lyrics = l) }
            val previous = annotationSaveJob
            annotationSaveJob = scope.launch {
                previous?.join()
                try {
                    withContext(Dispatchers.IO) {
                        store.annotate(trackKey, l)
                    }
                } catch (e: CancellationException) { throw e }
                  catch (e: Exception) { message("歌词标注保存未完成：${e.message}") }
            }
            return true
        }
        return false
    }

    suspend fun translate(s: ScreenState = state.value, romanization: Boolean = false): List<Line> = translationLock.withLock {
        val captured = s.lyrics ?: error("暂无歌词")
        val p = s.prefs
        val setupNeeded = "请先在「AI 模型与功能」配置并授权模型服务"
        require(p.consent) { setupNeeded }
        fun currentLyrics(): Lyrics {
            val current = state.value
            if (current.playback.track?.key != s.playback.track?.key ||
                current.lyrics?.source != captured.source || current.lyrics?.hash != captured.hash ||
                !current.prefs.consent || current.prefs.translationUrl != p.translationUrl ||
                current.prefs.model != p.model || current.modelRevision != s.modelRevision)
                throw CancellationException("歌曲、歌词或模型配置已切换")
            return current.lyrics!!
        }
        // A previous request may have filled the missing rows while this call waited for the mutex.
        val l = currentLyrics()
        val result = l.lines.toMutableList()
        val batch = l.lines.indices.filter {
            if (romanization) l.lines[it].needsAlignment()
            else l.lines[it].translation.isBlank() && needsChineseTranslation(l.lines[it].text)
        }
        if (batch.isNotEmpty()) {
            require(modelApiUri(p.translationUrl) != null && p.model.isNotBlank()) { setupNeeded }
            val key = withContext(Dispatchers.IO) { secrets.read(p.translationUrl) }
            require(key.isNotBlank()) { setupNeeded }
            currentLyrics()
            val day =
                java.text
                    .SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
                    .format(java.util.Date())
            val count = prefs.getInt("translation-chars:$day", 0)
            val chars = batch.sumOf { l.lines[it].text.length }
            val calls = prefs.getInt("translation-calls:$day", 0)
            // Usage statistics only: manual and automatic translation have no daily app quota.
            prefs
                .edit()
                .putInt("translation-chars:$day", count + chars)
                .putInt("translation-calls:$day", calls + 1)
                .apply()
            val body = TranslationProtocol.request(p.translationUrl, p.model, batch, l.lines, romanization)
            val response =
                api.request(
                    p.translationUrl.trimEnd('/') + "/chat/completions",
                    body,
                    key,
                    readTimeoutMs = if (romanization) 120000 else 60000,
                )
            currentLyrics() // Manual requests must also reject results after configuration changes.
            val decoded = TranslationProtocol.decode(response, batch, l.lines, p.model, romanization)
            for (id in batch) result[id] = decoded[id]
        }
        result
    }
}
