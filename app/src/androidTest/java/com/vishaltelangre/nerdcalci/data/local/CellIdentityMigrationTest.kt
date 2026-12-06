package com.vishaltelangre.nerdcalci.data.local

import android.database.sqlite.SQLiteConstraintException
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vishaltelangre.nerdcalci.data.local.entities.FileEntity
import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CellIdentityMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "cell-identity-migration-test"
    @get:Rule val helper = MigrationTestHelper(
        instrumentation, AppDatabase::class.java, listOf(), FrameworkSQLiteOpenHelperFactory()
    )

    @Test fun migrateAndPreserveIdentityThroughDocumentOperations() = runBlocking {
        context.deleteDatabase(name)
        try {
            helper.createDatabase(name, 12).apply {
                execSQL("INSERT INTO files (id,name,lastModified,createdAt,isPinned,isLocked,syncId,isTemporary,isGlobal,tags,isSymbolic) VALUES (1,'Notebook',456,123,0,0,'sym',0,0,'physics',1)")
                execSQL("INSERT INTO lines (id,fileId,sortOrder,expression,result,version,resultLatex,resultDiagnostics) VALUES (7,1,0,'1/2','1 / 2',9,'latex','diagnostic'),(8,1,1,'2+2','4',2,NULL,NULL)")
                close()
            }
            val db = NotebookDatabase.build(context, name)
            var keys: List<String> = emptyList()
            try {
                val dao = db.calculatorDao()
                val original = dao.getLinesForFileSync(1)
                keys = original.map { it.cellKey }
                assertEquals(2, keys.toSet().size)
                assertTrue(keys.all { it.matches(Regex("[0-9a-f]{32}")) })
                assertEquals(listOf(7L, 8L), original.map { it.id })
                assertEquals("1 / 2", original.first().result)
                assertEquals("latex", original.first().resultLatex)
                assertEquals("diagnostic", original.first().resultDiagnostics)
                assertEquals(9L, original.first().version)
                assertTrue(dao.getFileById(1)!!.isSymbolic)

                val insertedId = dao.moveAndInsertLine(1, 7, LineEntity(fileId = 1, sortOrder = 0, expression = "x"))
                val inserted = dao.getLineById(insertedId)!!
                assertFalse(inserted.cellKey in keys)
                dao.updateLine(original.first().copy(expression = "1/3", version = 10))
                dao.deleteAndNormalize(dao.getLineById(8)!!)
                dao.restoreLines(1, original)
                val restored = dao.getLinesForFileSync(1)
                assertEquals(keys, restored.map { it.cellKey })
                assertEquals(7L, restored.first().id)
                assertEquals(original.map { it.expression }, restored.map { it.expression })

                val copy = dao.duplicateFile(1, System.currentTimeMillis())!!
                val copyCells = dao.getLinesForFileSync(copy)
                assertTrue(copyCells.map { it.cellKey }.toSet().intersect(keys.toSet()).isEmpty())
                assertEquals(original.map { it.result }, copyCells.map { it.result })

                // A colliding portable ID must fail atomically, not delete the original.
                val other = FileEntity(name = "Collision", syncId = "collision", isSymbolic = true)
                try {
                    dao.restoreArchivedNotebook(other, listOf(restored.first()), null)
                    fail("Expected unique cell key violation")
                } catch (_: SQLiteConstraintException) {
                    assertNull(dao.getFileBySyncId("collision"))
                    assertEquals(keys, dao.getLinesForFileSync(1).map { it.cellKey })
                }
            } finally { db.close() }

            val reopened = NotebookDatabase.build(context, name)
            try {
                assertEquals(keys, reopened.calculatorDao().getLinesForFileSync(1).map { it.cellKey })
            } finally { reopened.close() }
        } finally { context.deleteDatabase(name) }
    }
}
