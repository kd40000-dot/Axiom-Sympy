package com.vishaltelangre.nerdcalci.cas

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import org.junit.Assert.assertEquals
import android.os.SystemClock
import android.util.Log
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SymbolicNotebookEvaluatorTest {
    @Test
    fun notebookEvaluatesInOrderAndRetainsIdentity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        var starts = 0
        val notebook = PersistentSymbolicNotebook {
            starts++
            val kernel = MathicsKernel(context)
            kernel::evaluate
        }
        val lines = listOf("a = 3", "", "a^2", "% + 1").mapIndexed { i, input ->
            LineEntity(id = (i + 1).toLong(), fileId = 42, sortOrder = i, expression = input)
        }
        val start = SystemClock.elapsedRealtime()
        val results = notebook.run(lines, forceAll = true)
        val initialMs = SystemClock.elapsedRealtime() - start
        assertEquals(listOf("3", "", "9", "10"), results.map { it.result })
        org.junit.Assert.assertNotNull(results.first().resultLatex)
        org.junit.Assert.assertNull(results[1].resultLatex)
        assertEquals(lines.map { it.id }, results.map { it.id })
        assertEquals(lines.map { it.expression }, results.map { it.expression })
        assertEquals(lines.map { it.cellKey }, results.map { it.cellKey })
        val appended = results + LineEntity(id = 5, fileId = 42, sortOrder = 4, expression = "% + a")
        val warmStart = SystemClock.elapsedRealtime()
        val incremental = notebook.run(appended, cellId = 5L)
        assertEquals("13", incremental.last().result)
        assertEquals(results, incremental.dropLast(1))
        assertEquals(results.first().resultLatex, incremental.first().resultLatex)
        val appendMs = SystemClock.elapsedRealtime() - warmStart
        assertEquals(1, starts)
        val edited = incremental.toMutableList().apply { this[0] = this[0].copy(expression = "a = 4") }
        val editedResult = notebook.run(edited, cellId = 1L)
        assertEquals("4", editedResult.first().result)
        assertEquals("13", editedResult.last().result)
        assertEquals(incremental.drop(1), editedResult.drop(1))
        assertEquals(1, starts)
        // Re-evaluate one historical cell against the new live definition.
        assertEquals("16", notebook.run(editedResult, cellId = 3L)[2].result)
        assertEquals(1, starts)
        assertEquals("21", notebook.run(edited, forceRestart = true).last().result)
        assertEquals(2, starts)
        Log.i("AxiomTiming", "Notebook: initial=$initialMs ms append=$appendMs ms")
    }
}
