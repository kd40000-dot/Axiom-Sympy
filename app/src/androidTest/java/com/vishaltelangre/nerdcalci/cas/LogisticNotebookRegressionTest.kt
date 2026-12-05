package com.vishaltelangre.nerdcalci.cas

import android.graphics.Color
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vishaltelangre.nerdcalci.ui.calculator.SymbolicLatexRenderer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Each method is launched by CI in a fresh Android process. If native code
 * terminates one process, the other modes still run independently.
 */
@RunWith(AndroidJUnit4::class)
class LogisticNotebookRegressionTest {
    @Test fun textOnly() = runNotebook(includeLatex = false, renderLatex = false)

    @Test fun generateLatex() = runNotebook(includeLatex = true, renderLatex = false)

    @Test fun renderLatex() = runNotebook(includeLatex = true, renderLatex = true)

    private fun runNotebook(includeLatex: Boolean, renderLatex: Boolean) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        Log.i("AxiomRegression", "Creating kernel (latex=$includeLatex, render=$renderLatex)")
        val kernel = MathicsKernel(context)
        val worker = kernel.workerInfo()
        Log.i("AxiomRegression", "Python worker: $worker")
        val expressions = listOf(
            "clear[\"Global\"]",
            "(* K = 100 *)",
            "(* B0 = 10 *)",
            "B1 = 26.948745",
            "eq = D[B[t],t] == r B[t] (1-B[t]/K)",
            "B[t_]=DSolve[ eq, B[t], t][[1]][[1]][[2]]",
            "sol=B[2] /. {K->100, C[1]->10}",
            "Solve[sol == B1,r]",
        )
        for ((index, expression) in expressions.withIndex()) {
            val line = index + 1
            Log.i("AxiomRegression", "Line $line: evaluation starting")
            val response = if (includeLatex) kernel.evaluate(expression) else kernel.evaluateText(expression)
            assertTrue(response.has("result"))
            assertTrue(response.has("latex"))
            Log.i("AxiomRegression", "Line $line: evaluation returned: ${response.optString("result").take(500)}")
            if (!includeLatex) assertTrue(response.isNull("latex"))
            if (renderLatex && !response.isNull("latex")) {
                Log.i("AxiomRegression", "Line $line: rendering starting")
                val bitmap = SymbolicLatexRenderer.render(context, response.getString("latex"), 60f, Color.WHITE)
                Log.i("AxiomRegression", "Line $line: ${if (bitmap != null) "rendered" else "plain text fallback"}")
                bitmap?.recycle()
            }
        }
        assertEquals("4", if (includeLatex) kernel.evaluate("2+2").getString("result")
            else kernel.evaluateText("2+2").getString("result"))
        assertEquals(worker.getLong("thread"), kernel.workerInfo().getLong("thread"))
        Log.i("AxiomRegression", "Notebook finished; kernel remains responsive")
    }
}
