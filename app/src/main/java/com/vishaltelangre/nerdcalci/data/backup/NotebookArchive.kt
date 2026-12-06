package com.vishaltelangre.nerdcalci.data.backup

import com.vishaltelangre.nerdcalci.data.local.entities.FileEntity
import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import com.vishaltelangre.nerdcalci.data.local.entities.newCellKey
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Lossless, inert notebook snapshots. No numeric or symbolic evaluator is used.
 * Database row IDs are local implementation details and are not serialized.
 * Hash detects accidental corruption, not authenticity.
 */
data class NotebookArchiveEntry(
    val file: FileEntity,
    val lines: List<LineEntity>
)

object NotebookArchive {
    const val EXTENSION = ".axiom.json"
    private const val FORMAT = "axiom-notebook"
    private const val VERSION = 2
    private val cellKeyPattern = Regex("[0-9a-f]{32}")
    private const val MAX_ENTRY_BYTES = 16 * 1024 * 1024
    internal const val MAX_ARCHIVE_BYTES = 128L * 1024 * 1024
    internal const val MAX_ENTRIES = 4096
    private const val MAX_CELLS = 100000

    private fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun encode(entry: NotebookArchiveEntry): String {
        val f = entry.file
        require(f.syncId.isNotBlank() && f.name.isNotBlank() && !f.isTemporary)
        require(!f.isGlobal || !f.isSymbolic)
        require(entry.lines.size <= MAX_CELLS)
        require(entry.lines.all { cellKeyPattern.matches(it.cellKey) }) { "Invalid cell identity" }
        require(entry.lines.map { it.cellKey }.toSet().size == entry.lines.size) { "Duplicate cell identity" }
        val cells = JSONArray()
        entry.lines.forEach { line ->
            cells.put(JSONObject().apply {
                put("cellKey", line.cellKey)
                put("expression", line.expression)
                put("result", line.result)
                put("latex", line.resultLatex ?: JSONObject.NULL)
                put("diagnostics", line.resultDiagnostics ?: JSONObject.NULL)
                put("revision", line.version)
            })
        }
        val payload = JSONObject().apply {
            put("syncId", f.syncId)
            put("name", f.name)
            put("createdAt", f.createdAt)
            put("lastModified", f.lastModified)
            put("pinned", f.isPinned)
            put("locked", f.isLocked)
            put("global", f.isGlobal)
            put("tags", f.tags)
            put("engine", if (f.isSymbolic) "symbolic" else "numeric")
            put("cells", cells)
        }.toString()
        return JSONObject().apply {
            put("format", FORMAT)
            put("version", VERSION)
            put("sha256", hash(payload))
            put("payload", payload)
        }.toString().also {
            require(it.toByteArray(Charsets.UTF_8).size <= MAX_ENTRY_BYTES) {
                "Notebook exceeds archive size limit"
            }
        }
    }

    private fun JSONObject.requiredString(key: String): String =
        (get(key) as? String) ?: error("Invalid notebook field: $key")

    private fun JSONObject.nullableString(key: String): String? =
        if (has(key) && isNull(key)) null else requiredString(key)

    fun decode(text: String): NotebookArchiveEntry {
        val envelope = JSONObject(text)
        val version = envelope.getInt("version")
        require(envelope.requiredString("format") == FORMAT && version in 1..VERSION) {
            "Unsupported Axiom notebook archive format or version"
        }
        val raw = envelope.requiredString("payload")
        require(hash(raw) == envelope.requiredString("sha256")) { "Notebook archive checksum mismatch" }
        val payload = JSONObject(raw)
        val symbolic = when (payload.requiredString("engine")) {
            "symbolic" -> true
            "numeric" -> false
            else -> error("Unsupported notebook engine")
        }
        val file = FileEntity(
            name = payload.requiredString("name"),
            syncId = payload.requiredString("syncId"),
            createdAt = payload.getLong("createdAt"),
            lastModified = payload.getLong("lastModified"),
            isPinned = payload.getBoolean("pinned"),
            isLocked = payload.getBoolean("locked"),
            isGlobal = payload.getBoolean("global"),
            tags = payload.requiredString("tags"),
            isSymbolic = symbolic
        )
        require(file.name.isNotBlank() && file.syncId.isNotBlank() && (!file.isGlobal || !symbolic))
        val cells = payload.getJSONArray("cells")
        require(cells.length() <= MAX_CELLS) { "Too many notebook cells" }
        val lines = List(cells.length()) { index ->
            val cell = cells.getJSONObject(index)
            LineEntity(
                fileId = 0, sortOrder = index,
                expression = cell.requiredString("expression"),
                result = cell.requiredString("result"),
                resultLatex = cell.nullableString("latex"),
                resultDiagnostics = cell.nullableString("diagnostics"),
                version = cell.getLong("revision").also { require(it >= 0) },
                cellKey = if (version == 1) newCellKey() else cell.requiredString("cellKey").also {
                    require(cellKeyPattern.matches(it)) { "Invalid cell identity" }
                }
            )
        }
        require(lines.map { it.cellKey }.toSet().size == lines.size) { "Duplicate cell identity" }
        return NotebookArchiveEntry(file, lines)
    }

    /**
     * Read and validate every native entry before any database mutation. Return null
     * only for a legacy archive; mixed native/legacy content is rejected.
     * Bounds apply to uncompressed bytes, including ignored entries.
     */
    fun readNativeArchive(stream: InputStream, legacyExtension: String): List<NotebookArchiveEntry>? {
        val entries = mutableListOf<NotebookArchiveEntry>()
        var legacy = false
        var total = 0L
        var count = 0
        ZipInputStream(stream).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++count <= MAX_ENTRIES) { "Too many archive entries" }
                val native = !entry.isDirectory && entry.name.endsWith(EXTENSION)
                if (!entry.isDirectory && entry.name.endsWith(legacyExtension)) legacy = true
                val output = if (native) ByteArrayOutputStream() else null
                val buffer = ByteArray(8192)
                var size = 0
                while (true) {
                    val n = zip.read(buffer)
                    if (n < 0) break
                    size += n
                    total += n
                    require(size <= MAX_ENTRY_BYTES && total <= MAX_ARCHIVE_BYTES) { "Archive size limit exceeded" }
                    output?.write(buffer, 0, n)
                }
                if (output != null) entries.add(decode(output.toString("UTF-8")))
                zip.closeEntry()
            }
        }
        if (entries.isEmpty()) return null
        require(!legacy) { "Mixed legacy and native notebook archives are not supported" }
        require(entries.map { it.file.syncId }.toSet().size == entries.size) { "Duplicate notebook identity in archive" }
        require(entries.count { it.file.isGlobal } <= 1) { "Multiple global notebooks in archive" }
        require(entries.map { it.file.name }.toSet().size == entries.size) { "Duplicate notebook name in archive" }
        val seen = HashSet<String>()
        require(entries.all { notebook -> notebook.lines.all { seen.add(it.cellKey) } }) { "Duplicate cell identity across notebooks" }
        return entries
    }
}
