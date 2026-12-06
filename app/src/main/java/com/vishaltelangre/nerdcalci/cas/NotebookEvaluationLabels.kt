package com.vishaltelangre.nerdcalci.cas

import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import org.json.JSONObject

/** The real Mathics evaluation number, not a document position or a freshness claim. */
data class KernelEvaluationLabel(val number: Long, val hasOutput: Boolean) {
    companion object {
        fun fromResponse(response: JSONObject): KernelEvaluationLabel? {
            // A parse error or comment-only cell has no evaluation_line. Mathics'
            // ordinary "line" field alone is insufficient in those cases.
            val raw = response.opt("evaluation_line") as? Number ?: return null
            val number = raw.toLong()
            if (raw.toDouble() != number.toDouble()) return null
            val hasOutput = !response.isNull("result") && response.optString("result").isNotBlank()
            return KernelEvaluationLabel(number, hasOutput)
        }
    }
}

/** In-memory binding to an exact evaluated cell revision. Reordering is harmless. */
data class CellEvaluationLabel(val kernel: KernelEvaluationLabel, val row: LineEntity) {
    fun matches(current: LineEntity): Boolean =
        row.copy(id = current.id, sortOrder = current.sortOrder) == current
}

/** Pure merge policy. Labels belong to a live session, never to a saved archive. */
object NotebookEvaluationLabels {
    fun retainMatching(
        previous: Map<String, CellEvaluationLabel>, lines: List<LineEntity>
    ): Map<String, CellEvaluationLabel> =
        lines.mapNotNull { line ->
            previous[line.cellKey]?.takeIf { it.matches(line) }?.let { line.cellKey to it }
        }.toMap()

    fun afterRun(
        previous: Map<String, CellEvaluationLabel>,
        lines: List<LineEntity>,
        evaluated: Map<String, KernelEvaluationLabel>,
        targetCellId: Long?,
        reset: Boolean
    ): Map<String, CellEvaluationLabel> {
        val retained = if (reset) linkedMapOf() else retainMatching(previous, lines)
            .filterKeys { key -> targetCellId != null && lines.any { it.cellKey == key && it.id != targetCellId } }
            .toMutableMap()
        val byKey = lines.associateBy { it.cellKey }
        for ((key, label) in evaluated) {
            val row = byKey[key] ?: continue
            // Users can assign $Line manually. Do not retain two labels for the
            // same history slot after a later evaluation reuses that slot.
            retained.entries.removeAll { it.value.kernel.number == label.number }
            retained[key] = CellEvaluationLabel(label, row)
        }
        return retained.toMap()
    }
}
