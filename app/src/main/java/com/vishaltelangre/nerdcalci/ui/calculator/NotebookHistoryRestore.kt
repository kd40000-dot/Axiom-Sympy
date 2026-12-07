package com.vishaltelangre.nerdcalci.ui.calculator

import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity

/** A committed document transition. Never represents a kernel rollback. */
data class NotebookHistoryRestore(val before: List<LineEntity>, val after: List<LineEntity>) {
    fun target(preferredId: Long?): LineEntity? {
        val prior = before.associateBy { it.cellKey }
        val changed = after.filter { row ->
            val old = prior[row.cellKey]
            old == null || old.expression != row.expression || old.result != row.result ||
                old.resultLatex != row.resultLatex || old.resultDiagnostics != row.resultDiagnostics
        }
        changed.firstOrNull { it.id == preferredId }?.let { return it }
        changed.firstOrNull()?.let { return it }
        val afterKeys = after.map { it.cellKey }.toSet()
        val removedIndex = before.indexOfFirst { it.cellKey !in afterKeys }
        if (removedIndex >= 0) return after.getOrNull(removedIndex.coerceAtMost(after.lastIndex))
        return after.firstOrNull { it.id == preferredId } ?: after.firstOrNull()
    }
}
