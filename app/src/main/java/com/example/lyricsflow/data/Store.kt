package com.example.lyricsflow.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.lyricsflow.core.*
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

class Store(context: Context, name: String = "lyricsflow.db") : SQLiteOpenHelper(context, name, null, 2) {
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        // WAL lets reads (e.g. Library / backup previews) proceed during cache writes and evictions.
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE entries (kind TEXT NOT NULL, id TEXT NOT NULL, body TEXT NOT NULL, updated INTEGER NOT NULL, PRIMARY KEY(kind,id))"
        )
        createCacheIndex(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        check(oldVersion == 1 && newVersion == 2)
        // v1 wrote complete motion documents under hashed IDs alongside HTTP responses.
        db.execSQL("""UPDATE entries SET kind='motion'
            WHERE kind='cache' AND body LIKE '{"format":"lyricsflow.song-motion",%'""")
        createCacheIndex(db)
    }

    private fun createCacheIndex(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX entries_updated ON entries(kind,updated)")
        db.execSQL("CREATE TABLE cache_usage (kind TEXT PRIMARY KEY, bytes INTEGER NOT NULL)")
        for (kind in listOf("cache", "motion")) {
            db.execSQL("""INSERT INTO cache_usage SELECT ?, COALESCE(SUM(length(CAST(body AS BLOB))),0)
                FROM entries WHERE kind=?""", arrayOf(kind, kind))
        }
        // SQLite rolls the counters back along with the data, including during bulk restores.
        db.execSQL("""CREATE TRIGGER cache_insert AFTER INSERT ON entries
            WHEN NEW.kind IN ('cache','motion') BEGIN
            UPDATE cache_usage SET bytes=bytes+length(CAST(NEW.body AS BLOB)) WHERE kind=NEW.kind;
            END""")
        db.execSQL("""CREATE TRIGGER cache_delete AFTER DELETE ON entries
            WHEN OLD.kind IN ('cache','motion') BEGIN
            UPDATE cache_usage SET bytes=bytes-length(CAST(OLD.body AS BLOB)) WHERE kind=OLD.kind;
            END""")
    }

    @Synchronized
    fun cacheBytes(kind: String): Long =
        readableDatabase.rawQuery("SELECT bytes FROM cache_usage WHERE kind=?", arrayOf(kind))
            .use { check(it.moveToFirst()); it.getLong(0) }

    private fun trimCache(db: SQLiteDatabase, kind: String, limit: Long) {
        var remaining = cacheBytes(kind) - limit
        while (remaining > 0) {
            var count = 0
            db.rawQuery("""SELECT length(CAST(body AS BLOB)) FROM entries
                WHERE kind=? ORDER BY updated,rowid LIMIT 64""", arrayOf(kind)).use { rows ->
                while (remaining > 0 && rows.moveToNext()) {
                    remaining -= rows.getLong(0)
                    count++
                }
            }
            check(count > 0)
            db.execSQL("""DELETE FROM entries WHERE rowid IN
                (SELECT rowid FROM entries WHERE kind=? ORDER BY updated,rowid LIMIT ?)""", arrayOf<Any>(kind, count))
        }
    }

    @Synchronized
    fun put(kind: String, id: String, body: String) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("kind", kind)
            put("id", id)
            put("body", body)
            put("updated", System.currentTimeMillis())
        }
        val limit = when (kind) {
            "cache" -> 100L * 1024 * 1024
            "motion" -> 32L * 1024 * 1024
            else -> {
                db.replaceOrThrow("entries", null, values)
                return
            }
        }
        db.beginTransaction()
        try {
            // REPLACE can skip the implicit delete trigger. Delete explicitly for exact accounting.
            db.delete("entries", "kind=? AND id=?", arrayOf(kind, id))
            db.insertOrThrow("entries", null, values)
            trimCache(db, kind, limit)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun get(kind: String, id: String, maxAge: Long = Long.MAX_VALUE): String? =
        readableDatabase
            .query(
                "entries",
                arrayOf("body", "updated"),
                "kind=? AND id=?",
                arrayOf(kind, id),
                null,
                null,
                null,
            )
            .use { c ->
                if (c.moveToFirst() && System.currentTimeMillis() - c.getLong(1) <= maxAge)
                    c.getString(0)
                else null
            }

    @Synchronized
    internal fun savedIds(): List<String> =
        readableDatabase.rawQuery(
            "SELECT id FROM entries WHERE kind='saved' ORDER BY updated DESC,rowid DESC", null
        ).use { rows -> buildList { while (rows.moveToNext()) add(rows.getString(0)) } }

    @Synchronized
    internal fun visit(kind: String, consume: (String, String) -> Unit) {
        readableDatabase
            .query(
                "entries",
                arrayOf("id", "body"),
                "kind=?",
                arrayOf(kind),
                null,
                null,
                "updated DESC,rowid DESC",
            )
            .use { c -> while (c.moveToNext()) consume(c.getString(0), c.getString(1)) }
    }

    fun all(kind: String): List<Pair<String, String>> =
        buildList { visit(kind) { id, body -> add(id to body) } }

    /** Check the current recording and persist both user-data copies under one write transaction. */
    @Synchronized
    fun annotate(trackKey: String, lyrics: Lyrics) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val cacheKey = "$trackKey:${lyrics.source.name}"
            val cached = get("lyrics", cacheKey)?.let { readLyrics(JSONObject(it)) }
            if (cached == null || cached.hash == lyrics.hash)
                put("lyrics", cacheKey, lyricsJson(lyrics).toString())
            get("saved", trackKey)?.let { raw ->
                val saved = JSONObject(raw)
                val old = readLyrics(saved.getJSONObject("lyrics"))
                if (old.source == lyrics.source && old.hash == lyrics.hash) {
                    saved.put("lyrics", lyricsJson(lyrics))
                    put("saved", trackKey, saved.toString())
                }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    @Synchronized
    fun clearCache(kind: String = "cache") {
        require(kind == "cache" || kind == "motion")
        writableDatabase.delete("entries", "kind=?", arrayOf(kind))
    }

    @Synchronized
    fun remove(kind: String, id: String) {
        writableDatabase.delete("entries", "kind=? AND id=?", arrayOf(kind, id))
    }

    @Synchronized
    fun restore(rows: List<Triple<String, String, String>>, guard: () -> Boolean = { true }) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (!guard()) throw kotlinx.coroutines.CancellationException("Song changed")
            rows.forEach { (k, id, b) -> if (get(k, id) != b) put(k, id, b) }
            if (!guard()) throw kotlinx.coroutines.CancellationException("Song changed")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}

class Secrets(context: Context, private val slot: String = "key") {
    private val prefs = context.getSharedPreferences("credentials", Context.MODE_PRIVATE)
    // Older releases saved one unscoped key. Only the service configured at startup may use it.
    private val legacyService = if (slot == "key")
        modelServiceId(context.getSharedPreferences("settings", 0).getString("url", "").orEmpty())
    else null

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (ks.getKey("lyricsflow-key", null) as? SecretKey)
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                .apply {
                    init(
                        KeyGenParameterSpec.Builder(
                                "lyricsflow-key",
                                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                            )
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .build()
                    )
                }
                .generateKey()
    }

    // Credentials must be durable before a login/rotation is reported as successful.
    @android.annotation.SuppressLint("ApplySharedPref", "UseKtx")
    fun write(value: String, modelUrl: String? = null) {
        if (value.isEmpty()) {
            check(prefs.edit().remove(slot).remove("$slot:service").commit()) { "无法安全清除登录凭证" }
            return
        }
        val service = modelUrl?.let { requireNotNull(modelServiceId(it)) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        check(
            prefs
                .edit()
                .putString("$slot:service", service)
                .putString(
                    slot,
                    Base64.encodeToString(c.iv + c.doFinal(value.toByteArray()), Base64.NO_WRAP),
                )
                .commit()
        ) {
            "无法安全保存登录凭证"
        }
    }

    fun read(modelUrl: String? = null): String = runCatching {
        // Take one snapshot so a concurrent save cannot mix the old binding with a new key.
        val snapshot = prefs.all
        if (modelUrl != null) {
            val service = modelServiceId(modelUrl) ?: return ""
            if ((snapshot["$slot:service"] ?: legacyService) != service) return ""
        }
        val b = Base64.decode(snapshot[slot] as? String ?: return "", Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b.copyOfRange(0, 12)))
        String(c.doFinal(b.copyOfRange(12, b.size)))
    }
        .getOrDefault("")
}

