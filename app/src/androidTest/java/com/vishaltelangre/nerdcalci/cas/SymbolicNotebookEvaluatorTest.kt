package com.vishaltelangre.nerdcalci.cas

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SymbolicNotebookEvaluatorTest {
    @Test
    fun notebookEvaluatesInOrderAndRetainsIdentity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val kernel = MathicsKernel(context)
        val lines = listOf("a = 3", "", "a^2", "% + 1").mapIndexed { i, input ->
            LineEntity(id = (i + 1).toLong(), fileId = 42, sortOrder = i, expression = input)
        }
        val results = SymbolicNotebookEvaluator.evaluate(lines, kernel::evaluate)
        assertEquals(listOf("3", "", "9", "10"), results.map { it.result })
        assertEquals(lines.map { it.id }, results.map { it.id })
        assertEquals(lines.map { it.expression }, results.map { it.expression })
    }
}
