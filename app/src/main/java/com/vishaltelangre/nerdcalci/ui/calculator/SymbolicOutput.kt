package com.vishaltelangre.nerdcalci.ui.calculator

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import ru.noties.jlatexmath.JLatexMathAndroid
import ru.noties.jlatexmath.JLatexMathDrawable

/** Local native renderer. Treat imported output as data, not a document/program. */
object SymbolicLatexRenderer {
    private val forbidden = Regex("""\\(?:includegraphics|input|include|openin|openout|write|read|special|usepackage|newcommand|renewcommand|providecommand|def|gdef|edef|xdef|let|csname|catcode|newenvironment|renewenvironment|href|url)\b""",
        RegexOption.IGNORE_CASE)

    fun create(context: Context, latex: String?, sizePx: Float, color: Int): JLatexMathDrawable? {
        var source = latex?.trim()?.takeIf { it.isNotEmpty() && it.length <= 8192 } ?: return null
        source = when {
            source.startsWith("\\[") && source.endsWith("\\]") -> source.substring(2, source.length - 2)
            source.startsWith("\\(") && source.endsWith("\\)") -> source.substring(2, source.length - 2)
            source.startsWith("$$") && source.endsWith("$$") && source.length > 4 -> source.substring(2, source.length - 2)
            source.startsWith("$") && source.endsWith("$") && source.length > 2 -> source.substring(1, source.length - 1)
            else -> source
        }
        if (forbidden.containsMatchIn(source)) return null
        return try {
            JLatexMathAndroid.init(context.applicationContext)
            JLatexMathDrawable.builder(source)
                .textSize(sizePx)
                .color(color)
                .align(JLatexMathDrawable.ALIGN_LEFT)
                .fitCanvas(false)
                .build()
                .takeIf { it.intrinsicWidth in 1..16384 && it.intrinsicHeight in 1..4096 }
        } catch (_: Exception) {
            null
        }
    }
}

@Composable
internal fun SymbolicOutput(line: LineEntity, fontSize: Float, enabled: Boolean, onCopy: (String) -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val color = MaterialTheme.colorScheme.onSurface
    val sizePx = with(density) { (fontSize + 2f).sp.toPx() }
    val drawable = remember(line.resultLatex, sizePx, color, context) {
        SymbolicLatexRenderer.create(context, line.resultLatex, sizePx, color.toArgb())
    }
    Column(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, onClickLabel = "Copy result") { onCopy(line.result) }
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        if (drawable != null) {
            val width = with(density) { drawable.intrinsicWidth.toDp() }
            val height = with(density) { drawable.intrinsicHeight.toDp() }
            Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState(), enabled = enabled)) {
                Canvas(Modifier.size(width, height).semantics { contentDescription = line.result }) {
                    drawIntoCanvas {
                        drawable.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                        drawable.draw(it.nativeCanvas)
                    }
                }
            }
            line.resultDiagnostics?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            }
        } else {
            // Diagnostics, old notebooks and unsupported formulas are still readable.
            Text(line.result, color = color, fontSize = fontSize.sp)
        }
    }
}
