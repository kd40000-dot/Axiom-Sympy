package com.vishaltelangre.nerdcalci.cas

import android.content.Context
import android.util.Log
import android.os.SystemClock
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import org.json.JSONObject

/**
 * One stateful Mathics session. Call from a background worker; do not evaluate
 * imported notebooks automatically. This is not a sandbox for untrusted code.
 */
class MathicsKernel(context: Context) {
    private val session: PyObject = synchronized(runtimeLock) {
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(context.applicationContext))
        }
        Python.getInstance().getModule("axiom_kernel").callAttr("Kernel")
    }

    fun evaluate(expression: String): JSONObject = evaluateFormatted(expression, true)

    /** Diagnostic entry point: use the original text-only Mathics evaluation. */
    fun evaluateText(expression: String): JSONObject = evaluateFormatted(expression, false)

    @Synchronized
    private fun evaluateFormatted(expression: String, includeLatex: Boolean): JSONObject {
        val started = SystemClock.elapsedRealtime()
        Log.d("AxiomKernel", "Evaluation started (input length=${expression.length}, latex=$includeLatex)")
        try {
            return JSONObject(session.callAttr("evaluate", expression, includeLatex).toString()).also {
                Log.d("AxiomKernel", "Evaluation completed in ${SystemClock.elapsedRealtime() - started} ms (output length=${it.optString("result").length}, latex length=${it.optString("latex").length})")
            }
        } catch (e: Exception) {
            Log.e("AxiomKernel", "Evaluation failed", e)
            throw e
        }
    }

    @Synchronized
    fun workerInfo(): JSONObject = JSONObject(session.callAttr("worker_info").toString())

    @Synchronized
    fun reset() {
        session.callAttr("reset")
    }

    private companion object {
        val runtimeLock = Any()
    }
}
