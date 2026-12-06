package com.vishaltelangre.nerdcalci.ui.calculator

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
                .takeIf { it.intrinsicWidth in 1..8192 && it.intrinsicHeight in 1..2048 &&
                    it.intrinsicWidth.toLong() * it.intrinsicHeight <= 2_000_000L }
        } catch (e: Exception) {
            Log.w("AxiomLatex", "Formula parsing failed; using text", e)
            null
        } catch (e: StackOverflowError) {
            Log.w("AxiomLatex", "Formula nesting exceeded renderer stack; using text", e)
            null
        }
    }

    /** Draw using a bounded software canvas before Compose layout/drawing. */
    fun render(context: Context, latex: String?, sizePx: Float, color: Int): Bitmap? {
        var bitmap: Bitmap? = null
        return try {
            val drawable = create(context, latex, sizePx, color) ?: return null
            val target = Bitmap.createBitmap(drawable.intrinsicWidth, drawable.intrinsicHeight, Bitmap.Config.ARGB_8888)
            bitmap = target
            drawable.setBounds(0, 0, target.width, target.height)
            drawable.draw(android.graphics.Canvas(target))
            target
        } catch (e: Exception) {
            bitmap?.recycle()
            Log.w("AxiomLatex", "Formula drawing failed; using text", e)
            null
        } catch (e: StackOverflowError) {
            bitmap?.recycle()
            Log.w("AxiomLatex", "Formula drawing exceeded stack; using text", e)
            null
        } catch (e: OutOfMemoryError) {
            bitmap?.recycle()
            Log.w("AxiomLatex", "Formula exceeds available memory; using text", e)
            null
        }
    }
}

@Composable
internal fun SymbolicOutput(line: LineEntity, fontSize: Float, enabled: Boolean, isLatestRun: Boolean = false, onCopy: (String) -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val color = MaterialTheme.colorScheme.onSurface
    val sizePx = with(density) { (fontSize + 2f).sp.toPx() }
    val bitmap = remember(line.resultLatex, sizePx, color, context) {
        SymbolicLatexRenderer.render(context, line.resultLatex, sizePx, color.toArgb())?.asImageBitmap()
    }
    Column(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, onClickLabel = "Copy result") { onCopy(line.result) }
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            if (isLatestRun) "Last run" else "Earlier result · rerun to refresh",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        if (bitmap != null) {
            val width = with(density) { bitmap.width.toDp() }
            val height = with(density) { bitmap.height.toDp() }
            Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState(), enabled = enabled)) {
                Image(bitmap = bitmap, contentDescription = line.result, modifier = Modifier.size(width, height))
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
