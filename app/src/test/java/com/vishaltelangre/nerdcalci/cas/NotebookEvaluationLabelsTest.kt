package com.vishaltelangre.nerdcalci.cas

import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NotebookEvaluationLabelsTest {
    private val a = LineEntity(id = 1, fileId = 1, sortOrder = 0, expression = "a=3", result = "3")
    private val b = LineEntity(id = 2, fileId = 1, sortOrder = 1, expression = "a^2", result = "9")
    private val rows = listOf(a, b)
    private val initial = NotebookEvaluationLabels.afterRun(emptyMap(), rows,
        mapOf(a.cellKey to KernelEvaluationLabel(1, true), b.cellKey to KernelEvaluationLabel(2, true)),
        null, false)

    @Test fun kernelNumberIsNotInferredFromOutputOrPosition() {
        assertNull(KernelEvaluationLabel.fromResponse(JSONObject().put("line", 9).put("result", "3")))
        assertNull(KernelEvaluationLabel.fromResponse(JSONObject().put("evaluation_line", JSONObject.NULL)))
        assertEquals(KernelEvaluationLabel(7, false),
            KernelEvaluationLabel.fromResponse(JSONObject().put("evaluation_line", 7).put("result", JSONObject.NULL)))
        assertEquals(KernelEvaluationLabel(17, true),
            KernelEvaluationLabel.fromResponse(JSONObject().put("evaluation_line", 17).put("result", "3")))
    }

    @Test fun rerunningOneCellRetainsOtherEvaluationNumbers() {
        val edited = a.copy(expression = "a=4", result = "4", version = 1)
        val refreshed = NotebookEvaluationLabels.afterRun(initial, listOf(edited, b),
            mapOf(a.cellKey to KernelEvaluationLabel(3, true)), 1, false)
        assertEquals(3L, refreshed[a.cellKey]!!.kernel.number)
        assertEquals(2L, refreshed[b.cellKey]!!.kernel.number)
        assertTrue(refreshed[b.cellKey]!!.matches(b))
    }

    @Test fun editingRemovesLabelButReorderingDoesNot() {
        assertFalse(initial[a.cellKey]!!.matches(a.copy(expression = "a=4")))
        assertTrue(initial[a.cellKey]!!.matches(a.copy(sortOrder = 4)))
        val retained = NotebookEvaluationLabels.retainMatching(initial, listOf(a.copy(expression = "a=4"), b))
        assertEquals(setOf(b.cellKey), retained.keys)
    }

    @Test fun resetClearsOldLabelsAndParseFailureDoesNotReuseNumber() {
        assertTrue(NotebookEvaluationLabels.afterRun(initial, rows, emptyMap(), null, true).isEmpty())
        val failed = NotebookEvaluationLabels.afterRun(initial, rows, emptyMap(), 1, false)
        assertEquals(setOf(b.cellKey), failed.keys)
    }

    @Test fun reusedHistorySlotDoesNotLabelTwoCells() {
        val reused = NotebookEvaluationLabels.afterRun(initial, rows,
            mapOf(a.cellKey to KernelEvaluationLabel(2, true)), 1, false)
        assertEquals(setOf(a.cellKey), reused.keys)
    }

    @Test fun historyRestoresOnlyExactEvaluatedRevisionsAndNeverReusedSlots() {
        val archive = NotebookEvaluationLabels.recordHistory(emptyList(), rows,
            mapOf(a.cellKey to KernelEvaluationLabel(1, true), b.cellKey to KernelEvaluationLabel(2, true)))
        val edited = a.copy(expression = "a=4", result = "", version = 1)
        val before = listOf(edited, b)
        val visible = initial - a.cellKey
        val restored = NotebookEvaluationLabels.restoreHistory(visible, archive, before, rows)
        assertEquals(1L, restored[a.cellKey]!!.kernel.number)
        assertEquals(2L, restored[b.cellKey]!!.kernel.number)
        val reused = NotebookEvaluationLabels.recordHistory(archive, before,
            mapOf(edited.cellKey to KernelEvaluationLabel(1, false)))
        assertFalse(NotebookEvaluationLabels.restoreHistory(visible, reused, before, rows).containsKey(a.cellKey))
        assertFalse(NotebookEvaluationLabels.restoreHistory(visible, emptyList(), before, rows).containsKey(a.cellKey))
    }

    @Test fun historyDoesNotInventLabelsForUnchangedUnlabelledRows() {
        val archive = NotebookEvaluationLabels.recordHistory(emptyList(), rows,
            mapOf(a.cellKey to KernelEvaluationLabel(1, true)))
        assertTrue(NotebookEvaluationLabels.restoreHistory(emptyMap(), archive, rows, rows).isEmpty())
    }
}
