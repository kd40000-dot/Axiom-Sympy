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
}
