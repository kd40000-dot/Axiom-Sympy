package com.vishaltelangre.nerdcalci.cas

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MathicsKernelTest {
    @Test
    fun embeddedKernelEvaluatesAndRetainsDefinitions() {
        val kernel = MathicsKernel(InstrumentationRegistry.getInstrumentation().targetContext)
        assertEquals("42", kernel.evaluate("6*7").getString("result"))
        assertEquals("43", kernel.evaluate("%+1").getString("result"))
        kernel.evaluate("f[x_] := x^3")
        assertEquals("True", kernel.evaluate("Simplify[D[f[x], x] == 3x^2]").getString("result"))
        assertEquals("9", kernel.evaluate("Integrate[x^2, {x, 0, 3}]").getString("result"))
        kernel.reset()
        assertEquals("False", kernel.evaluate("ValueQ[f[2]]").getString("result"))
    }
    @Test
    fun recursionLimitDoesNotCrashProcess() {
        val kernel = MathicsKernel(InstrumentationRegistry.getInstrumentation().targetContext)
        kernel.evaluate("f[x_] := f[x+1]")
        val result = kernel.evaluate("f[0]")
        org.junit.Assert.assertTrue(result.getJSONArray("out").length() > 0)
        assertEquals("4", kernel.evaluate("2+2").getString("result"))
    }
    @Test
    fun solvesInitialAndBoundaryConditions() {
        val kernel = MathicsKernel(InstrumentationRegistry.getInstrumentation().targetContext)
        val logistic = kernel.evaluate("s = DSolve[{B'[t] == r B[t] (1-B[t]/100), B[0] == 10}, B[t], t]")
        assertEquals(logistic.toString(), 0, logistic.getJSONArray("out").length())
        org.junit.Assert.assertFalse(logistic.isNull("latex"))
        assertEquals("True", kernel.evaluate("Simplify[(B[t] /. s[[1]]) == 100/(1+9 Exp[-r t])]").getString("result"))
        assertEquals("10", kernel.evaluate("Simplify[B[t] /. s[[1]] /. t->0]").getString("result"))
        kernel.evaluate("q = DSolve[{y''[x] == 0, y[0] == 2, y'[0] == 3},y[x],x]")
        assertEquals("True", kernel.evaluate("Simplify[(y[x] /. q[[1]]) == 2+3x]").getString("result"))
        kernel.evaluate("b = DSolve[{y''[x] == 0, y[0] == 1, y[2] == 5},y,x]")
        assertEquals("7", kernel.evaluate("Simplify[(y /. b[[1]])[3]]").getString("result"))
    }

    @Test
    fun solvesCoupledSystem() {
        val kernel = MathicsKernel(InstrumentationRegistry.getInstrumentation().targetContext)
        val result = kernel.evaluate("s = DSolve[{u'[t] == v[t], v'[t] == -u[t], u[0] == 1, v[0] == 0}, {u[t],v[t]},t]")
        assertEquals(result.toString(), 0, result.getJSONArray("out").length())
        assertEquals("True", kernel.evaluate("Simplify[(u[t] /. s[[1]]) == Cos[t]]").getString("result"))
        assertEquals("True", kernel.evaluate("Simplify[(v[t] /. s[[1]]) == -Sin[t]]").getString("result"))
    }
}
