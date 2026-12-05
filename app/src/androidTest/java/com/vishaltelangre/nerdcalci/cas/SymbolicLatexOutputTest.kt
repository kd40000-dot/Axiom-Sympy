package com.vishaltelangre.nerdcalci.cas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.vishaltelangre.nerdcalci.data.local.AppDatabase
import com.vishaltelangre.nerdcalci.data.local.DatabaseMigrations
import com.vishaltelangre.nerdcalci.ui.calculator.SymbolicLatexRenderer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SymbolicLatexOutputTest {
    @get:Rule val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java, listOf(), FrameworkSQLiteOpenHelperFactory()
    )

    @Test fun renderActualMathicsFraction() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val response = MathicsKernel(context).evaluate("1/2")
        val latex = response.getString("latex")
        assertTrue(latex.contains("\\frac"))
        val drawable = SymbolicLatexRenderer.create(context, latex, 48f, Color.WHITE)
        assertNotNull(drawable)
        val d = drawable!!
        val bitmap = Bitmap.createBitmap(d.intrinsicWidth, d.intrinsicHeight, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, bitmap.width, bitmap.height)
        d.draw(Canvas(bitmap))
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        assertTrue(pixels.any { Color.alpha(it) > 0 })
        bitmap.recycle()
        assertNull(SymbolicLatexRenderer.create(context, "\\includegraphics{anything}", 48f, Color.WHITE))
    }

    @Test fun reportedLogisticNotebookEvaluatesAndRenders() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val kernel = MathicsKernel(context)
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
            android.util.Log.i("AxiomRegression", "Running reported notebook line ${index + 1}")
            val response = kernel.evaluate(expression)
            assertTrue(response.has("result"))
            assertTrue(response.has("latex"))
            if (!response.isNull("latex")) {
                val bitmap = SymbolicLatexRenderer.render(context, response.getString("latex"), 60f, Color.WHITE)
                android.util.Log.i("AxiomRegression", "Line ${index + 1}: ${if (bitmap != null) "rendered" else "plain text fallback"}")
                bitmap?.recycle()
            }
        }
        assertEquals("4", kernel.evaluate("2+2").getString("result"))
    }

    @Test fun upgradeExistingNotebookWithoutLosingResults() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "axiom-migration-10-11"
        context.deleteDatabase(name)
        helper.createDatabase(name, 10).apply {
            execSQL("INSERT INTO files (id,name,lastModified,createdAt,isPinned,isLocked,syncId,isTemporary,isGlobal,tags) VALUES (1,'Notebook',0,0,0,0,'test-id',0,0,'')")
            execSQL("INSERT INTO lines (id,fileId,sortOrder,expression,result,version) VALUES (1,1,0,'1/2','1 / 2',0)")
            close()
        }
        val room = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*DatabaseMigrations.ALL_MIGRATIONS).build()
        try {
            val db = room.openHelper.writableDatabase
            db.query("SELECT expression,result,resultLatex,resultDiagnostics FROM lines WHERE id=1").use {
                assertTrue(it.moveToFirst())
                assertEquals("1/2", it.getString(0))
                assertEquals("1 / 2", it.getString(1))
                assertTrue(it.isNull(2))
                assertTrue(it.isNull(3))
            }
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }
}
