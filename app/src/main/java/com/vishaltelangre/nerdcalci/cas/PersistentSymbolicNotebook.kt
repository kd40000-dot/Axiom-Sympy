package com.vishaltelangre.nerdcalci.cas

import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import org.json.JSONObject

/**
 * Interactive notebook kernel: cell edits do not undo definitions or history.
 * Every requested cell is evaluated, including unchanged expressions. No result
 * cache can substitute for execution. Only reset, eviction or a bridge failure
 * destroys the live kernel. All access is serialized by the caller.
 */
class PersistentSymbolicNotebook(private val createKernel: () -> (String) -> JSONObject) {
    private var execute: ((String) -> JSONObject)? = null
    var lastEvaluations: Map<String, KernelEvaluationLabel> = emptyMap()
        private set

    fun run(
        lines: List<LineEntity>,
        forceRestart: Boolean = false,
        forceAll: Boolean = false,
        cellId: Long? = null
    ): List<LineEntity> {
        require(cellId == null || (!forceAll && !forceRestart))
        if (forceRestart) invalidate()
        lastEvaluations = emptyMap()
        val labels = linkedMapOf<String, KernelEvaluationLabel>()
        try {
            return lines.map { line ->
                if (cellId != null && line.id != cellId) return@map line
                if (line.expression.isBlank()) {
                    return@map line.copy(result = "", resultLatex = null, resultDiagnostics = null)
                }
                val kernel = execute ?: createKernel().also { execute = it }
                SymbolicNotebookEvaluator.evaluate(listOf(line)) { expression ->
                    kernel(expression).also { response ->
                        KernelEvaluationLabel.fromResponse(response)?.let { labels[line.cellKey] = it }
                    }
                }.single()
            }.also { lastEvaluations = labels.toMap() }
        } catch (e: Throwable) {
            // A bridge failure may have left partially mutated definitions.
            invalidate()
            throw e
        }
    }

    private fun invalidate() {
        execute = null
        lastEvaluations = emptyMap()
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

    fun retainedKeys(): Set<String> = sessions.keys.toSet()
    fun discard(key: String) { sessions.remove(key) }
    fun clear() { sessions.clear() }
}
