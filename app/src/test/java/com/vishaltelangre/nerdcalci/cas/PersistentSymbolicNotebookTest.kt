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

    @Test fun appendAndBlankRowsReuseSession() {
        val notebook = PersistentSymbolicNotebook(::factory)
        assertEquals(listOf("1:a", ""), notebook.run(lines("a", "")).map { it.result })
        assertEquals(listOf("1:a", "", "2:b"), notebook.run(lines("a", "", "b")).map { it.result })
        assertEquals(1, starts)
        assertEquals(2, calls)
        notebook.run(lines("a", "", "b"))
        assertEquals(2, calls)
    }

    @Test fun editDeleteAndExplicitResetHaveInteractiveSemantics() {
        val notebook = PersistentSymbolicNotebook(::factory)
        val original = lines("a", "b")
        notebook.run(original)
        val edited = original.map { if (it.id == 1L) it.copy(expression = "c") else it }
        assertEquals(listOf("3:c", "2:b"), notebook.run(edited).map { it.result })
        assertEquals(listOf("2:b"), notebook.run(listOf(edited.last())).map { it.result })
        assertEquals(1, starts)
        assertEquals(3, calls)
        assertEquals("4:b", notebook.run(listOf(edited.last()), cellId = 2L).single().result)
        assertEquals("5:b", notebook.run(listOf(edited.last()), forceAll = true).single().result)
        assertEquals("1:b", notebook.run(listOf(edited.last()), forceRestart = true).single().result)
        assertEquals(2, starts)
        assertEquals(6, calls)
    }

    @Test fun insertionDoesNotReplayUnchangedCells() {
        val notebook = PersistentSymbolicNotebook(::factory)
        val original = lines("a", "b")
        notebook.run(original)
        val inserted = original.first().copy(id = 3L, expression = "c")
        val results = notebook.run(listOf(original.first(), inserted, original.last()))
        assertEquals(listOf("1:a", "3:c", "2:b"), results.map { it.result })
        assertEquals(1, starts)
        assertEquals(3, calls)
    }

    @Test fun failureDropsSession() {
        val notebook = PersistentSymbolicNotebook(::factory)
        notebook.run(lines("a"))
        shouldFail = true
        try {
            notebook.run(lines("a", "b"))
            fail("Expected failure")
        } catch (_: IllegalStateException) {}
        shouldFail = false
        assertEquals(listOf("1:a", "2:b"), notebook.run(lines("a", "b")).map { it.result })
        assertEquals(2, starts)
    }

    @Test fun notebookIsolationAndEviction() {
        val cache = SymbolicNotebookSessions(2)
        val a = cache.get("a", ::factory)
        a.run(lines("a"))
        val b = cache.get("b", ::factory)
        assertEquals(listOf("1:b"), b.run(lines("b")).map { it.result })
        assertSame(a, cache.get("a", ::factory))
        cache.get("c", ::factory)
        assertNotSame(b, cache.get("b", ::factory))
    }
}
