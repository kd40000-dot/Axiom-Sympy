package com.vishaltelangre.nerdcalci.data.backup

import android.content.Context
import android.content.SharedPreferences
import com.vishaltelangre.nerdcalci.data.local.FakeCalculatorDao
import com.vishaltelangre.nerdcalci.data.local.entities.FileEntity
import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NotebookArchiveTest {
    private val source = FileEntity(
        id = 11, name = "Logistic Δ", syncId = "notebook-identity",
        createdAt = 123, lastModified = 456, isPinned = true, isLocked = true, tags = "ode,physics", isSymbolic = true
    )
    private val lines = listOf(
        LineEntity(id = 7, fileId = 11, sortOrder = 0, expression = "  f[x_] := x^2\n(* note # *)  ",
            result = "", version = 4),
        LineEntity(id = 8, fileId = 11, sortOrder = 1, expression = "#^2 &",
            result = "Function[Slot[1]^2]", resultLatex = "\\text{#}^{2}", resultDiagnostics = "diagnostic\nsecond", version = 9),
        LineEntity(id = 9, fileId = 11, sortOrder = 2, expression = "1", result = "1"),
        LineEntity(id = 10, fileId = 11, sortOrder = 3, expression = "", result = "")
    )
    private val entry = NotebookArchiveEntry(source, lines)
    private val prefs = mockk<SharedPreferences>(relaxed = true)
    private val context = mockk<Context>(relaxed = true)
    init {
        every { context.getSharedPreferences(any(), any()) } returns prefs
    }

    private fun zip(vararg content: String): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            content.forEachIndexed { index, text ->
                zip.putNextEntry(ZipEntry("notebooks/$index${NotebookArchive.EXTENSION}"))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
    }.toByteArray()

    private suspend fun restore(dao: FakeCalculatorDao, bytes: ByteArray, choice: ConflictResolution): RestoreResult =
        BackupManager.importFromZip(context, dao, { ByteArrayInputStream(bytes) }, { _, _, _ -> }, { _, _, _, _ -> choice })

    @Test fun exactRoundTrip() {
        val decoded = NotebookArchive.decode(NotebookArchive.encode(entry))
        assertEquals(source.copy(id = 0), decoded.file)
        assertTrue(decoded.file.isSymbolic)
        assertEquals(lines.map { it.copy(id = 0, fileId = 0) }, decoded.lines)
    }

    @Test fun exportAndRestorePreservesHistoricalResultsWithoutEvaluation() = runBlocking {
        val original = FakeCalculatorDao()
        original.addFile(source)
        lines.forEach(original::addLine)
        val out = ByteArrayOutputStream()
        assertEquals(1, BackupManager.writeBackupZip(context, original, out))
        val restored = FakeCalculatorDao()
        restore(restored, out.toByteArray(), ConflictResolution.KEEP_LOCAL_FILE)
        val file = restored.files.single()
        assertEquals(source.copy(id = file.id), file)
        assertTrue(file.isSymbolic)
        assertEquals(lines.map { it.copy(id = 0, fileId = file.id) },
            restored.getLinesForFileSync(file.id).map { it.copy(id = 0) })
    }

    @Test fun keepBothUsesNewIdentityAndPreservesOriginal() = runBlocking {
        val dao = FakeCalculatorDao()
        dao.addFile(source)
        lines.forEach(dao::addLine)
        restore(dao, zip(NotebookArchive.encode(entry)), ConflictResolution.KEEP_BOTH_FILES)
        assertEquals(2, dao.files.size)
        val copy = dao.files.single { it.id != source.id }
        assertNotEquals(source.syncId, copy.syncId)
        assertEquals("Logistic Δ (1)", copy.name)
        assertTrue(copy.isSymbolic)
        val copyCells = dao.getLinesForFileSync(copy.id)
        assertTrue(copyCells.map { it.cellKey }.toSet().intersect(lines.map { it.cellKey }.toSet()).isEmpty())
        assertEquals(lines.map { it.expression }, copyCells.map { it.expression })
        assertEquals(lines, dao.getLinesForFileSync(source.id))
    }

    @Test fun replaceSameIdentityKeepsNotebookRowAndRestoresResults() = runBlocking {
        val dao = FakeCalculatorDao()
        dao.addFile(source)
        dao.addLine(lines.first().copy(result = "old"))
        restore(dao, zip(NotebookArchive.encode(entry)), ConflictResolution.REPLACE_WITH_FILE_FROM_ZIP)
        assertEquals(source, dao.files.single())
        assertEquals(lines.map { it.copy(id = 0) }, dao.getLinesForFileSync(source.id).map { it.copy(id = 0) })
    }

    @Test fun corruptedLaterEntryDoesNotModifyDatabase() = runBlocking {
        val dao = FakeCalculatorDao()
        val damaged = JSONObject(NotebookArchive.encode(entry)).put("sha256", "0".repeat(64)).toString()
        try {
            restore(dao, zip(NotebookArchive.encode(entry), damaged), ConflictResolution.REPLACE_WITH_FILE_FROM_ZIP)
            fail("Expected checksum rejection")
        } catch (_: IllegalArgumentException) {
            assertTrue(dao.files.isEmpty())
        }
    }

    @Test fun unsupportedVersionRejected() {
        val changed = JSONObject(NotebookArchive.encode(entry)).put("version", 99).toString()
        try { NotebookArchive.decode(changed); fail("Expected version rejection") }
        catch (_: IllegalArgumentException) { }
    }

    @Test fun duplicateIdentityRejectedBeforeRestore() = runBlocking {
        val dao = FakeCalculatorDao()
        val other = entry.copy(file = source.copy(name = "Other"))
        try {
            restore(dao, zip(NotebookArchive.encode(entry), NotebookArchive.encode(other)), ConflictResolution.KEEP_BOTH_FILES)
            fail("Expected duplicate identity rejection")
        } catch (_: IllegalArgumentException) { assertTrue(dao.files.isEmpty()) }
    }

    @Test fun globalConflictKeepLocalOrReplaceMaintainsSingleton() = runBlocking {
        val dao = FakeCalculatorDao()
        val local = source.copy(isGlobal = true, isSymbolic = false)
        val incoming = entry.copy(file = local.copy(syncId = "other-global-identity"))
        dao.addFile(local)
        dao.addLine(lines.first().copy(result = "local"))
        val bytes = zip(NotebookArchive.encode(incoming))
        var prompted = false
        val keep = BackupManager.importFromZip(context, dao, { ByteArrayInputStream(bytes) },
            { _, _, _ -> }, { _, _, _, isGlobal ->
                prompted = true
                assertTrue(isGlobal)
                ConflictResolution.KEEP_LOCAL_FILE
            })
        assertTrue(prompted)
        assertEquals(1, keep.skippedCount)
        assertEquals("local", dao.getLinesForFileSync(local.id).single().result)
        val replaced = restore(dao, bytes, ConflictResolution.REPLACE_WITH_FILE_FROM_ZIP)
        assertEquals(1, replaced.overwrittenCount)
        assertEquals(1, dao.files.count { it.isGlobal })
        assertEquals(local.id, dao.files.single().id)
        assertEquals(incoming.file.syncId, dao.files.single().syncId)
    }

    @Test fun globalKeepBothRejectedWithoutChangingLocalNotebook() = runBlocking {
        val dao = FakeCalculatorDao()
        val global = source.copy(isGlobal = true, isSymbolic = false)
        dao.addFile(global)
        dao.addLine(lines.first())
        val incoming = entry.copy(file = global)
        try {
            restore(dao, zip(NotebookArchive.encode(incoming)), ConflictResolution.KEEP_BOTH_FILES)
            fail("Expected singleton rejection")
        } catch (_: IllegalArgumentException) {
            assertEquals(listOf(global), dao.files)
            assertEquals(listOf(lines.first()), dao.getLinesForFileSync(global.id))
        }
    }

    @Test fun versionOneArchiveAssignsFreshCellIdentities() {
        val envelope = JSONObject(NotebookArchive.encode(entry))
        val payload = JSONObject(envelope.getString("payload"))
        val cells = payload.getJSONArray("cells")
        for (i in 0 until cells.length()) cells.getJSONObject(i).remove("cellKey")
        val raw = payload.toString()
        val hash = java.security.MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        val legacy = envelope.put("version", 1).put("payload", raw).put("sha256", hash).toString()
        val restored = NotebookArchive.decode(legacy)
        assertEquals(lines.map { it.expression }, restored.lines.map { it.expression })
        assertEquals(lines.size, restored.lines.map { it.cellKey }.toSet().size)
        assertTrue(restored.lines.all { it.cellKey.matches(Regex("[0-9a-f]{32}")) })
    }

    @Test fun duplicateCellIdentityRejected() {
        try {
            NotebookArchive.encode(entry.copy(lines = listOf(lines[0], lines[1].copy(cellKey = lines[0].cellKey))))
            fail("Expected duplicate identity rejection")
        } catch (_: IllegalArgumentException) { }
    }
}
