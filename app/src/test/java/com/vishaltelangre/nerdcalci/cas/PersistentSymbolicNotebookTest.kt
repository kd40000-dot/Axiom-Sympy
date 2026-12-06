package com.vishaltelangre.nerdcalci.cas

import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PersistentSymbolicNotebookTest {
    private var starts = 0
    private var calls = 0
    private var shouldFail = false

    private fun factory(): (String) -> JSONObject {
        starts++
        var step = 0
        return { input ->
            calls++
            if (shouldFail) error("test failure")
            JSONObject().put("result", "${++step}:$input")
        }
    }

    private fun lines(vararg expressions: String) = expressions.mapIndexed { i, input ->
        LineEntity(id = i.toLong() + 1, fileId = 1, sortOrder = i, expression = input)
    }

    @Test fun explicitWholeNotebookRunReevaluatesEveryNonblankCell() {
        val notebook = PersistentSymbolicNotebook(::factory)
        val original = lines("a", "", "b")
        assertEquals(listOf("1:a", "", "2:b"), notebook.run(original, forceAll = true).map { it.result })
        assertEquals(listOf("3:a", "", "4:b"), notebook.run(original, forceAll = true).map { it.result })
        assertEquals(1, starts)
        assertEquals(4, calls)
    }

    @Test fun activeCellAlwaysExecutesEvenWhenInputUnchanged() {
        val notebook = PersistentSymbolicNotebook(::factory)
        val original = notebook.run(lines("a", "b"), forceAll = true)
        val first = notebook.run(original, cellId = 2L)
        assertEquals(listOf("1:a", "3:b"), first.map { it.result })
        val second = notebook.run(first, cellId = 2L)
        assertEquals(listOf("1:a", "4:b"), second.map { it.result })
        assertEquals(1, starts)
        assertEquals(4, calls)
    }

    @Test fun selectedCellDoesNotReplayOtherDefinitionsOrTouchBlankRows() {
        val notebook = PersistentSymbolicNotebook(::factory)
        val original = notebook.run(lines("a", "b"), forceAll = true)
        val inserted = LineEntity(id = 3, fileId = 1, sortOrder = 1, expression = "c")
        val blank = LineEntity(id = 4, fileId = 1, sortOrder = 3, expression = "", result = "historical")
        val results = notebook.run(listOf(original.first(), inserted, original.last(), blank), cellId = 3L)
        assertEquals(listOf("1:a", "3:c", "2:b", "historical"), results.map { it.result })
        assertEquals(3, calls)
        assertEquals(1, starts)
    }

    @Test fun resetStartsNewSessionAndRunsAllCells() {
        val notebook = PersistentSymbolicNotebook(::factory)
        val original = lines("a", "b")
        notebook.run(original, forceAll = true)
        assertEquals(listOf("1:a", "2:b"), notebook.run(original, forceRestart = true).map { it.result })
        assertEquals(2, starts)
        assertEquals(4, calls)
    }

    @Test fun failureDropsSession() {
        val notebook = PersistentSymbolicNotebook(::factory)
        notebook.run(lines("a"), forceAll = true)
        shouldFail = true
        try {
            notebook.run(lines("a", "b"), forceAll = true)
            fail("Expected failure")
        } catch (_: IllegalStateException) {}
        shouldFail = false
        assertEquals(listOf("1:a", "2:b"), notebook.run(lines("a", "b"), forceAll = true).map { it.result })
        assertEquals(2, starts)
    }

    @Test fun notebookIsolationAndEviction() {
        val cache = SymbolicNotebookSessions(2)
        val a = cache.get("a", ::factory)
        a.run(lines("a"), forceAll = true)
        val b = cache.get("b", ::factory)
        assertEquals(listOf("1:b"), b.run(lines("b"), forceAll = true).map { it.result })
        assertSame(a, cache.get("a", ::factory))
        cache.get("c", ::factory)
        assertEquals(setOf("a", "c"), cache.retainedKeys())
        assertNotSame(b, cache.get("b", ::factory))
    }
}
