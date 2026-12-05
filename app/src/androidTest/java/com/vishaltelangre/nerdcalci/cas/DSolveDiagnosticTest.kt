package com.vishaltelangre.nerdcalci.cas

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.util.Log
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DSolveDiagnosticTest {
    private fun kernel() = MathicsKernel(InstrumentationRegistry.getInstrumentation().targetContext)
    private fun evaluate(kernel: MathicsKernel, expression: String): String {
        Log.i("AxiomRegression", "START $expression")
        val response = kernel.evaluate(expression)
        Log.i("AxiomRegression", "RESULT $response")
        return response.getString("result")
    }
    private fun solved(): MathicsKernel {
        val kernel = kernel()
        evaluate(kernel, "s = DSolve[{u'[t] == v[t], v'[t] == -u[t], u[0] == 1, v[0] == 0}, {u[t],v[t]}, t]")
        assertEquals("True", evaluate(kernel, "Context[t] === \"Global`\""))
        assertEquals("True", evaluate(kernel, "Context[u] === \"Global`\""))
        return kernel
    }
    @Test fun replacement() {
        val kernel = solved()
        evaluate(kernel, "u[t] /. s[[1]]")
        assertEquals("True", evaluate(kernel, "(u[t] /. s[[1]]) === Cos[t]"))
    }
    @Test fun equality() {
        assertEquals("True", evaluate(solved(), "(u[t] /. s[[1]]) == Cos[t]"))
    }
    @Test fun simplify() {
        assertEquals("True", evaluate(solved(), "Simplify[(u[t] /. s[[1]]) == Cos[t]]"))
    }
    @Test fun plainSimplify() {
        assertEquals("True", evaluate(kernel(), "Simplify[Cos[t] == Cos[t]]"))
    }
}
