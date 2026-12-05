package com.vishaltelangre.nerdcalci.cas

import android.content.Context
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

    @Synchronized
    fun evaluate(expression: String): JSONObject =
        JSONObject(session.callAttr("evaluate", expression).toString())

    @Synchronized
    fun reset() {
        session.callAttr("reset")
    }

    private companion object {
        val runtimeLock = Any()
    }
}