fun trackJson(t: Track) =
    JSONObject()
        .put("title", t.title)
        .put("artist", t.artist)
        .put("artists", JSONArray().put(t.artist))
        .put("album", t.album)
        .put("duration", t.duration)
        .put("durationMs", t.duration)
        .put("provider", t.provider.name)
        .put("sourceId", t.sourceId)
        .put("mid", t.mid)
        .apply {
            if (t.genre.isNotBlank()) put("genre", t.genre)
            if (t.description.isNotBlank()) put("description", t.description)
        }

fun readTrack(o: JSONObject) =
    Track(
        o.getString("title"),
        o.optString("artist"),
        o.optString("album"),
        o.optLong("duration"),
        Provider.valueOf(o.optString("provider", "LOCAL")),
        o.optString("sourceId"),
        o.optString("mid"),
        o.optString("genre").take(SongMotionNotes.GENRE_LIMIT),
        o.optString("description").take(SongMotionNotes.BACKGROUND_LIMIT),
    )

fun lyricsJson(l: Lyrics): JSONObject =
    JSONObject()
        .put("source", l.source.name)
        .put("instrumental", l.instrumental)
        .put("providerRevision", l.providerRevision)
        .put(
            "lines",
            JSONArray().apply {
                l.lines.forEach { row ->
                    put(
                        JSONObject()
                            .put("startMs", row.start ?: JSONObject.NULL)
                            .put("endMs", row.end ?: JSONObject.NULL)
                            .put("text", row.text)
                            .put(
                                "translation",
                                JSONObject()
                                    .put("language", "zh-Hans")
                                    .put("text", row.translation)
                                    .put("kind", row.translationKind)
                                    .put("model", row.translationModel),
                            )
                            .put("romanization", row.romanization)
                            .put("alignment", JSONArray().apply {
                                row.alignment.forEach { part -> put(JSONObject()
                                    .put("text", part.text).put("romanization", part.romanization)
                                    .put("translation", part.translation)) }
                            })
                            .put(
                                "words",
                                JSONArray().apply {
                                    row.words.forEach { w ->
                                        put(
                                            JSONObject()
                                                .put("text", w.text)
                                                .put("startMs", w.start)
                                                .put("endMs", w.end)
                                        )
                                    }
                                },
                            )
                    )
                }
            },
        )

