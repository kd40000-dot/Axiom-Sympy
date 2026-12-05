package com.vishaltelangre.nerdcalci.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlinx.coroutines.runBlocking

@RunWith(AndroidJUnit4::class)
class NotebookModeMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "notebook-mode-migration-test"
    @get:Rule val helper = MigrationTestHelper(
        instrumentation, AppDatabase::class.java, listOf(), FrameworkSQLiteOpenHelperFactory()
    )

    @Test fun migrateExistingNotebookModesAndPreserveCells() = runBlocking {
        val prefs = context.getSharedPreferences("nerdcalci_prefs", 0)
        val old = prefs.getStringSet("axiom.symbolicNotebooks", null)?.toSet()
        context.deleteDatabase(name)
        try {
            helper.createDatabase(name, 11).apply {
                execSQL("INSERT INTO files (id,name,lastModified,createdAt,isPinned,isLocked,syncId,isTemporary,isGlobal,tags) VALUES (1,'Symbolic',456,123,1,0,'sym',0,0,'physics'),(2,'Numeric',456,123,0,0,'num',0,0,''),(3,'Global',456,123,0,0,'global',0,1,'')")
                execSQL("INSERT INTO lines (id,fileId,sortOrder,expression,result,version,resultLatex,resultDiagnostics) VALUES (7,1,0,'1/2','1 / 2',9,'latex','diagnostic')")
                close()
            }
            assertTrue(prefs.edit().putStringSet("axiom.symbolicNotebooks", setOf("sym", "global", "missing")).commit())
            val db = NotebookDatabase.build(context, name)
            try {
                val dao = db.calculatorDao()
                assertTrue(dao.getFileById(1)!!.isSymbolic)
                assertFalse(dao.getFileById(2)!!.isSymbolic)
                assertFalse(dao.getFileById(3)!!.isSymbolic)
                assertEquals("physics", dao.getFileById(1)!!.tags)
                val cell = dao.getLinesForFileSync(1).single()
                assertEquals(7L, cell.id)
                assertEquals("1/2", cell.expression)
                assertEquals("1 / 2", cell.result)
                assertEquals("latex", cell.resultLatex)
                assertEquals("diagnostic", cell.resultDiagnostics)
                assertEquals(9L, cell.version)
                val file = dao.getFileById(1)!!
                dao.changeNotebookEngine(file, false, listOf(cell.copy(result = "0.5", resultLatex = null, resultDiagnostics = null)))
            } finally { db.close() }
            // Stale v11 preferences must never override a subsequent DB edit.
            val reopened = NotebookDatabase.build(context, name)
            try {
                assertFalse(reopened.calculatorDao().getFileById(1)!!.isSymbolic)
                assertEquals("0.5", reopened.calculatorDao().getLinesForFileSync(1).single().result)
            } finally { reopened.close() }
        } finally {
            if (old == null) prefs.edit().remove("axiom.symbolicNotebooks").commit()
            else prefs.edit().putStringSet("axiom.symbolicNotebooks", old).commit()
            context.deleteDatabase(name)
        }
    }
}
