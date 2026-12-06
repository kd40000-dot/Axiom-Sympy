package com.vishaltelangre.nerdcalci.data.local

import androidx.room.*
import com.vishaltelangre.nerdcalci.core.Constants
import com.vishaltelangre.nerdcalci.data.local.entities.FileEntity
import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import com.vishaltelangre.nerdcalci.data.local.entities.newCellKey
import com.vishaltelangre.nerdcalci.utils.FilenameUtils
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for calculator database operations.
 */
@Dao
abstract class CalculatorDao {

    /** A consistent database snapshot for all non-temporary notebooks. */
    @Transaction
    open suspend fun snapshotNotebooksForBackup(): List<Pair<FileEntity, List<LineEntity>>> =
        (getAllFilesSync() + listOfNotNull(getGlobalFile())).map { it to getLinesForFileSync(it.id) }

    /**
     * Replace one notebook atomically. Reject unexpected name/identity conflicts
     * instead of relying on INSERT OR REPLACE (which can cascade-delete cells).
     */
    @Transaction
    open suspend fun restoreArchivedNotebook(
        file: FileEntity, lines: List<LineEntity>, expected: FileEntity?
    ): Long {
        val byId = getFileBySyncId(file.syncId)
        val byName = getFileByName(file.name)
        val global = if (file.isGlobal) getGlobalFile() else null
        require(listOfNotNull(byId, byName, global).all { it.id == expected?.id }) {
            "Notebook identity or name changed during restore"
        }
        val id = if (expected == null) {
            insertFile(file.copy(id = 0))
        } else {
            require(getFileById(expected.id) == expected) { "Local notebook changed during restore" }
            internalUpdateFile(file.copy(id = expected.id))
            internalDeleteLinesForFile(expected.id)
            expected.id
        }
        if (lines.isNotEmpty()) {
            internalInsertLines(lines.mapIndexed { index, line -> line.copy(id = 0, fileId = id, sortOrder = index) })
        }
        return id
    }

    @Query("SELECT syncId FROM files WHERE isSymbolic = 1 AND isGlobal = 0")
    abstract fun observeSymbolicNotebookKeys(): Flow<List<String>>

    /** Change engine and its cell outputs atomically, retaining local cell IDs. */
    @Transaction
    open suspend fun changeNotebookEngine(file: FileEntity, symbolic: Boolean, lines: List<LineEntity>) {
        require(!file.isGlobal && !file.isLocked)
        require(getFileById(file.id) == file) { "Notebook changed during engine switch" }
        internalUpdateFile(file.copy(isSymbolic = symbolic, lastModified = System.currentTimeMillis()))
        internalUpdateLines(lines)
    }

    // Returns files with pinned files first, then sorted by most recently modified.
    // Excludes temporary and global files.
    @Query("SELECT * FROM files WHERE isTemporary = 0 AND isGlobal = 0 ORDER BY isPinned DESC, lastModified DESC")
    abstract fun getAllFiles(): Flow<List<FileEntity>>

    @Query("SELECT * FROM files WHERE isTemporary = 1 LIMIT 1")
    abstract suspend fun getTemporaryFile(): FileEntity?

    @Query("SELECT * FROM files WHERE isTemporary = 0 AND isGlobal = 0 ORDER BY isPinned DESC, lastModified DESC")
    abstract suspend fun getAllFilesSync(): List<FileEntity>

    @Query("SELECT * FROM files WHERE isGlobal = 1 LIMIT 1")
    abstract suspend fun getGlobalFile(): FileEntity?

    @Transaction
    open suspend fun ensureGlobalFileExists(createdAt: Long = System.currentTimeMillis()): Long {
        val existing = getGlobalFile()
        if (existing != null) return existing.id
        val fileId = insertFile(
            FileEntity(
                name = Constants.GLOBAL_FILE_DISPLAY_NAME,
                lastModified = createdAt,
                createdAt = createdAt,
                isGlobal = true
            )
        )
        internalInsertLine(LineEntity(fileId = fileId, sortOrder = 0, expression = "", result = ""))
        return fileId
    }

    @Query("SELECT name FROM files WHERE isTemporary = 0 AND name LIKE 'Untitled %'")
    abstract suspend fun getUntitledFileNames(): List<String>

    @Query("SELECT * FROM files WHERE id = :fileId")
    abstract suspend fun getFileById(fileId: Long): FileEntity?

    @Query("SELECT * FROM files WHERE name = :name AND isTemporary = 0")
    abstract suspend fun getFileByName(name: String): FileEntity?

    @Query("SELECT * FROM files WHERE syncId = :syncId")
    abstract suspend fun getFileBySyncId(syncId: String): FileEntity?

