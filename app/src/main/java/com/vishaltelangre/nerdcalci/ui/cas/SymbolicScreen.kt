package com.vishaltelangre.nerdcalci.ui.cas

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.vishaltelangre.nerdcalci.cas.MathicsKernel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Cell(val input: String, val output: String, val diagnostics: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SymbolicScreen(onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var kernel by remember { mutableStateOf<MathicsKernel?>(null) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val cells = remember { mutableStateListOf<Cell>() }
    BackHandler(enabled = busy) { }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Symbolic notebook") },
            navigationIcon = { TextButton(onClick = onBack, enabled = !busy) { Text("Back") } },
            actions = {
                TextButton(onClick = {
                    kernel = null
                    cells.clear()
                    input = ""
                }, enabled = !busy) { Text("Reset") }
            }
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().padding(12.dp)) {
            Text("Mathics3 · Wolfram Language · temporary session",
                style = MaterialTheme.typography.labelMedium)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (cells.isEmpty()) item {
                    Text("Try Integrate[x^2, {x, 0, 3}] or f[x_] := x^3. Definitions persist until reset or exit. Run only trusted expressions.")
                }
                items(cells) { cell ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            SelectionContainer {
                                Column {
                                    Text(cell.input, fontFamily = FontFamily.Monospace)
                                    if (cell.output.isNotBlank()) Text(cell.output,
                                        color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.bodyLarge)
                                    if (cell.diagnostics.isNotBlank()) Text(cell.diagnostics,
                                        color = MaterialTheme.colorScheme.error)
                                }
                            }
                            TextButton(onClick = { input = cell.input }, enabled = !busy) { Text("Reuse input") }
                        }
                    }
                }
            }
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                modifier = Modifier.fillMaxWidth(), enabled = !busy,
                label = { Text("Wolfram Language") }, minLines = 2, maxLines = 5
            )
            Button(
                onClick = {
                    val expression = input.trim()
                    busy = true
                    scope.launch {
                        try {
                            val active = kernel ?: withContext(Dispatchers.IO) { MathicsKernel(context) }
                            kernel = active
                            val result = withContext(Dispatchers.IO) { active.evaluate(expression) }
                            val messages = result.optJSONArray("out")
                            val diagnostics = (0 until (messages?.length() ?: 0)).joinToString("\n") { i ->
                                messages?.optJSONObject(i)?.optString("text").orEmpty()
                            }
                            cells.add(Cell(expression, if (result.isNull("result")) "" else result.optString("result"), diagnostics))
                            input = ""
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            cells.add(Cell(expression, "", e.message ?: "Evaluation failed"))
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && input.isNotBlank(),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) { Text(if (busy) "Evaluating…" else "Evaluate") }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}
