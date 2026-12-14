package com.example.lyricsflow

import com.example.lyricsflow.core.*
import com.example.lyricsflow.data.*
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test

class BackupCodecTest {
    @Test fun upgradeSeparatesMotionAndCountersFollowReplacementClearAndRollback() {
        val app = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val name = "cache-test-${java.util.UUID.randomUUID()}.db"
        val oldPlan = """{"format":"lyricsflow.song-motion","version":2}"""
        try {
            app.openOrCreateDatabase(name, 0, null).use { db ->
                db.execSQL("CREATE TABLE entries(kind TEXT NOT NULL,id TEXT NOT NULL,body TEXT NOT NULL,updated INTEGER NOT NULL,PRIMARY KEY(kind,id))")
                db.execSQL("INSERT INTO entries VALUES('cache','plan',?,1)", arrayOf(oldPlan))
                db.execSQL("INSERT INTO entries VALUES('cache','http','abc',1)")
                db.execSQL("INSERT INTO entries VALUES('saved','song','keep me',1)")
                db.version = 1
            }
            Store(app, name).use { store ->
                assertEquals(3L, store.cacheBytes("cache"))
                assertEquals(oldPlan.toByteArray().size.toLong(), store.cacheBytes("motion"))
                store.put("cache", "http", "歌词")
                assertEquals(6L, store.cacheBytes("cache"))
                var attempts = 0
                assertThrows(kotlinx.coroutines.CancellationException::class.java) {
                    store.restore(listOf(Triple("cache", "http", "rollback"))) { ++attempts == 1 }
                }
                assertEquals(6L, store.cacheBytes("cache"))
                store.clearCache()
                assertEquals(0L, store.cacheBytes("cache"))
                assertEquals(oldPlan, store.get("motion", "plan"))
                store.clearCache("motion")
                assertEquals(0L, store.cacheBytes("motion"))
                assertEquals("keep me", store.get("saved", "song"))
            }
        } finally { app.deleteDatabase(name) }
    }

    @Test fun autoMatchesCanRoundTripPastThreeThousandRowsWithoutDroppingAnnotations() {
        val app = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            .targetContext.applicationContext as LyricsFlowApp
        val name = "backup-test-${java.util.UUID.randomUUID()}.db"
        val graph = AppGraph(app, monitorPlayback = false, store = Store(app, name))
        try {
            val lyrics = lyricsJson(Lyrics(listOf(Line(0, 1000, "光", "光芒", "hikari")), Provider.QQ)).toString()
            val rows = (1..1001).flatMap { i ->
                val t = Track("Auto $i")
                val record = t.copy(provider = Provider.QQ, sourceId = i.toString())
                listOf(
                    Triple("lyrics", "${t.key}:QQ", lyrics),
                    Triple("binding", "${t.key}:QQ", trackJson(record).toString()),
                    Triple("selection", t.key, SongSelection(t, Provider.QQ, record, "auto").json().toString()),
                )
            }
            graph.store.restore(rows)
            val files = Transfer.backupFiles(graph, false)
            assertEquals(rows.toSet(), SnapshotFiles.validate(files).first.toSet())
            val restored = Transfer.validateBackup(SnapshotFiles.zip(files))
            graph.store.remove("lyrics", rows.first().second)
            graph.store.restore(restored.first)
            assertEquals(lyrics, graph.store.get("lyrics", rows.first().second))
            assertEquals(1001, graph.store.all("selection").size)
            val legacy = files + ("manifest.json" to this.files().getValue("manifest.json"))
            assertThrows(IllegalArgumentException::class.java) { SnapshotFiles.validate(legacy) }
        } finally {
            graph.scope.cancel()
            graph.store.close()
            app.deleteDatabase(name)
        }
    }

    private fun files() = linkedMapOf(
        "manifest.json" to """{"format":"lyricsflow.backup","schemaVersion":"1.0"}""".toByteArray(),
        "data.json" to "[]".toByteArray(),
        "settings.json" to """{"fontSize":30,"translationSize":19,"romanizationSize":14}""".toByteArray(),
    )

