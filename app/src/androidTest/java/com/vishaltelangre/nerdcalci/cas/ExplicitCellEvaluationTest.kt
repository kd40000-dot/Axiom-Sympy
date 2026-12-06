package com.vishaltelangre.nerdcalci.cas

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExplicitCellEvaluationTest {
    @Test fun reevaluateUnchangedCallAfterChangingDefinition() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val notebook = PersistentSymbolicNotebook {
            val kernel = MathicsKernel(context)
            kernel::evaluate
        }
        val definition = LineEntity(id = 1, fileId = 1, sortOrder = 0, expression = "f[x_] := x")
        val call = LineEntity(id = 2, fileId = 1, sortOrder = 1, expression = "f[3]")
        val initial = notebook.run(listOf(definition, call), forceAll = true)
        assertEquals("3", initial[1].result)
        val edited = initial.toMutableList()
        edited[0] = edited[0].copy(expression = "f[x_] := x+1")
        val redefined = notebook.run(edited, cellId = 1)
        assertEquals("3", redefined[1].result) // historical output stays visible
        val refreshed = notebook.run(redefined, cellId = 2)
        assertEquals("4", refreshed[1].result)
        assertEquals("4", notebook.run(refreshed, forceAll = true)[1].result)
    }

    @Test fun explicitExecutionRepeatsSideEffectsButNotOtherCells() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val notebook = PersistentSymbolicNotebook {
            val kernel = MathicsKernel(context)
            kernel::evaluate
        }
        val rows = listOf(
            LineEntity(id = 1, fileId = 1, sortOrder = 0, expression = "n = 0"),
            LineEntity(id = 2, fileId = 1, sortOrder = 1, expression = "n = n + 1")
        )
        val first = notebook.run(rows, forceAll = true)
        assertEquals("1", first[1].result)
        val second = notebook.run(first, cellId = 2)
        assertEquals("2", second[1].result)
        assertEquals("0", second[0].result)
        assertEquals("3", notebook.run(second, cellId = 2)[1].result)
        assertEquals("1", notebook.run(second, forceRestart = true)[1].result)
    }

    @Test fun labelsFollowRealHistoryIncludingSuppressedOutputAndReset() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val notebook = PersistentSymbolicNotebook {
            val kernel = MathicsKernel(context)
            kernel::evaluate
        }
        val a = LineEntity(id = 1, fileId = 1, sortOrder = 0, expression = "6*7")
        val b = LineEntity(id = 2, fileId = 1, sortOrder = 1, expression = "a=3;")
        val initial = notebook.run(listOf(a, b), forceAll = true)
        val n = notebook.lastEvaluations[a.cellKey]!!.number
        assertEquals(KernelEvaluationLabel(n, true), notebook.lastEvaluations[a.cellKey])
        assertEquals(KernelEvaluationLabel(n + 1, false), notebook.lastEvaluations[b.cellKey])
        val history = initial[1].copy(expression = "Out[$n]")
        val refreshed = notebook.run(listOf(initial[0], history), cellId = 2)
        assertEquals("42", refreshed[1].result)
        assertEquals(KernelEvaluationLabel(n + 2, true), notebook.lastEvaluations[b.cellKey])
        assertFalse(notebook.lastEvaluations.containsKey(a.cellKey))
        notebook.run(listOf(a, b), forceRestart = true)
        assertEquals(n, notebook.lastEvaluations[a.cellKey]!!.number)
    }
}
