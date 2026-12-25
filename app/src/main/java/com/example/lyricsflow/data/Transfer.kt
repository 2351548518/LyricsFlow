package com.example.lyricsflow.data

import com.example.lyricsflow.core.*
import java.io.*
import java.util.zip.*
import org.json.JSONArray
import org.json.JSONObject

data class StyleSpec(
    val name: String,
    val mode: String,
    val size: Float,
    val color: Long?,
    val alignment: String,
    val opacity: Float,
    val raw: String,
)

object StyleCodec {
    fun parse(raw: String): StyleSpec {
        require(raw.toByteArray().size <= 256000) { "主题超过 256 KB" }
        val o = jsonObject(raw)
        StyleSchema.validate(o)
        require(
            o.getString("format") == "lyricsflow.style" && o.getString("schemaVersion") == "1.0"
        ) {
            "不支持的主题格式或版本"
        }
        require(o.getString("id").matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "主题 ID 无效" }
        require(o.getString("name").length in 1..80) { "主题名无效" }
        val targets = o.getJSONArray("targets")
        require(targets.length() in 1..2)
        for (i in 0 until targets.length()) require(
            targets.getString(i) in listOf("home", "overlay")
        )
        val mode = o.getString("mode")
        require(mode in listOf("classic", "free"))
        val text = o.optJSONObject("text")
        val original = text?.optJSONObject("original")
        val size = original?.optDouble("textSizeSp", 30.0)?.toFloat() ?: 30f
        require(size in 10f..96f)
        fun validate(node: Any?, key: String = "", parentKey: String = "") {
            if (node is JSONObject) {
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    require(
                        k !in
                            listOf("script", "javascript", "html", "url", "eval", "code", "onClick")
                    ) {
                        "主题不能包含可执行代码或远程资源"
                    }
                    validate(node.get(k), k, key)
                }
            }
            if (node is JSONArray) {
                require(node.length() <= 64)
                for (i in 0 until node.length()) validate(node.get(i), key, parentKey)
            }
            if (node is Number) {
                val d = node.toDouble()
                require(d.isFinite())
                when (key) {
                    "textSizeSp" ->
                        if (parentKey == "translation" || parentKey == "romanization")
                            require(d in 8.0..96.0)
                        else require(d in 10.0..96.0)
                    "weight" -> require(d in 100.0..900.0)
                    "paddingDp",
                    "lineGapDp" -> require(d in 0.0..96.0)
                    "inactiveOpacity",
                    "activeAnchorY",
                    "dimAmount",
                    "atProgress" -> require(d in 0.0..1.0)
                    "scrollDurationMs" -> require(d in 0.0..1000.0)
                }
            }
            if (key == "fontAlias") require(node in listOf("sans-serif", "serif", "monospace"))
            if (key == "type")
                require(node in listOf("coverColor", "cover", "customImage", "solid"))
            if (key == "easing") require(node in listOf("linear", "easeIn", "easeOut", "easeInOut"))
            if (key == "property")
                require(
                    node in
                        listOf(
                            "opacity",
                            "scale",
                            "rotation",
                            "translationXRatio",
                            "translationYRatio",
                        )
                )
            if (key == "tracks" && node is JSONArray) require(node.length() <= 8) { "最多 8 条动画轨道" }
            if (node is JSONObject && node.has("property")) {
                val property = node.getString("property")
                val frames = node.getJSONArray("keyframes")
                for (i in 0 until frames.length()) {
                    val v = frames.getJSONObject(i).getDouble("value")
                    require(v.isFinite())
                    require(
                        when (property) {
                            "opacity" -> v in 0.0..1.0
                            "scale" -> v in .5..2.0
                            "rotation" -> v in -180.0..180.0
                            else -> v in -1.0..1.0
                        }
                    ) {
                        "动画数值超出允许范围"
                    }
                }
            }
            if (key == "keyframes" && node is JSONArray) {
                require(node.length() in 1..16)
                var last = -1.0
                var unit = ""
                for (i in 0 until node.length()) {
                    val f = node.getJSONObject(i)
                    require(f.has("atMs") xor f.has("atProgress"))
                    val u = if (f.has("atMs")) "atMs" else "atProgress"
                    require(unit.isBlank() || unit == u)
                    unit = u
                    val t = f.getDouble(u)
                    require(t >= last && t >= 0 && t <= if (u == "atMs") 10000 else 1)
                    last = t
                }
            }
            if (key == "color" || key == "fallbackColor")
                require(node is String && node.matches(Regex("#[0-9A-Fa-f]{8}"))) {
                    "颜色必须为 #AARRGGBB"
                }
        }
        validate(o)
        if (mode == "free") {
            val f = o.getJSONObject("freeLayout")
            require(
                f.getString("seedMode") == "trackLineStyle" &&
                    f.getInt("maxVisibleGroups") in 1..8 &&
                    f.getString("collisionPolicy") == "avoidThenPartition"
            )
        }
        val alignment = o.optJSONObject("layout")?.optString("alignment", "start") ?: "start"
        require(alignment in listOf("start", "center", "end"))
        val color =
            original
                ?.optString("color")
                ?.takeIf { it.isNotBlank() }
                ?.let {
                    require(it.matches(Regex("#[0-9A-Fa-f]{8}")))
                    it.drop(1).toLong(16)
                }
        return StyleSpec(
            o.getString("name"),
            mode,
            size,
            color,
            alignment,
            text?.optDouble("inactiveOpacity", .35)?.toFloat() ?: .35f,
            raw,
        )
    }

    fun preset(free: Boolean = false) =
        JSONObject()
            .put("format", "lyricsflow.style")
            .put("schemaVersion", "1.0")
            .put("id", if (free) "soft-free" else "soft-classic")
            .put("name", if (free) "流动诗页" else "经典双语")
            .put("targets", JSONArray().put("home").put("overlay"))
            .put("mode", if (free) "free" else "classic")
            .put("text", JSONObject().put("original", JSONObject().put("textSizeSp", 30)))
            .apply {
                if (free)
                    put(
                        "freeLayout",
                        JSONObject()
                            .put("seedMode", "trackLineStyle")
                            .put("maxVisibleGroups", 3)
                            .put("minTextSizeSp", 18)
                            .put("orientation", "mixed")
                            .put("collisionPolicy", "avoidThenPartition"),
                    )
            }
            .toString(2)
}