    @Query("SELECT COUNT(*) FROM files WHERE isPinned = 1")
    abstract suspend fun getPinnedFilesCount(): Int

    @Query("SELECT EXISTS(SELECT 1 FROM files WHERE name = :name AND isTemporary = 0)")
    abstract suspend fun doesFileExist(name: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM files WHERE name = :name AND isTemporary = 0 AND id != :excludeId)")
    abstract suspend fun doesFileExist(name: String, excludeId: Long): Boolean

    // Returns lines ordered by sortOrder (determines display order in UI)
    @Query("SELECT * FROM lines WHERE fileId = :fileId ORDER BY sortOrder ASC, id ASC")
    abstract fun getLinesForFile(fileId: Long): Flow<List<LineEntity>>

    // Synchronous version for operations that need immediate results
    @Query("SELECT * FROM lines WHERE fileId = :fileId ORDER BY sortOrder ASC, id ASC")
    abstract suspend fun getLinesForFileSync(fileId: Long): List<LineEntity>

    @Query("SELECT * FROM lines WHERE id = :lineId")
    abstract suspend fun getLineById(lineId: Long): LineEntity?

    @Query("SELECT COUNT(*) FROM lines WHERE fileId = :fileId")
    abstract suspend fun getLineCountForFile(fileId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertFile(file: FileEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract suspend fun internalInsertLines(lines: List<LineEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract suspend fun internalInsertLine(line: LineEntity): Long

    @Update
    protected abstract suspend fun internalUpdateLine(line: LineEntity)

    @Update
    protected abstract suspend fun internalUpdateLines(lines: List<LineEntity>)

    @Delete
    protected abstract suspend fun internalDeleteLine(line: LineEntity)

    @Update
    protected abstract suspend fun internalUpdateFile(file: FileEntity)

    @Update
    protected abstract suspend fun internalUpdateFiles(files: List<FileEntity>)

    @Delete
    abstract suspend fun deleteFile(file: FileEntity)

    @Query("UPDATE files SET lastModified = :timestamp WHERE id = :fileId")
    protected abstract suspend fun updateFileTimestamp(fileId: Long, timestamp: Long)

    @Transaction
    open suspend fun renameFile(fileId: Long, name: String) {
        internalRenameFile(fileId, name)
        touchFile(fileId)
    }

    @Transaction
    open suspend fun renameFileFromSync(fileId: Long, name: String) {
        internalRenameFile(fileId, name)
    }

    @Query("UPDATE files SET name = :name WHERE id = :fileId")
    protected abstract suspend fun internalRenameFile(fileId: Long, name: String)
    
    @Query("UPDATE files SET isLocked = :isLocked WHERE id = :fileId")
    abstract suspend fun setFileLock(fileId: Long, isLocked: Boolean)

    @Transaction
    open suspend fun toggleLockFile(fileId: Long) {
        val file = getFileById(fileId) ?: return
        setFileLock(fileId, !file.isLocked)
        touchFile(fileId)
    }

    open suspend fun touchFile(fileId: Long, timestamp: Long = System.currentTimeMillis()) {
        updateFileTimestamp(fileId, timestamp)
    }

    @Transaction
    open suspend fun insertLine(line: LineEntity): Long {
        val id = internalInsertLine(line)
        touchFile(line.fileId)
        return id
    }

    @Transaction
    open suspend fun insertLinesWithoutTouch(lines: List<LineEntity>) {
        internalInsertLines(lines)
    }

    @Transaction
    open suspend fun updateLine(line: LineEntity) {
        internalUpdateLine(line)
        touchFile(line.fileId)
    }

    @Transaction
    open suspend fun updateLines(fileId: Long, lines: List<LineEntity>, updateTimestamp: Boolean = true) {
        if (lines.isEmpty()) return
        internalUpdateLines(lines)
        if (updateTimestamp) {
            touchFile(fileId)
        }
    }

    @Transaction
    open suspend fun deleteLine(line: LineEntity) {
        internalDeleteLine(line)
        touchFile(line.fileId)
    }

    @Transaction
    open suspend fun updateFile(file: FileEntity) {
        internalUpdateFile(file.copy(lastModified = System.currentTimeMillis()))
    }

    @Transaction
    open suspend fun updateFileFromSync(file: FileEntity) {
        internalUpdateFile(file)
    }

    @Transaction
    open suspend fun updateFilesFromSync(files: List<FileEntity>) {
        if (files.isEmpty()) return
        internalUpdateFiles(files)
    }

    @Transaction
    open suspend fun duplicateFile(fileId: Long, newName: String, newSyncId: String, lastModified: Long? = null): Long {
        val originalFile = getFileById(fileId) ?: throw Exception("Original file not found")
        val now = System.currentTimeMillis()
        val newFile = originalFile.copy(
            id = 0L,
            name = newName,
            createdAt = now,
            isPinned = false,
            isLocked = false,
            syncId = newSyncId,
            lastModified = lastModified ?: now,
            isGlobal = false
        )
        val newFileId = insertFile(newFile)
        val originalLines = getLinesForFileSync(fileId)
        val newLines = originalLines.map { it.copy(id = 0L, fileId = newFileId, cellKey = newCellKey()) }
        internalInsertLines(newLines)
        return newFileId
    }

    @Query("UPDATE files SET syncId = :newSyncId WHERE id = :fileId")
    abstract suspend fun updateSyncId(fileId: Long, newSyncId: String)

    /** Updates the tags column for a single file. */
    @Query("UPDATE files SET tags = :tags WHERE id = :fileId")
    abstract suspend fun updateFileTags(fileId: Long, tags: String)

    /**
     * Returns all non-empty tags strings from user files.
     * Excludes temporary and global files.
     * Parsing into a distinct tag list is handled in the ViewModel.
     */
    @Query("SELECT tags FROM files WHERE isTemporary = 0 AND isGlobal = 0 AND tags != ''")
    abstract fun getAllNonEmptyTagStrings(): Flow<List<String>>

    @Transaction
    open suspend fun createNewFile(baseName: String, createdAt: Long, symbolic: Boolean = false): Long {
        val uniqueName = FilenameUtils.generateUniqueFileName(baseName) { name ->
            doesFileExist(name)
        }
        val fileId = insertFile(FileEntity(name = uniqueName, lastModified = createdAt, createdAt = createdAt, isSymbolic = symbolic))
        // Insert a default empty line
        internalInsertLine(LineEntity(fileId = fileId, sortOrder = 0, expression = "", result = ""))
        return fileId
    }

    @Transaction
    open suspend fun createJournalFileIfAbsent(name: String, createdAt: Long): Long {
        val existingFile = getFileByName(name)
        if (existingFile != null) {
            return existingFile.id
        }
        val fileId = insertFile(FileEntity(name = name, lastModified = createdAt, createdAt = createdAt))
        // Insert a default empty line
        internalInsertLine(LineEntity(fileId = fileId, sortOrder = 0, expression = "", result = ""))
        return fileId
    }

    @Transaction
    open suspend fun createTemporaryFileWithInitialLine(createdAt: Long = System.currentTimeMillis()): Long {
        val uniqueName = "NerdCalci-Scratchpad-${createdAt}"
        val fileId = insertFile(
            FileEntity(
                name = uniqueName,
                lastModified = createdAt,
                createdAt = createdAt,
                isTemporary = true
            )
        )
        internalInsertLine(LineEntity(fileId = fileId, sortOrder = 0, expression = "", result = ""))
        return fileId
    }

    @Transaction
    open suspend fun duplicateFile(sourceFileId: Long, createdAt: Long): Long? {
        val sourceFile = getFileById(sourceFileId) ?: return null
        val sourceLines = getLinesForFileSync(sourceFileId)

        val baseName = if (sourceFile.isTemporary) {
            "Copy of Scratchpad"
        } else {
            "Copy of ${sourceFile.name}"
        }
        val uniqueName = FilenameUtils.generateUniqueFileName(baseName.take(Constants.MAX_FILE_NAME_LENGTH)) { name ->
            doesFileExist(name)
        }

        val newFileId = insertFile(
            FileEntity(
                name = uniqueName,
                lastModified = createdAt,
                createdAt = createdAt,
                isPinned = false,
                isLocked = false,
                tags = sourceFile.tags,
                isSymbolic = sourceFile.isSymbolic && !sourceFile.isGlobal
            )
        )

        val newLines = sourceLines.map { it.copy(id = 0, fileId = newFileId, cellKey = newCellKey()) }
        internalInsertLines(newLines)

        return newFileId
    }

    @Transaction
    open suspend fun clearAllLines(fileId: Long) {
        internalDeleteLinesForFile(fileId)
        // Create one empty line to start fresh
        internalInsertLine(LineEntity(fileId = fileId, sortOrder = 0, expression = "", result = ""))
        touchFile(fileId)
    }

    /**
     * Atomically replaces all lines in a file with the given list of lines.
     * Reuses surviving local rows and preserves portable cell identities.
     */
    @Transaction
    open suspend fun restoreLines(fileId: Long, lines: List<LineEntity>, updateTimestamp: Boolean = true) {
        // Preserve row IDs for cells that still exist, as well as portable identities
        // for deleted cells reintroduced by undo/redo. Never replace another notebook's row.
        val current = getLinesForFileSync(fileId)
        require(lines.map { it.cellKey }.toSet().size == lines.size) { "Duplicate cell identity" }
        val wanted = lines.map { it.cellKey }.toSet()
        current.filter { it.cellKey !in wanted }.forEach { internalDeleteLine(it) }
        val byKey = current.associateBy { it.cellKey }
        val normalized = lines.mapIndexed { index, line ->
            line.copy(id = byKey[line.cellKey]?.id ?: 0, fileId = fileId, sortOrder = index)
        }
        if (normalized.isNotEmpty()) {
            val existing = normalized.filter { it.id != 0L }
            val inserted = normalized.filter { it.id == 0L }
            if (existing.isNotEmpty()) internalUpdateLines(existing)
            if (inserted.isNotEmpty()) internalInsertLines(inserted)
        } else {
            // Ensure at least one empty line if the list was empty
            internalInsertLine(LineEntity(fileId = fileId, sortOrder = 0, expression = "", result = ""))
        }
        if (updateTimestamp) {
            touchFile(fileId)
        }
    }

    @Query("DELETE FROM lines WHERE fileId = :fileId")
    protected abstract suspend fun internalDeleteLinesForFile(fileId: Long)

    /**
     * Atomically shifts existing lines and inserts a new line.
     * Then re-normalizes all sortOrder values to 0, 1, 2... to ensure consistency.
     */
    @Transaction
    open suspend fun moveAndInsertLine(fileId: Long, afterLineId: Long?, newLine: LineEntity): Long {
        val currentLines = getLinesForFileSync(fileId).toMutableList()

        // Use the ID of the line the user is on to find exactly where to insert.
        // If we don't have an ID (null), we're at the very top.
        val insertIndex = if (afterLineId == null) {
            0
        } else {
            val idx = currentLines.indexOfFirst { it.id == afterLineId }
            // If we found the line, we go just below it (idx + 1).
            // If not found, we fallback to the very end.
            if (idx == -1) currentLines.size else idx + 1
        }

        // "Slip" the new line into our list at that specific spot.
        currentLines.add(insertIndex, newLine)

        // Since we've inserted a line, all lines below it need their sortOrder updated.
        // We re-assign them 0, 1, 2, 3... so they are sequential and clean.
        val normalizedLines = currentLines.mapIndexed { index, line ->
            line.copy(sortOrder = index)
        }

        // Save everything back to the database in one go.
        // We separate existing lines (which just need a number update) from the brand new line.
        val existingToUpdate = normalizedLines.filter { it.id != 0L }
        val lineToInsert = normalizedLines.first { it.id == 0L }

        if (existingToUpdate.isNotEmpty()) internalUpdateLines(existingToUpdate)

        val newId = internalInsertLine(lineToInsert)

        touchFile(fileId)

        return newId
    }

    /**
     * Atomically deletes a line and re-normalizes all remaining sortOrder values.
     */
    @Transaction
    open suspend fun deleteAndNormalize(line: LineEntity) {
        internalDeleteLine(line)

        val remainingLines = getLinesForFileSync(line.fileId)
        val normalizedLines = remainingLines.mapIndexed { index, l ->
            l.copy(sortOrder = index)
        }
        if (normalizedLines.isNotEmpty()) {
            internalUpdateLines(normalizedLines)
        }

        touchFile(line.fileId)
    }
    @Transaction
    open suspend fun togglePinFileIfAllowed(fileId: Long, maxPinned: Int): Boolean {
        val file = getFileById(fileId) ?: return true // no-op
        if (!file.isPinned) {
            val pinnedCount = getPinnedFilesCount()
            if (pinnedCount >= maxPinned) {
                return false
            }
        }
        updateFile(file.copy(isPinned = !file.isPinned))
        return true
    }

    @Transaction
    open suspend fun deleteLinesAndNormalize(fileId: Long, lines: List<LineEntity>) {
        val lineIdsToDelete = lines.map { it.id }.toSet()
        val existingLines = getLinesForFileSync(fileId)
        val targetLines = existingLines.filter { it.id in lineIdsToDelete }
        
        targetLines.forEach { internalDeleteLine(it) }
        
        val remainingLines = getLinesForFileSync(fileId)
        val normalizedLines = remainingLines.mapIndexed { index, l ->
            l.copy(sortOrder = index)
        }
        if (normalizedLines.isNotEmpty()) {
            internalUpdateLines(normalizedLines)
        } else {
            // Ensure at least one empty line if all were deleted
            internalInsertLine(LineEntity(fileId = fileId, sortOrder = 0, expression = "", result = ""))
        }
        touchFile(fileId)
    }
}
