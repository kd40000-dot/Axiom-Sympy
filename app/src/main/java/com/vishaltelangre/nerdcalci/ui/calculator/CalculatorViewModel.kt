package com.vishaltelangre.nerdcalci.ui.calculator

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.util.Log
import com.vishaltelangre.nerdcalci.core.Constants
import com.vishaltelangre.nerdcalci.utils.RegionUtils
import com.vishaltelangre.nerdcalci.core.MathEngine
import com.vishaltelangre.nerdcalci.core.FileContextLoader
import com.vishaltelangre.nerdcalci.core.MathContext
import com.vishaltelangre.nerdcalci.core.EvalException
import com.vishaltelangre.nerdcalci.core.DateKeywords
import com.vishaltelangre.nerdcalci.data.backup.AutoBackupScheduler
import com.vishaltelangre.nerdcalci.data.backup.BackupFileInfo
import com.vishaltelangre.nerdcalci.data.backup.BackupFrequency
import com.vishaltelangre.nerdcalci.data.backup.BackupLocationMode
import com.vishaltelangre.nerdcalci.data.backup.BackupManager
import com.vishaltelangre.nerdcalci.data.backup.ConflictResolution
import com.vishaltelangre.nerdcalci.data.backup.RestoreResult
import com.vishaltelangre.nerdcalci.data.local.CalculatorDao
import com.vishaltelangre.nerdcalci.data.local.entities.FileEntity
import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import com.vishaltelangre.nerdcalci.data.local.entities.FileSortCriteria
import com.vishaltelangre.nerdcalci.data.local.entities.FileSortOption
import com.vishaltelangre.nerdcalci.data.local.entities.FileSortDirection
import com.vishaltelangre.nerdcalci.data.local.entities.tagList
import com.vishaltelangre.nerdcalci.data.local.entities.toTagString

import com.vishaltelangre.nerdcalci.utils.Suggestion
import com.vishaltelangre.nerdcalci.utils.SuggestionType
import kotlin.comparisons.compareBy
import kotlin.comparisons.thenBy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import com.vishaltelangre.nerdcalci.utils.FileUtils
import java.util.*
import java.util.concurrent.atomic.AtomicBoolean
import com.vishaltelangre.nerdcalci.data.sync.SyncManager
import com.vishaltelangre.nerdcalci.core.LaunchMode
import java.text.SimpleDateFormat

sealed class HomeUiEvent {
    data class ShowMessage(val message: String) : HomeUiEvent()
}

private const val TAG = "CalculatorViewModel"

data class FileSnapshot(
    val lines: List<LineEntity>
)

data class RestoreProgressState(
    val isProcessing: Boolean = false,
    val current: Int = 0,
    val total: Int = 0,
    val currentFile: String = "",
    val conflictFile: String? = null,
    val conflictIsGlobal: Boolean = false,
    val localConflictModified: Long = 0L,
    val zipConflictModified: Long = 0L,
    val applyToAll: ConflictResolution? = null,
    val completionMessage: String? = null,
    val overwrittenCount: Int = 0,
    val processedCount: Int = 0,
    val addedCount: Int = 0,
    val skippedCount: Int = 0,
    val isSuccess: Boolean = true
)