    private fun archive(files: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            files.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test fun uncompressedExportAndArchivePreserveRecordsAndSettings() {
        val f = ChoiceFixture()
        val id = "backup-codec-equivalence"
        val line = Line(0, 2000, "光", "光芒", "hikari", alignment = listOf(LyricAlignment("光", "hikari", "光芒")))
        f.graph.store.put("lyrics", id, lyricsJson(Lyrics(listOf(line), Provider.LOCAL)).toString())
        try {
            val direct = SnapshotFiles.validate(Transfer.backupFiles(f.graph, false))
            val zipped = Transfer.validateBackup(Transfer.backup(f.graph, false))
            assertEquals(direct.first, zipped.first)
            assertEquals(direct.second.toString(), zipped.second.toString())
            assertTrue(direct.first.any { it.second == id && it.third.contains("hikari") })
        } finally {
            f.graph.store.remove("lyrics", id)
            f.clean()
        }
    }

    @Test fun directValidationRejectsTheSameMalformedContentAsArchiveImport() {
        val bad = listOf(
            files().apply { this["manifest.json"] = """{"format":"other","schemaVersion":"1.0"}""".toByteArray() },
            files().apply { this["data.json"] = """[{"kind":"credentials","id":"x","body":"{}"}]""".toByteArray() },
            files().apply { this["settings.json"] = """{"overlayColor":"not-a-color"}""".toByteArray() },
            files().apply { this["settings.json"] = """{"trackPreferences":{"delay:x":10001}}""".toByteArray() },
        )
        bad.forEach {
            assertThrows(Exception::class.java) { SnapshotFiles.validate(it) }
            assertThrows(Exception::class.java) { Transfer.validateBackup(archive(it)) }
        }
        val old = files().apply { remove("settings.json") }
        assertEquals(0, Transfer.validateBackup(archive(old)).second.length())
        assertThrows(Exception::class.java) { SnapshotFiles.validate(old) }
    }

    @Test fun singleInflationStillRejectsDuplicateAndUnsafeEntries() {
        val unsafe = archive(files() + ("../data.json" to "[]".toByteArray()))
        assertThrows(Exception::class.java) { SnapshotFiles.unzip(unsafe) }
        // ZipOutputStream itself rejects duplicate names. Rename an equal-length entry in both headers.
        val duplicate = archive(files() + ("data.jsoX" to "[]".toByteArray()))
        val from = "data.jsoX".toByteArray()
        val to = "data.json".toByteArray()
        for (i in 0..duplicate.size - from.size) {
            if (from.indices.all { duplicate[i + it] == from[it] }) to.copyInto(duplicate, i)
        }
        assertThrows(Exception::class.java) { SnapshotFiles.unzip(duplicate) }
    }

    @Test fun cumulativeExpandedSizeIsBoundedBeforeParsing() {
        val oversized = linkedMapOf(
            "manifest.json" to ByteArray(10_000_000) { 32 },
            "data.json" to ByteArray(10_000_001) { 32 },
        )
        val zipped = archive(oversized)
        assertTrue(zipped.size < 100_000) // Compressed-size checks alone cannot stop this archive.
        assertThrows(IllegalArgumentException::class.java) { SnapshotFiles.readArchive(zipped) }
        assertThrows(IllegalArgumentException::class.java) { Transfer.validateBackupFiles(oversized) }
    }

    @Test fun uploadRevalidatesMutableInputEvenAfterAnEarlierSuccessfulParse() = runBlocking {
        val server = MemoryGitHub().apply { remote = files() }
        val api = GitHubApi(server)
        val repo = GitHubRepo("lyricsflow-sync", "main", 73)
        assertNull(api.snapshot("fake", "qa-user", repo).validated)
        val remote = api.snapshot("fake", "qa-user", repo, retainValidation = true)
        assertNotNull(remote.validated)
        assertSame(remote.validated, remote.validated)
        val changed = files()
        SnapshotFiles.validate(changed)
        changed["data.json"] = "invalid".toByteArray()
        try {
            api.upload("fake", "qa-user", remote, changed, remote.head)
            fail("modified upload bypassed validation")
        } catch (_: Exception) {}
        assertEquals(0, server.patchCount)
        assertTrue(server.postedPaths.isEmpty())
    }
}