object Transfer {
    private val backupKinds = listOf("binding", "commentBinding", "lyrics", "saved", "style", "selection")
    private const val MAX_PER_KIND = 3000
    private const val MAX_BODY_BYTES = 16_000_000

    // Playback calibration belongs to the local track/source, not the lyric timestamps.
    /** Exact UTF-8 byte count without allocating a temporary ByteArray. */
    internal fun utf8ByteLength(text: String): Long {
        var bytes = 0L
        var i = 0
        val length = text.length
        while (i < length) {
            val ch = text[i]
            when {
                ch.code < 0x80 -> bytes += 1
                ch.code < 0x800 -> bytes += 2
                ch.isHighSurrogate() && i + 1 < length && text[i + 1].isLowSurrogate() -> {
                    bytes += 4
                    i++
                }
                else -> bytes += 3
            }
            i++
        }
        return bytes
    }

    fun lyricPackage(t: Track, l: Lyrics) =
        lyricsJson(l)
            .put("format", "lyricsflow.lyrics")
            .put("schemaVersion", "1.0")
            .put("track", trackJson(t))
            .put(
                "source",
                JSONObject()
                    .put("providerId", l.source.name.lowercase())
                    .put("providerTrackId", t.sourceId.ifBlank { null })
                    .put("attribution", l.source.label),
            )
            .toString(2)

