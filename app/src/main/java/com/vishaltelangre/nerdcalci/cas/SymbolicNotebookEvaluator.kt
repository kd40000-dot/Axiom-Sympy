package com.vishaltelangre.nerdcalci.cas

import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import org.json.JSONObject

/** A run replays the native notebook in order using one supplied kernel. */
object SymbolicNotebookEvaluator {
    fun evaluate(lines: List<LineEntity>, execute: (String) -> JSONObject): List<LineEntity> =
        lines.map { line ->
            if (line.expression.isBlank()) return@map line.copy(result = "", resultLatex = null, resultDiagnostics = null)
            val response = execute(line.expression)
            val output = if (response.isNull("result")) "" else response.optString("result")
            val messages = response.optJSONArray("out")
            val diagnostics = (0 until (messages?.length() ?: 0)).mapNotNull { i ->
                messages?.optJSONObject(i)?.optString("text")?.takeIf { it.isNotBlank() }
            }
            line.copy(
                result = (listOf(output).filter { it.isNotBlank() } + diagnostics).joinToString("\n"),
                resultLatex = response.optString("latex", "").takeIf { !response.isNull("latex") && it.isNotBlank() && output.isNotBlank() },
                resultDiagnostics = diagnostics.joinToString("\n").takeIf { it.isNotBlank() }
            )
        }
}
