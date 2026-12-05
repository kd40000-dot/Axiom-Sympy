package com.vishaltelangre.nerdcalci.cas

import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import org.json.JSONObject

/**
 * Reuse a live session only when the executable expressions from the last
 * successful run form an exact prefix of the current notebook. Blank rows
 * do not consume history entries. All access is serialized by the caller.
 */
class PersistentSymbolicNotebook(private val createKernel: () -> (String) -> JSONObject) {
    private var execute: ((String) -> JSONObject)? = null
    private var previous: List<LineEntity> = emptyList()

    fun run(lines: List<LineEntity>, forceRestart: Boolean = false): List<LineEntity> {
        val expressions = lines.filterNot { it.expression.isBlank() }.map { it.expression }
        if (expressions.isEmpty()) {
            invalidate()
            return lines.map { it.copy(result = "", resultLatex = null, resultDiagnostics = null) }
        }
        try {
            val canAppend = !forceRestart && execute != null &&
                previous.size <= expressions.size &&
                previous.indices.all { previous[it].expression == expressions[it] }
            if (!canAppend) {
                invalidate()
                execute = createKernel()
            }
            val kernel = checkNotNull(execute)
            val evaluated = previous.toMutableList()
            var index = 0
            val results = lines.map { line ->
                if (line.expression.isBlank()) return@map line.copy(result = "", resultLatex = null, resultDiagnostics = null)
                val result = if (index < previous.size) {
                    previous[index].let { cached ->
                        line.copy(result = cached.result, resultLatex = cached.resultLatex,
                            resultDiagnostics = cached.resultDiagnostics)
                    }
                } else {
                    SymbolicNotebookEvaluator.evaluate(listOf(line), kernel).single().also {
                        evaluated.add(it)
                    }
                }
                index++
                result
            }
            previous = evaluated.toList()
            return results
        } catch (e: Throwable) {
            // A partially executed run cannot be safely resumed.
            invalidate()
            throw e
        }
    }

    private fun invalidate() {
        execute = null
        previous = emptyList()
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
}