    fun importLyrics(raw: String, duration: Long): Pair<Track?, Lyrics> {
        require(utf8ByteLength(raw) <= 2_000_000) { "歌词超过 2 MB" }
        if (!raw.trimStart().startsWith("{"))
            return null to Lyrics(LyricParser.parse(raw, duration), Provider.LOCAL)
        val o = jsonObject(raw)
        require(
            o.getString("format") == "lyricsflow.lyrics" && o.getString("schemaVersion") == "1.0"
        ) {
            "不支持的歌词包"
        }
        val track =
            o.optJSONObject("track")?.let {
                val a = it.optJSONArray("artists")
                Track(
                    it.getString("title"),
                    it.optString("artist").ifBlank {
                        if (a != null)
                            (0 until a.length()).joinToString(" / ") { n -> a.getString(n) }
                        else ""
                    },
                    it.optString("album"),
                    it.optLong("durationMs", it.optLong("duration")),
                )
            }
        return track to readLyrics(o).copy(source = Provider.LOCAL)
    }

    fun lrc(l: Lyrics, translation: Boolean = false): String =
        l.lines.joinToString("\n") { r ->
            val s = r.start
            val prefix =
                if (s == null) "" else "[%02d:%02d.%03d]".format(s / 60000, s / 1000 % 60, s % 1000)
            prefix + if (translation) r.translation else r.text
        }

    fun backup(graph: AppGraph, includeBackground: Boolean = true): ByteArray {
        return SnapshotFiles.zip(backupFiles(graph, includeBackground))
    }

    /** GitHub stores JSON blobs directly; only exports and recovery files need a ZIP. */
    internal fun backupFiles(graph: AppGraph, includeBackground: Boolean = true): Map<String, ByteArray> {
        val files = linkedMapOf<String, ByteArray>()
        fun add(name: String, text: String) {
            files[name] = text.toByteArray(Charsets.UTF_8)
        }
        // Preserve the v1.0 layout for small backups. A single match can create three records.
        val data = ByteArrayOutputStream()
        var count = 0
        var size = 0L
        data.write('['.code)
        synchronized(graph.store) {
            for (kind in backupKinds) {
                var entries = 0
                graph.store.visit(kind) { id, body ->
                    require(++entries <= MAX_PER_KIND) { "单类资料超过 3000 项，无法生成完整备份" }
                    size += utf8ByteLength(body)
                    require(size <= MAX_BODY_BYTES) { "资料超过 16 MB，无法生成完整备份" }
                    if (count++ > 0) data.write(','.code)
                    val record = JSONObject().put("kind", kind).put("id", id).put("body", body)
                    data.write(record.toString().toByteArray())
                    require(data.size() < 20_000_000) { "备份超过 20 MB" }
                }
            }
        }
        data.write(']'.code)
        add(
            "manifest.json",
            JSONObject()
                .put("format", "lyricsflow.backup")
                .put("schemaVersion", if (count <= MAX_PER_KIND) "1.0" else "1.1")
                .toString(),
        )
        files["data.json"] = data.toByteArray()
        val p = graph.state.value.prefs
        val settings =
            JSONObject()
                .put("translation", p.translation)
                .put("romanization", p.romanization)
                .put("free", p.free)
                .put("fontSize", p.fontSize)
                .put("translationSize", p.translationSize)
                .put("romanizationSize", p.romanizationSize)
                .put("dark", p.dark)
                .put("palette", p.palette)
                .put("reduced", p.reduced)
                .put("autoSources", p.autoSources)
                .put("overlaySize", p.overlaySize)
                .put("overlayAlpha", p.overlayAlpha)
                .put("overlayTranslation", p.overlayTranslation)
                .put("overlayColor", p.overlayColor)
                .put("background", p.background)
                .put("coverBlur", p.coverBlur)
                .put("coverMesh", p.coverMesh)
                .put("trackPreferences", graph.trackPreferences())
        val image = File(graph.app.filesDir, "background.jpg")
        if (includeBackground && image.exists())
            settings.put(
                "backgroundImage",
                android.util.Base64.encodeToString(
                    image.readBytes(),
                    android.util.Base64.NO_WRAP,
                ),
            )
        add("settings.json", settings.toString())
        require(files.values.sumOf { it.size.toLong() } <= 20_000_000) { "备份超过 20 MB" }
        return files
    }