fun readLyrics(o: JSONObject): Lyrics {
    val a = o.getJSONArray("lines")
    require(a.length() <= 10000) { "行数过多" }
    return Lyrics(
        (0 until a.length())
            .map { n ->
                val r = a.getJSONObject(n)
                val ws = r.optJSONArray("words") ?: JSONArray()
                val t = r.opt("translation")
                val alignment = r.optJSONArray("alignment") ?: JSONArray()
                require(alignment.length() <= r.getString("text").length) { "逐词标注数量无效" }
                Line(
                    if (r.isNull("startMs")) null else r.getLong("startMs"),
                    if (r.isNull("endMs")) null else r.getLong("endMs"),
                    r.getString("text"),
                    if (t is JSONObject) t.optString("text") else r.optString("translation"),
                    r.optString("romanization").takeUnless { it == "null" }.orEmpty(),
                    (0 until ws.length()).map { i ->
                        val w = ws.getJSONObject(i)
                        Word(w.getString("text"), w.getLong("startMs"), w.getLong("endMs"))
                    },
                    if (t is JSONObject) t.optString("kind", "provider") else "provider",
                    if (t is JSONObject) t.optString("model") else "",
                    (0 until alignment.length()).map { i ->
                        val part = alignment.getJSONObject(i)
                        LyricAlignment(part.getString("text"), part.getString("romanization"), part.getString("translation"))
                    },
                )
            }
            .onEach { r ->
                require(r.start == null || r.start >= 0)
                require(r.end == null || r.start == null || r.end >= r.start)
                require(r.text.length <= 20000)
                require(r.alignment.isEmpty() || validAlignment(r.text, r.alignment)) { "逐词标注与原文不一致" }
                r.words.forEach { require(it.start >= 0 && it.end >= it.start) }
            }
            .sortedBy { it.start ?: Long.MAX_VALUE },
        runCatching { Provider.valueOf(o.optString("source", "LOCAL")) }
            .getOrDefault(Provider.LOCAL),
        o.optBoolean("instrumental"),
        o.optInt("providerRevision"),
    )
}
