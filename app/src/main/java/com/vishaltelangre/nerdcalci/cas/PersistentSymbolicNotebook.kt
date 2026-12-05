package com.vishaltelangre.nerdcalci.cas

import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import org.json.JSONObject

/**
 * Interactive notebook kernel: cell edits do not undo definitions or history.
 * Run evaluates new/changed cells in document order; explicit cell/all commands
 * can repeat unchanged expressions. Only reset, eviction or a bridge failure
 * destroys the live kernel. All access is serialized by the caller.
 */
class PersistentSymbolicNotebook(private val createKernel: () -> (String) -> JSONObject) {
    private var execute: ((String) -> JSONObject)? = null
    private val evaluated = mutableMapOf<Long, LineEntity>()

    fun run(
        lines: List<LineEntity>,
        forceRestart: Boolean = false,
        forceAll: Boolean = false,
        cellId: Long? = null
    ): List<LineEntity> {
        require(cellId == null || (!forceAll && !forceRestart))
        if (forceRestart) invalidate()
        evaluated.keys.retainAll(lines.map { it.id }.toSet())
        try {
            return lines.map { line ->
                if (line.expression.isBlank()) {
                    evaluated.remove(line.id)
                    return@map line.copy(result = "", resultLatex = null, resultDiagnostics = null)
                }
                if (cellId != null && line.id != cellId) return@map line
                val cached = evaluated[line.id]
                if (!forceAll && !forceRestart && cellId == null && cached?.expression == line.expression) {
                    return@map line.copy(result = cached.result, resultLatex = cached.resultLatex,
                        resultDiagnostics = cached.resultDiagnostics)
                }
                val kernel = execute ?: createKernel().also { execute = it }
                SymbolicNotebookEvaluator.evaluate(listOf(line), kernel).single().also {
                    evaluated[line.id] = it
                }
            }
        } catch (e: Throwable) {
            // A bridge failure may have left partially mutated definitions.
            invalidate()
            throw e
        }
    }

    private fun invalidate() {
        execute = null
        evaluated.clear()
    }
}

/** A small access-ordered cache avoids unbounded Python session retention. */
class SymbolicNotebookSessions(private val capacity: Int = 2) {
    init { require(capacity > 0) }
    private val sessions = LinkedHashMap<String, PersistentSymbolicNotebook>(capacity, 0.75f, true)

    fun get(key: String, createKernel: () -> (String) -> JSONObject): PersistentSymbolicNotebook {
        sessions[key]?.let { return it }
        if (sessions.size >= capacity) sessions.remove(sessions.keys.first())
        return PersistentSymbolicNotebook(createKernel).also { sessions[key] = it }
    }

    fun discard(key: String) { sessions.remove(key) }
    fun clear() { sessions.clear() }
}