    fun validateBackup(bytes: ByteArray): Pair<List<Triple<String, String, String>>, JSONObject> {
        return validateBackupFiles(SnapshotFiles.readArchive(bytes))
    }

    /** Share the exact same schema/content validation between ZIP imports and GitHub blobs. */
    internal fun validateBackupFiles(files: Map<String, ByteArray>): Pair<List<Triple<String, String, String>>, JSONObject> {
        require(files.keys.all { it in SnapshotFiles.names }) { "备份含未知或不安全路径" }
        require(files.values.sumOf { it.size.toLong() } <= 20_000_000) { "备份超过 20 MB" }
        fun content(name: String) = files[name]?.toString(Charsets.UTF_8)
        val manifest = jsonObject(content("manifest.json") ?: error("缺少 manifest"))
        val version = manifest.getString("schemaVersion")
        require(manifest.getString("format") == "lyricsflow.backup" && version in setOf("1.0", "1.1"))
        val a = jsonArray(content("data.json") ?: error("缺少数据"))
        require(a.length() <= if (version == "1.0") MAX_PER_KIND else MAX_PER_KIND * backupKinds.size)
        val counts = mutableMapOf<String, Int>()
        var bodyBytes = 0L
        val rows =
            (0 until a.length()).map {
                val r = a.getJSONObject(it)
                val k = r.getString("kind")
                val id = r.getString("id")
                val b = r.getString("body")
                require(k in backupKinds && id.length <= 300)
                val count = counts.getOrDefault(k, 0) + 1
                require(count <= MAX_PER_KIND) { "单类资料超过 3000 项" }
                counts[k] = count
                bodyBytes += utf8ByteLength(b)
                require(bodyBytes <= MAX_BODY_BYTES) { "资料超过 16 MB" }
                when (k) {
                    "selection" -> SongSelection.read(id, jsonObject(b))
                    "binding" -> readTrack(jsonObject(b))
                    "commentBinding" -> {
                        val record = readTrack(jsonObject(b))
                        require(record.provider in listOf(Provider.QQ, Provider.NETEASE))
                    }
                    "lyrics" -> readLyrics(jsonObject(b))
                    "saved" -> {
                        val o = jsonObject(b)
                        readTrack(o.getJSONObject("track"))
                        readLyrics(o.getJSONObject("lyrics"))
                    }
                    "style" -> StyleCodec.parse(b)
                }
                Triple(k, id, b)
            }
        val settings = jsonObject(content("settings.json") ?: "{}")
        if (settings.has("overlayColor"))
            require(OverlayColors.normalize(settings.getString("overlayColor")) != null) {
                "悬浮歌词颜色应为 #RRGGBB，或留空跟随主题"
            }
        settings.optJSONObject("trackPreferences")?.let { o ->
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                require(k.length <= 200)
                when {
                    k.startsWith("delay:") -> require(o.getLong(k) in -10000L..10000L)
                    k.startsWith("source:") -> Provider.valueOf(o.getString(k))
                    k.startsWith("comments:") -> require(o.getString(k) in listOf("QQ", "NETEASE"))
                    else -> error("未知逐曲配置")
                }
            }
        }
        if (settings.has("backgroundImage")) {
            val b =
                android.util.Base64.decode(
                    settings.getString("backgroundImage"),
                    android.util.Base64.DEFAULT,
                )
            require(b.size <= 10_000_000)
            val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, opts)
            require(opts.outWidth in 1..1600 && opts.outHeight in 1..1600) { "备份图片无效" }
        }
        return rows to settings
    }
}