class CalculatorViewModel(
    private val dao: CalculatorDao,
    private val prefs: SharedPreferences? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {
    private val _launchMode = MutableStateFlow(
        LaunchMode.fromPrefValue(prefs?.getString(Constants.PREF_LAUNCH_MODE, null)).let { mode ->
            if (mode == LaunchMode.NOT_SET && prefs?.getBoolean(Constants.PREF_AUTO_OPEN_SCRATCHPAD, false) == true) {
                LaunchMode.SCRATCHPAD
            } else {
                mode
            }
        }
    )
    val launchMode: StateFlow<LaunchMode> = _launchMode

    private val _launchFileId = MutableStateFlow(
        prefs?.getLong(Constants.PREF_LAUNCH_FILE_ID, -1L)?.takeIf { it != -1L }
    )
    val launchFileId: StateFlow<Long?> = _launchFileId

    private val _autoOpenFileId = MutableStateFlow<Long?>(null)
    val autoOpenFileId: StateFlow<Long?> = _autoOpenFileId

    private val _isAutoOpenReady = MutableStateFlow(false)
    val isAutoOpenReady: StateFlow<Boolean> = _isAutoOpenReady

    private val _currentTheme = MutableStateFlow(
        prefs?.getString(PREF_THEME, DEFAULT_THEME) ?: DEFAULT_THEME
    )
    val currentTheme: StateFlow<String> = _currentTheme
 
    private val _colorPalette = MutableStateFlow(
        prefs?.getString(Constants.PREF_COLOR_PALETTE, DEFAULT_PALETTE) ?: DEFAULT_PALETTE
    )
    val colorPalette: StateFlow<String> = _colorPalette
 
    private val _scratchpadFileId = MutableStateFlow<Long?>(null)
    val scratchpadFileId: StateFlow<Long?> = _scratchpadFileId

    private val _isScratchpadReady = MutableStateFlow(false)
    val isScratchpadReady: StateFlow<Boolean> = _isScratchpadReady

    private val _globalFileId = MutableStateFlow<Long?>(null)
    val globalFileId: StateFlow<Long?> = _globalFileId

    private val _precision = MutableStateFlow(
        prefs?.getInt(Constants.SYNC_ENGINE_PRECISION, Constants.DEFAULT_PRECISION)
            ?.let { if (it == Constants.PRECISION_OFF) Constants.PRECISION_OFF else it.coerceIn(Constants.MIN_PRECISION, Constants.MAX_PRECISION) }
            ?: Constants.DEFAULT_PRECISION
    )
    val precision: StateFlow<Int> = _precision

    private val _autoBackupEnabled = MutableStateFlow(
        prefs?.getBoolean(BackupManager.PREF_AUTO_BACKUP_ENABLED, true) ?: true
    )
    val autoBackupEnabled: StateFlow<Boolean> = _autoBackupEnabled

    private val _syncEnabled = MutableStateFlow(
        prefs?.getBoolean(SyncManager.PREF_SYNC_ENABLED, false) ?: false
    )
    val syncEnabled: StateFlow<Boolean> = _syncEnabled

    private val _dateFormat = MutableStateFlow(
        prefs?.getString(Constants.PREF_DATE_FORMAT, Constants.DATE_FORMAT_AUTO) ?: Constants.DATE_FORMAT_AUTO
    )
    val dateFormat: StateFlow<String> = _dateFormat.asStateFlow()

    private val _syncFolderUri = MutableStateFlow(
        prefs?.getString(SyncManager.PREF_SYNC_FOLDER_URI, null)
    )
    val syncFolderUri: StateFlow<String?> = _syncFolderUri

    private val _currentFileId = MutableStateFlow<Long?>(null)
    val currentFileId: StateFlow<Long?> = _currentFileId.asStateFlow()

    private val _lastSyncAt = MutableStateFlow<Long?>(
        prefs?.getLong(SyncManager.PREF_LAST_SYNC_AT, 0L)?.takeIf { it > 0L }
    )
    val lastSyncAt: StateFlow<Long?> = _lastSyncAt

    private val _showPrecisionEllipsis = MutableStateFlow(
        prefs?.getBoolean(Constants.PREF_SHOW_PRECISION_ELLIPSIS, false) ?: false
    )
    val showPrecisionEllipsis: StateFlow<Boolean> = _showPrecisionEllipsis

    private val _editorFontSize = MutableStateFlow(
        (prefs?.getFloat(Constants.PREF_EDITOR_FONT_SIZE, Constants.DEFAULT_EDITOR_FONT_SIZE)
            ?: Constants.DEFAULT_EDITOR_FONT_SIZE).coerceIn(
            Constants.MIN_EDITOR_FONT_SIZE,
            Constants.MAX_EDITOR_FONT_SIZE
        )
    )
    val editorFontSize: StateFlow<Float> = _editorFontSize

    private val _showScratchpad = MutableStateFlow(
        prefs?.getBoolean(Constants.PREF_SHOW_SCRATCHPAD, true) ?: true
    )
    val showScratchpad: StateFlow<Boolean> = _showScratchpad

    // Mutex to ensure atomic recalculation cycles per fileId
    val symbolicNotebookKeys: Flow<Set<String>> = dao.observeSymbolicNotebookKeys().map { it.toSet() }
    private val symbolicSessions = com.vishaltelangre.nerdcalci.cas.SymbolicNotebookSessions()
    // Real evaluation numbers are ephemeral and tied to the live notebook session.
    // Bounded provenance for exact previously evaluated revisions, scoped to a retained live session.
    private val historicalEvaluationLabels = mutableMapOf<String, List<com.vishaltelangre.nerdcalci.cas.CellEvaluationLabel>>()
    private val _evaluationLabels = MutableStateFlow<Map<String, Map<String, com.vishaltelangre.nerdcalci.cas.CellEvaluationLabel>>>(emptyMap())
    val evaluationLabels = _evaluationLabels.asStateFlow()
    private val _runningSymbolicFile = MutableStateFlow<Long?>(null)
    val runningSymbolicFile: StateFlow<Long?> = _runningSymbolicFile.asStateFlow()
    private val _symbolicNotice = MutableStateFlow<String?>(null)
    val symbolicNotice: StateFlow<String?> = _symbolicNotice.asStateFlow()

    private fun isSymbolic(file: FileEntity?): Boolean =
        file != null && !file.isGlobal && file.isSymbolic

    private suspend fun isSymbolic(fileId: Long): Boolean = isSymbolic(dao.getFileById(fileId))

    fun setSymbolicMode(fileId: Long, enabled: Boolean) {
        viewModelScope.launch(ioDispatcher) {
            calculationMutex.withLock {
                val file = dao.getFileById(fileId) ?: return@withLock
                if (file.isGlobal || file.isLocked || isSymbolic(file) == enabled) return@withLock
                lastSymbolicEdit = null
                symbolicSessions.discard(file.syncId)
                historicalEvaluationLabels.remove(file.syncId)
                _evaluationLabels.value = _evaluationLabels.value - file.syncId
                val lines = dao.getLinesForFileSync(fileId)
                val cleared = lines.map { it.copy(result = "", resultLatex = null, resultDiagnostics = null) }
                val updated = if (enabled) cleared
                    else MathEngine.calculate(cleared, createFileContextLoader(fileId), 
                        rationalMode = _rationalMode.value, dateFormat = getResolvedDateFormat())
                dao.changeNotebookEngine(file, enabled, updated.map { it.copy(version = it.version + 1) })
            }
        }
    }

    // Interactive symbolic notebooks retain historical outputs and live kernel state.
    // Ordinary editing never executes Wolfram code.
    private suspend fun calculateNotebook(
        lines: List<LineEntity>, loader: FileContextLoader?, rationalMode: Boolean,
        dateFormat: String
    ): List<LineEntity> =
        if (lines.firstOrNull()?.let { isSymbolic(it.fileId) } == true)
            lines
        else MathEngine.calculate(lines, loader, rationalMode = rationalMode, dateFormat = dateFormat)

    private suspend fun calculateNotebookFrom(
        allLines: List<LineEntity>, changedIndex: Int, loader: FileContextLoader?,
        rationalMode: Boolean, dateFormat: String
    ): List<LineEntity> =
        if (allLines.firstOrNull()?.let { isSymbolic(it.fileId) } == true)
            emptyList()
        else MathEngine.calculateFrom(allLines, changedIndex, loader,
            rationalMode = rationalMode, dateFormat = dateFormat)

    fun runSymbolicNotebook(context: Context, fileId: Long, forceRestart: Boolean = false,
                            forceAll: Boolean = false, cellId: Long? = null) {
        require(cellId != null || forceAll || forceRestart) { "Select a cell or explicitly evaluate the notebook" }
        if (!_runningSymbolicFile.compareAndSet(null, fileId)) return
        _symbolicNotice.value = null
        viewModelScope.launch(ioDispatcher) {
            try {
                calculationMutex.withLock {
                    val file = dao.getFileById(fileId) ?: return@withLock
                    if (!isSymbolic(file) || file.isLocked) return@withLock
                    lastSymbolicEdit = null
                    val lines = dao.getLinesForFileSync(fileId)
                    val appContext = context.applicationContext
                    val notebook = symbolicSessions.get(file.syncId) {
                        val kernel = com.vishaltelangre.nerdcalci.cas.MathicsKernel(appContext)
                        kernel::evaluate
                    }
                    val retainedKeys = symbolicSessions.retainedKeys()
                    historicalEvaluationLabels.keys.retainAll(retainedKeys)
                    _evaluationLabels.value = _evaluationLabels.value.filterKeys { it in retainedKeys }
                    if (cellId != null && lines.none { it.id == cellId && it.expression.isNotBlank() }) return@withLock
                    val previousLabels = _evaluationLabels.value[file.syncId].orEmpty()
                    // Ordinary evaluation keeps the previously committed labels visible.
                    // Clearing the map here would temporarily collapse the notebook gutter.
                    if (forceRestart) {
                        historicalEvaluationLabels.remove(file.syncId)
                        _evaluationLabels.value = _evaluationLabels.value - file.syncId
                    }
                    try {
                        val results = notebook.run(lines, forceRestart, forceAll, cellId)
                        val committed = results.zip(lines).map { (result, old) ->
                            if (result.result == old.result && result.resultLatex == old.resultLatex &&
                                result.resultDiagnostics == old.resultDiagnostics) old else result.copy(version = result.version + 1)
                        }
                        val changed = committed.zip(lines).mapNotNull { (result, old) -> result.takeIf { it != old } }
                        if (changed.isNotEmpty()) dao.updateLines(fileId, changed, updateTimestamp = false)
                        _evaluationLabels.value = _evaluationLabels.value + (file.syncId to
                            com.vishaltelangre.nerdcalci.cas.NotebookEvaluationLabels.afterRun(
                                previousLabels, committed, notebook.lastEvaluations, cellId, forceRestart))
                        historicalEvaluationLabels[file.syncId] =
                            com.vishaltelangre.nerdcalci.cas.NotebookEvaluationLabels.recordHistory(
                                historicalEvaluationLabels[file.syncId].orEmpty(), committed, notebook.lastEvaluations)
                    } catch (failure: Throwable) {
                        // Never leave labels attached to an incomplete evaluation or commit.
                        historicalEvaluationLabels.remove(file.syncId)
                        _evaluationLabels.value = _evaluationLabels.value - file.syncId
                        throw failure
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Symbolic notebook evaluation failed", e)
                _symbolicNotice.value = e.message ?: "Mathics could not run the notebook"
            } finally {
                _runningSymbolicFile.value = null
            }
        }
    }

    fun dismissSymbolicNotice() { _symbolicNotice.value = null }

    private val calculationMutex = Mutex()

    private val _restoreProgress = MutableStateFlow(RestoreProgressState())
    val restoreProgress = _restoreProgress.asStateFlow()

    private var conflictDeferred: kotlinx.coroutines.CompletableDeferred<ConflictResolution>? = null

    init {
        viewModelScope.launch {
            try {
                // Perform migration if needed
                migrateLaunchSettings()

                // Initialize scratchpad (always needed for the "Open Scratchpad" button)
                ensureScratchpadExists()

                // Initialize global file
                ensureGlobalFileExists()

                // Resolve which file to auto-open based on current mode
                resolveAutoOpenFile()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Initialization failed", e)
                _isAutoOpenReady.value = true // Fallback to home screen
            }
        }
    }

    private fun migrateLaunchSettings() {
        val prefs = prefs ?: return
        // If the new launch mode isn't set but the old toggle was true, migrate to SCRATCHPAD
        if (!prefs.contains(Constants.PREF_LAUNCH_MODE) &&
            prefs.getBoolean(Constants.PREF_AUTO_OPEN_SCRATCHPAD, false)) {
            setLaunchMode(LaunchMode.SCRATCHPAD)
        }

        // TODO: Remove PREF_AUTO_OPEN_SCRATCHPAD in a future release
        if (prefs.contains(Constants.PREF_AUTO_OPEN_SCRATCHPAD)) {
            prefs.edit().remove(Constants.PREF_AUTO_OPEN_SCRATCHPAD).apply()
        }
    }

    fun onValidateLaunchFile(fileId: Long, callback: (Boolean) -> Unit) {
        viewModelScope.launch {
            val exists = withContext(ioDispatcher) {
                dao.getFileById(fileId) != null
            }
            callback(exists)
        }
    }

    private suspend fun resolveAutoOpenFile() {
        withContext(ioDispatcher) {
            try {
                val mode = _launchMode.value
                val fileId = when (mode) {
                    LaunchMode.NOT_SET -> null
                    LaunchMode.SCRATCHPAD -> {
                        if (!_showScratchpad.value) null else {
                            // Wait for scratchpad to be ready if it's not yet
                            var retry = 0
                            while (_scratchpadFileId.value == null && retry < 10) {
                                kotlinx.coroutines.delay(100)
                                retry++
                            }
                            _scratchpadFileId.value
                        }
                    }
                    LaunchMode.JOURNAL -> {
                        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                        dao.createJournalFileIfAbsent(today, System.currentTimeMillis())
                    }
                    LaunchMode.SPECIFIC_FILE -> {
                        val id = _launchFileId.value
                        if (id != null && dao.getFileById(id) != null) {
                            id
                        } else {
                            // Reset if file missing
                            withContext(Dispatchers.Main) {
                                setLaunchMode(LaunchMode.NOT_SET)
                                prefs?.edit()?.remove(Constants.PREF_LAUNCH_FILE_ID)?.apply()
                                _launchFileId.value = null
                            }
                            null
                        }
                    }
                }
                _autoOpenFileId.value = fileId
            } finally {
                _isAutoOpenReady.value = true
            }
        }
    }

    private suspend fun requestRestoreConflict(
        fileName: String, localModified: Long, zipModified: Long, isGlobal: Boolean
    ): ConflictResolution {
        val state = _restoreProgress.value
        // Global conflicts always require an explicit choice, independent of
        // any remembered decision for ordinary notebooks.
        if (!isGlobal) state.applyToAll?.let { return it }
        val deferred = kotlinx.coroutines.CompletableDeferred<ConflictResolution>()
        conflictDeferred = deferred
        _restoreProgress.value = state.copy(
            conflictFile = fileName, conflictIsGlobal = isGlobal,
            localConflictModified = localModified, zipConflictModified = zipModified
        )
        return try {
            deferred.await()
        } finally {
            conflictDeferred = null
            _restoreProgress.value = _restoreProgress.value.copy(conflictFile = null, conflictIsGlobal = false)
        }
    }

    fun resolveConflict(resolution: ConflictResolution, rememberChoice: Boolean) {
        val state = _restoreProgress.value
        if (state.conflictIsGlobal && resolution == ConflictResolution.KEEP_BOTH_FILES) return
        if (rememberChoice && !state.conflictIsGlobal) {
            _restoreProgress.value = state.copy(applyToAll = resolution)
        }
        conflictDeferred?.complete(resolution)
    }

    fun dismissRestoreStats() {
        _restoreProgress.value = RestoreProgressState()
    }

    private fun createFileContextLoader(currentFileId: Long, rationalMode: Boolean = false, dateFormat: String = Constants.DATE_FORMAT_AUTO): FileContextLoader {
        val cache = mutableMapOf<String, MathContext>()
        return object : FileContextLoader {
            override suspend fun loadContext(fileName: String, loadingStack: Set<String>): MathContext? {
                cache[fileName]?.let { return it }
                val file = if (fileName == Constants.GLOBAL_NAMESPACE) {
                    dao.getGlobalFile()
                } else {
                    dao.getFileByName(fileName)
                } ?: return null
                if (isSymbolic(file)) return null
                val lines = dao.getLinesForFileSync(file.id)
                val context = MathEngine.buildVariableState(lines, this, loadingStack, rationalMode = rationalMode, dateFormat = dateFormat)
                cache[fileName] = context
                return context
            }
        }
    }

    private suspend fun ensureScratchpadExists() {
        withContext(ioDispatcher) {
            try {
                val existing = dao.getTemporaryFile()
                if (existing != null) {
                    // Clear contents (session reset)
                    dao.clearAllLines(existing.id)
                    _scratchpadFileId.value = existing.id
                } else {
                    _scratchpadFileId.value = dao.createTemporaryFileWithInitialLine()
                }
                _isScratchpadReady.value = true
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Failed to ensure scratchpad exists", e)
                _scratchpadFileId.value = null
                _isScratchpadReady.value = false
            }
        }
    }
    private suspend fun ensureGlobalFileExists() {
        withContext(ioDispatcher) {
            try {
                _globalFileId.value = dao.ensureGlobalFileExists()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Failed to ensure global file exists", e)
                _globalFileId.value = null
            }
        }
    }
    suspend fun getSuggestionsForFile(fileName: String): Set<Suggestion> {
        val file = if (fileName.lowercase() == Constants.GLOBAL_NAMESPACE) {
            dao.getGlobalFile()
        } else {
            dao.getFileByName(fileName)
        } ?: return emptySet()
        if (isSymbolic(file)) return emptySet()
        val lines = dao.getLinesForFileSync(file.id)
        val effectiveRationalMode = _rationalMode.value
        val context = try {
            MathEngine.buildVariableState(lines, createFileContextLoader(file.id, effectiveRationalMode), rationalMode = effectiveRationalMode)
        } catch (e: Exception) {
            MathContext()
        }
        val suggestions = mutableSetOf<Suggestion>()
        context.variables.keys
            .filter { it !in MathEngine.EXCLUDED_DOT_NOTATION_VARIABLES }
            .forEach {
                val type = if (MathEngine.dynamicVariableNames.contains(it)) SuggestionType.DYNAMIC_VARIABLE else SuggestionType.VARIABLE
                suggestions.add(Suggestion(it, type))
            }
        context.localFunctions.keys.forEach { suggestions.add(Suggestion(it, SuggestionType.LOCAL_FUNCTION)) }
        DateKeywords.RESERVED.forEach { suggestions.add(Suggestion(it, SuggestionType.KEYWORD)) }

        // Add select dynamic variables for dot notation with accurate type
        MathEngine.dynamicVariableNames
            .filter { it !in MathEngine.EXCLUDED_DOT_NOTATION_VARIABLES }
            .forEach {
                suggestions.add(Suggestion(it, SuggestionType.DYNAMIC_VARIABLE))
            }

        return suggestions
    }


    companion object {
        private const val PREF_THEME = "theme"
        private const val PREF_SHOW_LINE_NUMBERS = "show_line_numbers"
        private const val PREF_SHOW_SUGGESTIONS = "show_suggestions"
        private const val PREF_SHOW_SYMBOLS_SHORTCUTS = "show_symbols_shortcuts"
        private const val PREF_SHOW_NUMBERS_SHORTCUTS = "show_numbers_shortcuts"
        private const val PREF_REGION_CODE = "number_format_region_code"
        private const val PREF_GROUPING_SEPARATOR_ENABLED = "number_format_grouping_separator_enabled"
        private const val DEFAULT_THEME = "system"
        private const val DEFAULT_PALETTE = "midnight"
    }

    private val syncInProgress = AtomicBoolean(false)
    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing

    private val _backupFrequency = MutableStateFlow(
        BackupFrequency.fromPrefValue(
            prefs?.getString(
                BackupManager.PREF_AUTO_BACKUP_FREQUENCY,
                BackupFrequency.DAILY.prefValue
            )
        )
    )
    val backupFrequency: StateFlow<BackupFrequency> = _backupFrequency

    private val _backupLocationMode = MutableStateFlow(
        BackupLocationMode.fromPrefValue(
            prefs?.getString(
                BackupManager.PREF_AUTO_BACKUP_LOCATION_MODE,
                BackupLocationMode.APP_STORAGE.prefValue
            )
        )
    )
    val backupLocationMode: StateFlow<BackupLocationMode> = _backupLocationMode

    private val _customBackupFolderUri = MutableStateFlow(
        prefs?.getString(BackupManager.PREF_AUTO_BACKUP_CUSTOM_FOLDER_URI, null)
    )
    val customBackupFolderUri: StateFlow<String?> = _customBackupFolderUri

    private val _availableBackups = MutableStateFlow<List<BackupFileInfo>>(emptyList())
    val availableBackups: StateFlow<List<BackupFileInfo>> = _availableBackups
    private val _lastBackupAt = MutableStateFlow(
        prefs?.getLong(BackupManager.PREF_LAST_BACKUP_AT, 0L)?.takeIf { it > 0L }
    )
    val lastBackupAt: StateFlow<Long?> = _lastBackupAt

    private val _showLineNumbers = MutableStateFlow(
        prefs?.getBoolean(PREF_SHOW_LINE_NUMBERS, true) ?: true
    )
    val showLineNumbers: StateFlow<Boolean> = _showLineNumbers

    private val _showSuggestions = MutableStateFlow(
        prefs?.getBoolean(PREF_SHOW_SUGGESTIONS, true) ?: true
    )
    val showSuggestions: StateFlow<Boolean> = _showSuggestions

    private val _showSymbolsShortcuts = MutableStateFlow(
        prefs?.getBoolean(PREF_SHOW_SYMBOLS_SHORTCUTS, true) ?: true
    )
    val showSymbolsShortcuts: StateFlow<Boolean> = _showSymbolsShortcuts

    private val _showNumbersShortcuts = MutableStateFlow(
        prefs?.getBoolean(PREF_SHOW_NUMBERS_SHORTCUTS, true) ?: true
    )
    val showNumbersShortcuts: StateFlow<Boolean> = _showNumbersShortcuts

    private val _regionCode = MutableStateFlow(
        prefs?.getString(PREF_REGION_CODE, RegionUtils.SYSTEM_DEFAULT) ?: RegionUtils.SYSTEM_DEFAULT
    )

    val regionCode: StateFlow<String> = _regionCode

    private val _groupingSeparatorEnabled = MutableStateFlow(
        prefs?.getBoolean(PREF_GROUPING_SEPARATOR_ENABLED, true) ?: true
    )
    val groupingSeparatorEnabled: StateFlow<Boolean> = _groupingSeparatorEnabled

    private val _rationalMode = MutableStateFlow(
        prefs?.getBoolean(Constants.SYNC_ENGINE_RATIONAL_MODE, Constants.DEFAULT_RATIONAL_MODE) ?: Constants.DEFAULT_RATIONAL_MODE
    )
    val rationalMode: StateFlow<Boolean> = _rationalMode

    private val _fileSortCriteria = MutableStateFlow(
        FileSortCriteria.fromJson(prefs?.getString(Constants.PREF_FILE_SORT_CRITERIA, null))
    )
    val fileSortCriteria: StateFlow<FileSortCriteria> = _fileSortCriteria.asStateFlow()

    fun setFileSortCriteria(criteria: FileSortCriteria) {
        _fileSortCriteria.value = criteria
        prefs?.edit()?.putString(Constants.PREF_FILE_SORT_CRITERIA, criteria.toJson())?.apply()
    }

    fun setLaunchMode(mode: LaunchMode) {
        _launchMode.value = mode

        // If switching to SCRATCHPAD auto-open mode, ensure scratchpad is visible on home
        if (mode == LaunchMode.SCRATCHPAD) {
            setShowScratchpad(true)
        }

        val editor = prefs?.edit()
        if (mode != LaunchMode.SPECIFIC_FILE) {
            _launchFileId.value = null
            editor?.remove(Constants.PREF_LAUNCH_FILE_ID)
        }
        editor
            ?.putString(Constants.PREF_LAUNCH_MODE, mode.prefValue)
            ?.apply()
    }

    fun setShowScratchpad(show: Boolean) {
        _showScratchpad.value = show
        prefs?.edit()?.putBoolean(Constants.PREF_SHOW_SCRATCHPAD, show)?.apply()

        // If the scratchpad is hidden from home, also ensure it's not set to auto-open on launch
        if (!show && _launchMode.value == LaunchMode.SCRATCHPAD) {
            setLaunchMode(LaunchMode.NOT_SET)
        }
    }

    fun setLaunchFileId(fileId: Long?) {
        _launchFileId.value = fileId
        if (fileId != null) {
            setLaunchMode(LaunchMode.SPECIFIC_FILE)
        }

        val prefs = prefs ?: return
        if (fileId != null) {
            prefs.edit().putLong(Constants.PREF_LAUNCH_FILE_ID, fileId).apply()
        } else {
            prefs.edit().remove(Constants.PREF_LAUNCH_FILE_ID).apply()
        }
    }

    /**
     * Validates that the specifically set launch file still exists.
     * Resets to NOT_SET if it has been deleted.
     */
    fun validateSpecificFileSetting() {
        validateLaunchFile()
    }

    /**
     * Validates that the specifically set launch file still exists.
     * Resets to NOT_SET if it has been deleted.
     */
    fun validateLaunchFile(fileId: Long? = null, onResult: ((Boolean) -> Unit)? = null) {
        val id = fileId ?: if (_launchMode.value == LaunchMode.SPECIFIC_FILE) _launchFileId.value else null
        if (id != null) {
            viewModelScope.launch(ioDispatcher) {
                val exists = dao.getFileById(id) != null
                if (!exists && fileId == null) { // Only auto-reset if we're validating the CURRENT setting
                    withContext(Dispatchers.Main) {
                        setLaunchMode(LaunchMode.NOT_SET)
                        prefs?.edit()?.remove(Constants.PREF_LAUNCH_FILE_ID)?.apply()
                        _launchFileId.value = null
                    }
                }
                withContext(Dispatchers.Main) {
                    onResult?.invoke(exists)
                }
            }
        } else {
            // Handle the case where id == null but LaunchMode is SPECIFIC_FILE
            if (_launchMode.value == LaunchMode.SPECIFIC_FILE) {
                viewModelScope.launch(Dispatchers.Main) {
                    setLaunchMode(LaunchMode.NOT_SET)
                    prefs?.edit()?.remove(Constants.PREF_LAUNCH_FILE_ID)?.apply()
                    _launchFileId.value = null
                    onResult?.invoke(false)
                }
            } else {
                onResult?.invoke(false)
            }
        }
    }

    fun setTheme(theme: String) {
        _currentTheme.value = theme
        prefs?.edit()?.putString(PREF_THEME, theme)?.apply()
    }
 
    fun setColorPalette(palette: String) {
        _colorPalette.value = palette
        prefs?.edit()?.putString(Constants.PREF_COLOR_PALETTE, palette)?.apply()
    }
 
    fun setPrecision(precision: Int) {
        val resolvedPrecision = if (precision == Constants.PRECISION_OFF) {
            Constants.PRECISION_OFF
        } else {
            precision.coerceIn(Constants.MIN_PRECISION, Constants.MAX_PRECISION)
        }
        _precision.value = resolvedPrecision
        prefs?.edit()?.putInt(Constants.SYNC_ENGINE_PRECISION, resolvedPrecision)?.apply()
    }

    fun setShowLineNumbers(enabled: Boolean) {
        _showLineNumbers.value = enabled
        prefs?.edit()?.putBoolean(PREF_SHOW_LINE_NUMBERS, enabled)?.apply()
    }

    fun setShowSuggestions(enabled: Boolean) {
        _showSuggestions.value = enabled
        prefs?.edit()?.putBoolean(PREF_SHOW_SUGGESTIONS, enabled)?.apply()
    }

    fun setShowSymbolsShortcuts(enabled: Boolean) {
        _showSymbolsShortcuts.value = enabled
        prefs?.edit()?.putBoolean(PREF_SHOW_SYMBOLS_SHORTCUTS, enabled)?.apply()
    }

    fun setShowPrecisionEllipsis(enabled: Boolean) {
        _showPrecisionEllipsis.value = enabled
        prefs?.edit()?.putBoolean(Constants.PREF_SHOW_PRECISION_ELLIPSIS, enabled)?.apply()
    }

    fun setRationalMode(enabled: Boolean) {
        _rationalMode.value = enabled
        prefs?.edit()?.putBoolean(Constants.SYNC_ENGINE_RATIONAL_MODE, enabled)?.apply()
    }

    fun setShowNumbersShortcuts(enabled: Boolean) {
        _showNumbersShortcuts.value = enabled
        prefs?.edit()?.putBoolean(PREF_SHOW_NUMBERS_SHORTCUTS, enabled)?.apply()
    }

    fun setEditorFontSize(size: Float) {
        val clampedSize = size.coerceIn(Constants.MIN_EDITOR_FONT_SIZE, Constants.MAX_EDITOR_FONT_SIZE)
        _editorFontSize.value = clampedSize
        prefs?.edit()?.putFloat(Constants.PREF_EDITOR_FONT_SIZE, clampedSize)?.apply()
    }

    fun setRegionCode(code: String, currentFileId: Long? = null) {
        _regionCode.value = code
        prefs?.edit()
            ?.putString(PREF_REGION_CODE, code)
            ?.apply()

        // If date format is Auto, changing region may change the resolved date format
        if (dateFormat.value == Constants.DATE_FORMAT_AUTO) {
            currentFileId?.let { recalculateFile(it) }
        }
    }

    fun setCurrentFileId(fileId: Long?) {
        _currentFileId.value = fileId
    }

    fun setDateFormat(format: String, currentFileId: Long? = null) {
        _dateFormat.value = format
        prefs?.edit()?.putString(Constants.PREF_DATE_FORMAT, format)?.apply()
        
        // Recalculate current file if setting changed to ensure date inputs are re-evaluated
        currentFileId?.let { recalculateFile(it) }
    }

    private fun getResolvedDateFormat(): String {
        val pref = _dateFormat.value
        if (pref != Constants.DATE_FORMAT_AUTO) return pref

        val locale = RegionUtils.getLocaleForRegion(_regionCode.value)
        return RegionUtils.getDefaultDateFormat(locale)
    }

    fun setGroupingSeparatorEnabled(enabled: Boolean) {
        _groupingSeparatorEnabled.value = enabled
        prefs?.edit()
            ?.putBoolean(PREF_GROUPING_SEPARATOR_ENABLED, enabled)
            ?.apply()
    }

    fun setAutoBackupEnabled(context: Context, enabled: Boolean) {
        _autoBackupEnabled.value = enabled
        prefs?.edit()?.putBoolean(BackupManager.PREF_AUTO_BACKUP_ENABLED, enabled)?.apply()
        AutoBackupScheduler.sync(context, prefs ?: BackupManager.prefs(context))
    }

    fun setBackupFrequency(context: Context, frequency: BackupFrequency) {
        _backupFrequency.value = frequency
        prefs?.edit()?.putString(BackupManager.PREF_AUTO_BACKUP_FREQUENCY, frequency.prefValue)?.apply()
        AutoBackupScheduler.sync(context, prefs ?: BackupManager.prefs(context))
    }

    fun setBackupLocationToAppStorage(context: Context) {
        _backupLocationMode.value = BackupLocationMode.APP_STORAGE
        _customBackupFolderUri.value = null
        prefs?.edit()
            ?.putString(BackupManager.PREF_AUTO_BACKUP_LOCATION_MODE, BackupLocationMode.APP_STORAGE.prefValue)
            ?.remove(BackupManager.PREF_AUTO_BACKUP_CUSTOM_FOLDER_URI)
            ?.apply()
        AutoBackupScheduler.sync(context, prefs ?: BackupManager.prefs(context))
        refreshBackups(context)
    }

    fun setCustomBackupFolder(context: Context, uri: Uri) {
        _backupLocationMode.value = BackupLocationMode.CUSTOM_FOLDER
        _customBackupFolderUri.value = uri.toString()
        prefs?.edit()
            ?.putString(BackupManager.PREF_AUTO_BACKUP_LOCATION_MODE, BackupLocationMode.CUSTOM_FOLDER.prefValue)
            ?.putString(BackupManager.PREF_AUTO_BACKUP_CUSTOM_FOLDER_URI, uri.toString())
            ?.apply()
        AutoBackupScheduler.sync(context, prefs ?: BackupManager.prefs(context))
        refreshBackups(context)
    }

    fun setSyncEnabled(context: Context, enabled: Boolean) {
        _syncEnabled.value = enabled
        prefs?.edit()?.putBoolean(SyncManager.PREF_SYNC_ENABLED, enabled)?.apply()
        if (enabled && SyncManager.isSyncActive(context)) syncFiles(context)
    }

    fun setSyncFolder(context: Context, uri: Uri) {
        _syncFolderUri.value = uri.toString()
        prefs?.edit()?.putString(SyncManager.PREF_SYNC_FOLDER_URI, uri.toString())?.apply()
        _syncEnabled.value = true
        prefs?.edit()?.putBoolean(SyncManager.PREF_SYNC_ENABLED, true)?.apply()
        if (SyncManager.isSyncActive(context)) syncFiles(context)
    }

    fun syncFiles(context: Context) {
        // Do not sync if disabled or no folder
        if (!SyncManager.isSyncActive(context)) return
        if (!syncInProgress.compareAndSet(false, true)) return

        viewModelScope.launch {
            _isSyncing.value = true
            try {
                val result = calculationMutex.withLock { SyncManager.performSync(context, dao) }
                if (result.isFailure) {
                    _uiEvents.emit(HomeUiEvent.ShowMessage("Sync failed: ${result.exceptionOrNull()?.message}"))
                } else {
                    _lastSyncAt.value = System.currentTimeMillis()
                    refreshBackups(context) // refresh if backups were updated
                }
            } finally {
                _isSyncing.value = false
                syncInProgress.set(false)
            }
        }
    }

    fun refreshBackups(context: Context) {
        viewModelScope.launch(ioDispatcher) {
            _availableBackups.value = BackupManager.listBackups(context)
            _lastBackupAt.value = (prefs ?: BackupManager.prefs(context))
                .getLong(BackupManager.PREF_LAST_BACKUP_AT, 0L)
                .takeIf { it > 0L }
        }
    }

    suspend fun backupNow(context: Context): Result<String> {
        val result = calculationMutex.withLock { BackupManager.backupNow(context, dao) }
        refreshBackups(context)
        return result
    }

    fun restoreFromBackup(context: Context, backup: BackupFileInfo) {
        executeRestoreOrImport("Restored", operation = {
            BackupManager.restoreFromBackup(
                context = context,
                dao = dao,
                backup = backup,
                onProgress = { current, total, fileName ->
                    _restoreProgress.value = _restoreProgress.value.copy(
                        current = current,
                        total = total,
                        currentFile = fileName
                    )
                },
                onConflict = { fileName, localModified, zipModified, isGlobal ->
                    requestRestoreConflict(fileName, localModified, zipModified, isGlobal)
                }
            )
        }, onSuccess = {
            refreshBackups(context)
            viewModelScope.launch { ensureGlobalFileExists() }
        })
    }

    private val undoStacks = mutableMapOf<Long, MutableList<FileSnapshot>>()
    private val redoStacks = mutableMapOf<Long, MutableList<FileSnapshot>>()
    private val maxHistorySize = Constants.MAX_HISTORY_SIZE
    // A contiguous edit session is one history operation. The last saved row
    // also detects an intervening result update, even if it came from elsewhere.
    // Access only under calculationMutex.
    private var lastSymbolicEdit: LineEntity? = null

    private val _canUndo = MutableStateFlow<Map<Long, Boolean>>(emptyMap())
    val canUndo: StateFlow<Map<Long, Boolean>> = _canUndo

    private val _canRedo = MutableStateFlow<Map<Long, Boolean>>(emptyMap())
    val canRedo: StateFlow<Map<Long, Boolean>> = _canRedo

    private val _excludedFileIds = MutableStateFlow<Set<Long>>(emptySet())
    val excludedFileIds: StateFlow<Set<Long>> = _excludedFileIds.asStateFlow()

    private val _uiEvents = MutableSharedFlow<HomeUiEvent>()
    val uiEvents = _uiEvents.asSharedFlow()

    private val _activeTagFilter = MutableStateFlow<String?>(null)
    val activeTagFilter: StateFlow<String?> = _activeTagFilter.asStateFlow()

    val tagCounts: Flow<List<Pair<String, Int>>> = dao.getAllNonEmptyTagStrings()
        .map { strings ->
            strings
                .flatMap { it.split(",") }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .groupingBy { it }
                .eachCount()
                .toList()
                .sortedBy { it.first }
        }

    val allTags: Flow<List<String>> = tagCounts.map { list -> list.map { it.first } }

    val allFiles: Flow<List<FileEntity>> = combine(
        dao.getAllFiles(),
        _fileSortCriteria,
        _activeTagFilter
    ) { files: List<FileEntity>, criteria: FileSortCriteria, tagFilter: String? ->
        val filtered = if (tagFilter == null) files
                       else files.filter { tagFilter in it.tagList }
        filtered.sortedWith(
            compareByDescending<FileEntity> { it.isPinned }
                .thenComparing(getFileComparator(criteria))
        )
    }

    fun setTagFilter(tag: String?) {
        _activeTagFilter.value = tag
    }

    fun updateFileTags(fileId: Long, newTags: List<String>) {
        viewModelScope.launch(ioDispatcher) {
            val canonical = newTags.toTagString()
            dao.updateFileTags(fileId, canonical)
        }
    }

    private fun getFileComparator(criteria: FileSortCriteria): Comparator<FileEntity> {
        val comparator = when (criteria.option) {
            FileSortOption.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { file: FileEntity -> file.name }
                .thenBy { file: FileEntity -> file.id }
            FileSortOption.CREATED_AT -> compareBy { file: FileEntity -> file.createdAt }
                .thenBy { file: FileEntity -> file.id }
            FileSortOption.MODIFIED_AT -> compareBy { file: FileEntity -> file.lastModified }
                .thenBy { file: FileEntity -> file.id }
        }
        return if (criteria.direction == FileSortDirection.DESCENDING) {
            comparator.reversed()
        } else {
            comparator
        }
    }


    fun getLines(fileId: Long): Flow<List<LineEntity>> = dao.getLinesForFile(fileId)

    suspend fun getLineCount(fileId: Long): Int = withContext(ioDispatcher) {
        dao.getLineCountForFile(fileId)
    }

    private fun updateUndoRedoState(fileId: Long) {
        _canUndo.value = _canUndo.value + (fileId to (undoStacks[fileId]?.isNotEmpty() == true))
        _canRedo.value = _canRedo.value + (fileId to (redoStacks[fileId]?.isNotEmpty() == true))
    }

    private suspend fun saveStateForUndo(fileId: Long) {
        lastSymbolicEdit = null
        val currentLines = dao.getLinesForFileSync(fileId)
        val snapshot = FileSnapshot(currentLines.map { it.copy() })
        val undoStack = undoStacks.getOrPut(fileId) { mutableListOf() }
        undoStack.add(snapshot)
        if (undoStack.size > maxHistorySize) {
            undoStack.removeAt(0)
        }
        redoStacks[fileId]?.clear()
        updateUndoRedoState(fileId)
    }

    private suspend fun isFileLocked(fileId: Long): Boolean {
        return dao.getFileById(fileId)?.isLocked == true
    }

    fun toggleLockFile(fileId: Long) {
        viewModelScope.launch(ioDispatcher) {
            calculationMutex.withLock {
                val file = dao.getFileById(fileId) ?: return@withLock
                if (file.isTemporary) return@withLock // Scratchpad cannot be locked
                dao.toggleLockFile(fileId)
            }
        }
    }

    fun undo(fileId: Long, rationalMode: Boolean? = null) {
        viewModelScope.launch(ioDispatcher) { moveHistory(fileId, rationalMode, redo = false) }
    }

    fun redo(fileId: Long, rationalMode: Boolean? = null) {
        viewModelScope.launch(ioDispatcher) { moveHistory(fileId, rationalMode, redo = true) }
    }

    // The notebook editor awaits this committed transition rather than
    // clearing focus to force a database echo into the text field.
    suspend fun moveHistory(fileId: Long, rationalMode: Boolean? = null, redo: Boolean): NotebookHistoryRestore? =
        withContext(ioDispatcher) {
            calculationMutex.withLock {
                if (isFileLocked(fileId)) return@withLock null
                val source = (if (redo) redoStacks else undoStacks)[fileId] ?: return@withLock null
                if (source.isEmpty()) return@withLock null
                lastSymbolicEdit = null
                val before = dao.getLinesForFileSync(fileId)
                val target = source.last()
                restoreSnapshot(fileId, target, rationalMode)
                source.removeAt(source.lastIndex)
                val destination = (if (redo) undoStacks else redoStacks).getOrPut(fileId) { mutableListOf() }
                destination.add(FileSnapshot(before.map { it.copy() }))
                if (destination.size > maxHistorySize) destination.removeAt(0)
                updateUndoRedoState(fileId)
                NotebookHistoryRestore(before, dao.getLinesForFileSync(fileId))
            }
        }

    private suspend fun restoreSnapshot(fileId: Long, snapshot: FileSnapshot, rationalMode: Boolean? = null) {
        val before = dao.getLinesForFileSync(fileId)
        dao.restoreLines(fileId, snapshot.lines)
        val file = dao.getFileById(fileId)
        if (isSymbolic(file)) {
            val key = file!!.syncId
            _evaluationLabels.value = _evaluationLabels.value + (key to
                com.vishaltelangre.nerdcalci.cas.NotebookEvaluationLabels.restoreHistory(
                    _evaluationLabels.value[key].orEmpty(), historicalEvaluationLabels[key].orEmpty(),
                    before, dao.getLinesForFileSync(fileId)))
            return // Undo affects document, not kernel history.
        }

        // Recalculate everything and batch-write results in one transaction
        val allLines = dao.getLinesForFileSync(fileId)
        val effectiveRationalMode = rationalMode ?: _rationalMode.value
        val effectiveDateFormat = getResolvedDateFormat()
        val calculatedLines = calculateNotebook(
            allLines, 
            createFileContextLoader(fileId, effectiveRationalMode, effectiveDateFormat), 
            rationalMode = effectiveRationalMode,
            dateFormat = effectiveDateFormat
        )
        val versionedLines = calculatedLines.map { it.copy(version = it.version + 1) }
        dao.updateLines(fileId, versionedLines)
    }

    fun clearHistory(fileId: Long) {
        viewModelScope.launch(ioDispatcher) {
            calculationMutex.withLock {
                if (isFileLocked(fileId)) return@withLock
                lastSymbolicEdit = null
                undoStacks[fileId]?.clear()
                redoStacks[fileId]?.clear()
                updateUndoRedoState(fileId)
            }
        }
    }

    fun recalculateFile(fileId: Long, rationalMode: Boolean? = null) {
        viewModelScope.launch(ioDispatcher) {
            calculationMutex.withLock {
                if (isSymbolic(fileId)) return@withLock
                val allLines = dao.getLinesForFileSync(fileId)
                val effectiveRationalMode = rationalMode ?: _rationalMode.value
                val effectiveDateFormat = getResolvedDateFormat()
                val calculatedLines = calculateNotebook(
                    allLines, 
                    createFileContextLoader(fileId, effectiveRationalMode, effectiveDateFormat), 
                    rationalMode = effectiveRationalMode,
                    dateFormat = effectiveDateFormat
                )
                val versionedLines = calculatedLines.map { it.copy(version = it.version + 1) }
                dao.updateLines(fileId, versionedLines, updateTimestamp = false)
            }
        }
    }

    fun recalculateAllFiles() {
        viewModelScope.launch(ioDispatcher) {
            val allFiles = dao.getAllFilesSync()
            allFiles.forEach { file ->
                recalculateFile(file.id)
            }
        }
    }


    // Update a line and recalculate everything from it downward
    fun updateLine(updatedLine: LineEntity, rationalMode: Boolean? = null) {
        viewModelScope.launch(ioDispatcher) {
            updateLineInternal(updatedLine, rationalMode)
        }
    }

    suspend fun updateLineInternal(updatedLine: LineEntity, rationalMode: Boolean? = null) {
        calculationMutex.withLock {
            if (isFileLocked(updatedLine.fileId)) return@withLock
            // Save the user's current typing
            if (isSymbolic(updatedLine.fileId)) {
                val current = dao.getLineById(updatedLine.id) ?: return@withLock
                if (current.fileId != updatedLine.fileId || current.cellKey != updatedLine.cellKey) return@withLock
                if (current.expression != updatedLine.expression) {
                    // Consecutive changes to the same cell form one edit operation.
                    // Keep the original snapshot, not intermediate deletion/IME states.
                    if (lastSymbolicEdit != current) saveStateForUndo(current.fileId)
                    val edited = current.copy(expression = updatedLine.expression,
                        version = maxOf(current.version + 1, updatedLine.version),
                        result = "", resultLatex = null, resultDiagnostics = null)
                    dao.updateLine(edited)
                    val key = dao.getFileById(current.fileId)?.syncId
                    if (key != null) {
                        _evaluationLabels.value = _evaluationLabels.value + (key to
                            (_evaluationLabels.value[key].orEmpty() - current.cellKey))
                    }
                    lastSymbolicEdit = edited
                }
                return@withLock
            }
            dao.updateLine(updatedLine)

            // Fetch all lines for this file to ensure context is correct
            val allLines = dao.getLinesForFileSync(updatedLine.fileId)

            // Find where the changed line sits. Preceding lines are not re-evaluated;
            // their variable state is inherited. If not found, fall back to 0 (recalculate all).
            val changedIndex = allLines.indexOfFirst { it.id == updatedLine.id }.coerceAtLeast(0)

            // Recalculate only affected lines (from changedIndex onward), inheriting variable
            // state from the preceding lines without re-evaluating them.
            val effectiveRationalMode = rationalMode ?: _rationalMode.value
            val effectiveDateFormat = getResolvedDateFormat()
            val affectedLines = calculateNotebookFrom(
                allLines, 
                changedIndex, 
                createFileContextLoader(updatedLine.fileId, effectiveRationalMode, effectiveDateFormat), 
                rationalMode = effectiveRationalMode,
                dateFormat = effectiveDateFormat
            )
            val versionedLines = affectedLines.map { it.copy(version = it.version + 1) }

            // Batch-write all updated results in one DB transaction
            dao.updateLines(updatedLine.fileId, versionedLines)
        }
    }

    suspend fun getLineErrorMessage(fileId: Long, targetLineId: Long, rationalMode: Boolean? = null): String? {
        return withContext(ioDispatcher) {
            val file = dao.getFileById(fileId) ?: return@withContext null
            val allLines = dao.getLinesForFileSync(fileId)
            val targetIndex = allLines.indexOfFirst { it.id == targetLineId }
            val effectiveRationalMode = rationalMode ?: _rationalMode.value
            val effectiveDateFormat = getResolvedDateFormat()
            if (targetIndex != -1) {
                MathEngine.getErrorDetails(
                    allLines, 
                    targetIndex, 
                    createFileContextLoader(fileId, effectiveRationalMode, effectiveDateFormat), 
                    setOf(file.name), 
                    rationalMode = effectiveRationalMode,
                    dateFormat = effectiveDateFormat
                )
            } else null
        }
    }

    fun createNewFile(context: Context, onCreated: (Long) -> Unit = {}) {
        viewModelScope.launch(ioDispatcher) {
            val fileId = dao.createNewFile("Untitled", System.currentTimeMillis(), symbolic = true)
            if (SyncManager.isSyncActive(context)) {
                syncFiles(context)
            }
            withContext(Dispatchers.Main) { onCreated(fileId) }
        }
    }

    fun duplicateFile(context: Context, sourceFileId: Long, onCreated: (Long) -> Unit = {}) {
        viewModelScope.launch(ioDispatcher) {
            val fileId = dao.duplicateFile(sourceFileId, System.currentTimeMillis())
            if (fileId != null) {
                if (SyncManager.isSyncActive(context)) {
                    syncFiles(context)
                }
                withContext(Dispatchers.Main) { onCreated(fileId) }
            }
        }
    }

    suspend fun addLine(
        fileId: Long,
        sortOrder: Int,
        expression: String = "",
        afterLineId: Long? = null,
        rationalMode: Boolean? = null
    ): Long {
        return withContext(ioDispatcher) {
            calculationMutex.withLock {
                if (isFileLocked(fileId)) return@withLock -1L
                // Save state for undo
                saveStateForUndo(fileId)

                val newLine = LineEntity(fileId = fileId, sortOrder = sortOrder, expression = expression, result = "")
                val newId = dao.moveAndInsertLine(fileId, afterLineId, newLine)

                // Fetch the now-normalized lines
                val updatedAllLines = dao.getLinesForFileSync(fileId)

                // Find the actual index of the new line (normalization ensures it matches current index)
                val insertIndex = updatedAllLines.indexOfFirst { it.id == newId }.coerceAtLeast(0)

                // Recalculate everything from the new line downward
                val effectiveRationalMode = rationalMode ?: _rationalMode.value
                val effectiveDateFormat = getResolvedDateFormat()
                val affectedLines = calculateNotebookFrom(
                    updatedAllLines, 
                    insertIndex, 
                    createFileContextLoader(fileId, effectiveRationalMode, effectiveDateFormat), 
                    rationalMode = effectiveRationalMode,
                    dateFormat = effectiveDateFormat
                )
                val versionedLines = affectedLines.map { it.copy(version = it.version + 1) }
                dao.updateLines(fileId, versionedLines, updateTimestamp = false)

                newId
            }
        }
    }

    /** Enter in a symbolic cell inserts a new cell without splitting its input/output. */
    suspend fun insertSymbolicCellAfter(lineId: Long, currentExpression: String): Long =
        withContext(ioDispatcher) {
            calculationMutex.withLock {
                val line = dao.getLineById(lineId) ?: return@withLock -1L
                if (isFileLocked(line.fileId) || !isSymbolic(line.fileId)) return@withLock -1L
                saveStateForUndo(line.fileId)
                // Flush any in-flight editor text without destroying an unchanged result.
                if (line.expression != currentExpression) {
                    dao.updateLine(line.copy(expression = currentExpression, version = line.version + 1,
                        result = "", resultLatex = null, resultDiagnostics = null))
                }
                dao.moveAndInsertLine(line.fileId, line.id,
                    LineEntity(fileId = line.fileId, sortOrder = line.sortOrder + 1, expression = ""))
            }
        }

    /**
     * Splits a line at the given [splitIndex] within its expression.
     * The text before [splitIndex] stays on the original line, and text after it
     * is moved to a new line inserted immediately below.
     *
     * This operation is atomic and ensures consistent state between the split lines.
     */
    suspend fun splitLine(
        lineId: Long,
        splitIndex: Int,
        currentExpression: String? = null,
        rationalMode: Boolean? = null
    ): Long {
        return withContext(ioDispatcher) {
            calculationMutex.withLock {
                val line = dao.getLineById(lineId) ?: return@withLock -1L
                val fileId = line.fileId
                if (isFileLocked(fileId)) return@withLock -1L
                saveStateForUndo(fileId)

                val originalExpression = currentExpression ?: line.expression
                val safeSplitIndex = splitIndex.coerceIn(0, originalExpression.length)
                val keep = originalExpression.substring(0, safeSplitIndex)
                val move = originalExpression.substring(safeSplitIndex)

                // Update the current line with the prefix and clear result
                dao.updateLine(line.copy(expression = keep, result = "", resultLatex = null, resultDiagnostics = null, version = line.version + 1))

                // Insert the new line with the suffix and clear result
                val newLine = LineEntity(
                    fileId = fileId,
                    sortOrder = line.sortOrder + 1,
                    expression = move,
                    result = ""
                )
                val newId = dao.moveAndInsertLine(fileId, line.id, newLine)

                // Recalculate affected lines starting from the split point
                val updatedAllLines = dao.getLinesForFileSync(fileId)
                val splitIndexInList = updatedAllLines.indexOfFirst { it.id == line.id }.coerceAtLeast(0)
                val effectiveRationalMode = rationalMode ?: _rationalMode.value
                val effectiveDateFormat = getResolvedDateFormat()
                val affectedLines = calculateNotebookFrom(
                    updatedAllLines, 
                    splitIndexInList, 
                    createFileContextLoader(fileId, effectiveRationalMode, effectiveDateFormat), 
                    rationalMode = effectiveRationalMode,
                    dateFormat = effectiveDateFormat
                )
                val versionedLines = affectedLines.map { it.copy(version = it.version + 1) }
                dao.updateLines(fileId, versionedLines, updateTimestamp = false)

                newId
            }
        }
    }

    /**
     * Pastes multi-line clipboard content into the document at [lineId].
     *
     * 1. Updates the current line: text-before-cursor + [firstChunk].
     * 2. Inserts each of [middleLines] as whole new LineEntity rows after it.
     * 3. Inserts a final line: [lastChunk] + text-after-cursor from the original line.
     *
     * Wrapped in a single [saveStateForUndo] call → one Undo step reverts everything.
     *
     * @return ID of the last inserted line (used to focus/scroll), or -1 on failure.
     */
    suspend fun pasteLines(
        lineId: Long,
        cursorPosInExpr: Int,
        firstChunk: String,
        middleLines: List<String>,
        lastChunk: String,
        rationalMode: Boolean? = null
    ): Long {
        return withContext(ioDispatcher) {
            calculationMutex.withLock {
                val line   = dao.getLineById(lineId) ?: return@withLock -1L
                val fileId = line.fileId
                if (isFileLocked(fileId)) return@withLock -1L
                saveStateForUndo(fileId)

                val safePos = cursorPosInExpr.coerceIn(0, line.expression.length)
                val before  = line.expression.substring(0, safePos)
                val after   = line.expression.substring(safePos)

                // 1. Update current line
                dao.updateLine(line.copy(
                    expression = before + firstChunk,
                    result = "",
                    resultLatex = null,
                    resultDiagnostics = null,
                    version = line.version + 1
                ))

                // 2. Insert middle lines in order
                var prevId = line.id
                for (midExpr in middleLines) {
                    val newLine = LineEntity(
                        fileId = fileId,
                        sortOrder = 0,       // DAO normalizes order
                        expression = midExpr,
                        result = ""
                    )
                    prevId = dao.moveAndInsertLine(fileId, prevId, newLine)
                }

                // 3. Insert final line: last clipboard chunk + original suffix
                val finalId = dao.moveAndInsertLine(
                    fileId,
                    prevId,
                    LineEntity(fileId = fileId, sortOrder = 0, expression = lastChunk + after, result = "")
                )

                // 4. Recalculate from the modified line downward
                val updatedLines = dao.getLinesForFileSync(fileId)
                val startIndex   = updatedLines.indexOfFirst { it.id == line.id }.coerceAtLeast(0)
                val effectiveRationalMode = rationalMode ?: _rationalMode.value
                val effectiveDateFormat   = getResolvedDateFormat()
                val affected = calculateNotebookFrom(
                    updatedLines, startIndex,
                    createFileContextLoader(fileId, effectiveRationalMode, effectiveDateFormat),
                    rationalMode = effectiveRationalMode,
                    dateFormat   = effectiveDateFormat
                )
                dao.updateLines(fileId, affected.map { it.copy(version = it.version + 1) },
                    updateTimestamp = false)

                finalId
            }
        }
    }

    /**
     * Merges [currentLineId] into [prevLineId].
     * The expression of [currentLineId] is appended to [prevLineId], and [currentLineId] is then deleted.
     */
    suspend fun mergeLines(
        prevLineId: Long,
        currentLineId: Long,
        rationalMode: Boolean? = null,
        currentExpression: String? = null
    ) {
        withContext(ioDispatcher) {
            calculationMutex.withLock {
                val prevLine = dao.getLineById(prevLineId) ?: return@withLock
                val currentLine = dao.getLineById(currentLineId) ?: return@withLock

                val fileId = prevLine.fileId
                if (isFileLocked(fileId)) return@withLock
                saveStateForUndo(fileId)

                val expressionToMerge = currentExpression ?: currentLine.expression
                val mergedExpression = prevLine.expression + expressionToMerge
                // Update and clear result to prevent stale data display during calculation
                dao.updateLine(prevLine.copy(expression = mergedExpression, result = "", resultLatex = null, resultDiagnostics = null, version = prevLine.version + 1))
                dao.deleteAndNormalize(currentLine)

                // Recalculate starting from the merged line
                val updatedLines = dao.getLinesForFileSync(fileId)
                val mergedIndex = updatedLines.indexOfFirst { it.id == prevLine.id }.coerceAtLeast(0)
                val effectiveRationalMode = rationalMode ?: _rationalMode.value
                val effectiveDateFormat = getResolvedDateFormat()
                val affectedLines = calculateNotebookFrom(
                    updatedLines, 
                    mergedIndex, 
                    createFileContextLoader(fileId, effectiveRationalMode, effectiveDateFormat), 
                    rationalMode = effectiveRationalMode,
                    dateFormat = effectiveDateFormat
                )
                dao.updateLines(fileId, affectedLines, updateTimestamp = false)
            }
        }
    }

    fun deleteLine(line: LineEntity, rationalMode: Boolean? = null) {
        viewModelScope.launch(ioDispatcher) {
            calculationMutex.withLock {
                if (isFileLocked(line.fileId)) return@withLock
                // Save state for undo
                saveStateForUndo(line.fileId)

                // Get current lines to find the actual index before deletion
                val currentLines = dao.getLinesForFileSync(line.fileId)
                val deletedIndex = currentLines.indexOfFirst { it.id == line.id }
                    .let { if (it >= 0) it else line.sortOrder }

                // Atomically delete line and fix order numbers
                dao.deleteAndNormalize(line)

                val updatedLines = dao.getLinesForFileSync(line.fileId)

                // Recalculate from the spot where we deleted.
                // Because we normalized (0, 1, 2...), the line that was below
                // the deleted one now sits at the deleted line's old position.
                if (deletedIndex in updatedLines.indices) {
                    val effectiveRationalMode = rationalMode ?: _rationalMode.value
                    val effectiveDateFormat = getResolvedDateFormat()
                    val affectedLines = calculateNotebookFrom(
                        updatedLines, 
                        deletedIndex, 
                        createFileContextLoader(line.fileId, effectiveRationalMode, effectiveDateFormat), 
                        rationalMode = effectiveRationalMode,
                        dateFormat = effectiveDateFormat
                    )
                    val versionedLines = affectedLines.map { l -> l.copy(version = l.version + 1) }
                    dao.updateLines(line.fileId, versionedLines)
                }
            }
        }
    }

    fun deleteLines(fileId: Long, linesToDelete: List<LineEntity>, rationalMode: Boolean? = null) {
        viewModelScope.launch(ioDispatcher) {
            calculationMutex.withLock {
                if (isFileLocked(fileId)) return@withLock
                if (linesToDelete.isEmpty()) return@withLock

                // Save state for undo
                saveStateForUndo(fileId)

                // Get current lines to find the minimum index before deletion
                val currentLines = dao.getLinesForFileSync(fileId)
                val deletedIndices = linesToDelete.map { line ->
                    currentLines.indexOfFirst { it.id == line.id }
                }.filter { it >= 0 }

                if (deletedIndices.isEmpty()) return@withLock

                val minDeletedIndex = deletedIndices.minOrNull() ?: 0

                // Delete specified lines and normalize remaining lines in DB
                dao.deleteLinesAndNormalize(fileId, linesToDelete)

                val updatedLines = dao.getLinesForFileSync(fileId)

                // Recalculate starting from the spot where we deleted.
                if (minDeletedIndex in updatedLines.indices) {
                    val effectiveRationalMode = rationalMode ?: _rationalMode.value
                    val effectiveDateFormat = getResolvedDateFormat()
                    val affectedLines = calculateNotebookFrom(
                        updatedLines, 
                        minDeletedIndex, 
                        createFileContextLoader(fileId, effectiveRationalMode, effectiveDateFormat), 
                        rationalMode = effectiveRationalMode,
                        dateFormat = effectiveDateFormat
                    )
                    val versionedLines = affectedLines.map { l -> l.copy(version = l.version + 1) }
                    dao.updateLines(fileId, versionedLines)
                }
            }
        }
    }

    fun clearAllLines(fileId: Long) {
        viewModelScope.launch(ioDispatcher) {
            calculationMutex.withLock {
                if (isFileLocked(fileId)) return@withLock
                saveStateForUndo(fileId)
                dao.clearAllLines(fileId)
            }
        }
    }

    private suspend fun performSyncAwareDelete(context: Context, fileId: Long): Boolean {
        val file = dao.getFileById(fileId) ?: return false
        if (file.isLocked) return false

        if (SyncManager.isSyncActive(context)) {
            val deleteError: Throwable? = try {
                SyncManager.deleteExternalFile(context, file.name)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to delete external file before local delete", e)
                e
            }

            if (deleteError != null) {
                Log.e(TAG, "Aborting local delete because external delete failed: ${deleteError.message}")
                _uiEvents.emit(
                    HomeUiEvent.ShowMessage(
                        deleteError.message ?: "Failed to delete external file"
                    )
                )
                return false
            }
        }

        dao.deleteFile(file)
        symbolicSessions.discard(file.syncId)
        historicalEvaluationLabels.remove(file.syncId)
        _evaluationLabels.value = _evaluationLabels.value - file.syncId
        lastSymbolicEdit = null
        undoStacks.remove(fileId)
        redoStacks.remove(fileId)
        updateUndoRedoState(fileId)
        _excludedFileIds.value = _excludedFileIds.value - fileId
        return true
    }

    suspend fun deleteFile(context: Context, fileId: Long): Boolean {
        return withContext(ioDispatcher) {
            calculationMutex.withLock {
                performSyncAwareDelete(context, fileId)
            }
        }
    }

    suspend fun deleteFiles(context: Context, fileIds: Collection<Long>): Boolean {
        return withContext(ioDispatcher) {
            calculationMutex.withLock {
                var allSuccess = true
                fileIds.forEach { fileId ->
                    if (!performSyncAwareDelete(context, fileId)) {
                        allSuccess = false
                    }
                }
                allSuccess
            }
        }
    }

    fun hideFile(fileId: Long) {
        viewModelScope.launch(ioDispatcher) {
            calculationMutex.withLock {
                if (!_excludedFileIds.value.contains(fileId)) {
                    _excludedFileIds.value = _excludedFileIds.value + fileId
                }
            }
        }
    }

    fun undoHideFile(fileId: Long) {
        viewModelScope.launch(ioDispatcher) {
            calculationMutex.withLock {
                _excludedFileIds.value = _excludedFileIds.value - fileId
            }
        }
    }

    fun permanentDeleteExclusions(context: Context) {
        viewModelScope.launch(ioDispatcher) {
            calculationMutex.withLock {
                val idsToDelete = _excludedFileIds.value
                if (idsToDelete.isEmpty()) return@withLock
                idsToDelete.forEach { fileId ->
                    performSyncAwareDelete(context, fileId)
                }
            }
        }
    }

    /**
     * Deletes a file if it is empty and was created a while ago.
     * This is used when navigating back from the calculator screen to prevent cluttering
     * the home screen with accidentally created empty files.
     */
    suspend fun deleteFileIfEmptyAndRecent(fileId: Long) {
        withContext(ioDispatcher) {
            calculationMutex.withLock {
                val file = dao.getFileById(fileId) ?: return@withLock
                val lines = dao.getLinesForFileSync(fileId)

                val isEmpty = lines.all { it.expression.isBlank() }
                val now = System.currentTimeMillis()
                val isRecent = now - file.createdAt < Constants.EMPTY_FILE_CLEANUP_THRESHOLD_MS
                val untitledRegex = Regex("""^Untitled(\s\(\d+\))?$""") // Matches "Untitled", "Untitled (1)", "Untitled (2)", etc.
                val isUntitled = untitledRegex.matches(file.name)

                if (isEmpty && isRecent && isUntitled && !file.isLocked) {
                    dao.deleteFile(file)
                    // Purge history for this file
                    undoStacks.remove(fileId)
                    redoStacks.remove(fileId)
                    updateUndoRedoState(fileId)
                }
            }
        }
    }

    suspend fun renameFile(context: Context, fileId: Long, newName: String): Boolean {
        return withContext(ioDispatcher) {
            calculationMutex.withLock {
                if (isFileLocked(fileId)) return@withLock false
                val trimmedName = newName.trim()
                if (trimmedName.isBlank()) return@withLock false

                val finalName = if (trimmedName.length > Constants.MAX_FILE_NAME_LENGTH) {
                    trimmedName.substring(0, Constants.MAX_FILE_NAME_LENGTH).trim()
                } else {
                    trimmedName
                }

                if (finalName.isBlank()) return@withLock false

                if (finalName.equals(Constants.GLOBAL_FILE_DISPLAY_NAME, ignoreCase = true)) {
                    return@withLock false
                }

                // Check if name is taken by another file
                if (dao.doesFileExist(finalName, fileId)) return@withLock false
                val file = dao.getFileById(fileId)
                if (file != null) {
                    val oldName = file.name
                    dao.updateFile(file.copy(name = finalName))

                    if (SyncManager.isSyncActive(context)) {
                        val renameError = SyncManager.renameExternalFile(context, oldName, finalName)
                        if (renameError != null) throw renameError
                    }
                    true
                } else {
                    false
                }
            }
        }
    }

    suspend fun doesFileExist(name: String, excludeId: Long? = null): Boolean {
        return withContext(ioDispatcher) {
            if (excludeId == null) dao.doesFileExist(name) else dao.doesFileExist(name, excludeId)
        }
    }

    fun togglePinFile(fileId: Long) {
        viewModelScope.launch {
            val success = withContext(ioDispatcher) {
                dao.togglePinFileIfAllowed(fileId, Constants.MAX_PINNED_FILES)
            }
            if (!success) {
                _uiEvents.emit(HomeUiEvent.ShowMessage("Maximum ${Constants.MAX_PINNED_FILES} files can be pinned"))
            }
        }
    }

    suspend fun exportAllFiles(context: Context, outputUri: Uri): Result<String> {
        return calculationMutex.withLock { BackupManager.exportAllFiles(context, dao, outputUri) }
    }

    private var restoreJob: kotlinx.coroutines.Job? = null

    fun cancelRestore() {
        restoreJob?.cancel()
        restoreJob = null
        _restoreProgress.value = RestoreProgressState() // Reset state to hide dialog
    }

    fun importFiles(context: Context, inputUri: Uri) {
        executeRestoreOrImport("Imported", operation = {
            BackupManager.importFiles(
                context = context,
                dao = dao,
                inputUri = inputUri,
                onProgress = { current, total, fileName ->
                    _restoreProgress.value = _restoreProgress.value.copy(
                        current = current,
                        total = total,
                        currentFile = fileName
                    )
                },
                onConflict = { fileName, localModified, zipModified, isGlobal ->
                    requestRestoreConflict(fileName, localModified, zipModified, isGlobal)
                }
            )
        }, onSuccess = {
            viewModelScope.launch { ensureGlobalFileExists() }
        })
    }

    suspend fun copyFileToClipboard(context: Context, fileId: Long): Result<String> {
        return withContext(ioDispatcher) {
            try {
                val lines = dao.getLinesForFileSync(fileId)
                val content = FileUtils.formatFileContent(lines, precision.value)
                withContext(Dispatchers.Main) { copyToClipboard(context, content, "NerdCalci File") }
                Result.success("Copied to clipboard")
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    fun copyToClipboard(context: Context, text: String, label: String = "NerdCalci Result") {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        clipboard.setPrimaryClip(clip)
    }

    private fun executeRestoreOrImport(
        verb: String,
        operation: suspend () -> Result<RestoreResult>,
        onSuccess: () -> Unit = {}
    ) {
        _restoreProgress.value = RestoreProgressState(isProcessing = true)
        restoreJob?.cancel()
        restoreJob = viewModelScope.launch {
            val result = calculationMutex.withLock {
                try {
                    operation()
                } finally {
                    // Restored cells are historical snapshots, never a restored live kernel.
                    symbolicSessions.clear()
                    historicalEvaluationLabels.clear()
                    _evaluationLabels.value = emptyMap()
                    lastSymbolicEdit = null
                    undoStacks.clear()
                    redoStacks.clear()
                    _canUndo.value = emptyMap()
                    _canRedo.value = emptyMap()
                }
            }
            _restoreProgress.value = _restoreProgress.value.copy(
                isProcessing = false,
                isSuccess = result.isSuccess,
                completionMessage = if (result.isSuccess) {
                    val count = result.getOrNull()?.processedCount ?: 0
                    if (count == 1) "$verb 1 file" else "$verb $count files"
                } else {
                    result.exceptionOrNull()?.message ?: "An unknown error occurred"
                },
                overwrittenCount = result.getOrNull()?.overwrittenCount ?: 0,
                processedCount = result.getOrNull()?.processedCount ?: 0,
                addedCount = result.getOrNull()?.addedCount ?: 0,
                skippedCount = result.getOrNull()?.skippedCount ?: 0
            )
            if (result.isSuccess) {
                onSuccess()
            }
            restoreJob = null
        }
    }
}
