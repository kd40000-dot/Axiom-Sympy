package com.vishaltelangre.nerdcalci.ui.calculator

import com.vishaltelangre.nerdcalci.data.local.entities.LineEntity
import org.junit.Assert.*
import org.junit.Test

class NotebookHistoryRestoreTest {
    private val a = LineEntity(id = 1, fileId = 1, sortOrder = 0, expression = "a=3")
    private val b = LineEntity(id = 2, fileId = 1, sortOrder = 1, expression = "a^2")
    private val c = LineEntity(id = 3, fileId = 1, sortOrder = 2, expression = "a+1")

    @Test fun selectsChangedCellInsteadOfUnrelatedFocusedCell() {
        val restore = NotebookHistoryRestore(listOf(a, b), listOf(a.copy(expression = "a=4"), b))
        assertEquals(1L, restore.target(2L)?.id)
    }

    @Test fun keepsPreferredCellWhenMultipleCellsChange() {
        val restore = NotebookHistoryRestore(listOf(a, b), listOf(a.copy(expression = "a=4"), b.copy(expression = "a^3")))
        assertEquals(2L, restore.target(2L)?.id)
    }

    @Test fun selectsReintroducedCellByPortableIdentity() {
        val restored = b.copy(id = 10)
        assertEquals(10L, NotebookHistoryRestore(listOf(a), listOf(a, restored)).target(1L)?.id)
    }

    @Test fun selectsNeighborWhenFocusedCellWasRemoved() {
        assertEquals(3L, NotebookHistoryRestore(listOf(a, b, c), listOf(a, c.copy(sortOrder = 1))).target(2L)?.id)
    }
}
