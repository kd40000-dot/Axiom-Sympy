package com.vishaltelangre.nerdcalci.ui.calculator

import org.junit.Assert.*
import org.junit.Test

class WolframEditorTest {
    @Test fun pairsAndPlacesCursorInside() {
        assertEquals(WolframEditor.Edit("Sin[]", 4), WolframEditor.insert("Sin", 3, 3, "["))
        assertEquals(WolframEditor.Edit("{}", 1), WolframEditor.insert("", 0, 0, "{"))
        assertEquals(WolframEditor.Edit("()", 1), WolframEditor.insert("", 0, 0, "("))
        assertEquals(WolframEditor.Edit("a[[]]", 3), WolframEditor.insert("a", 1, 1, "[[]]"))
    }

    @Test fun closingBracketStepsOverExistingCharacter() {
        assertEquals(WolframEditor.Edit("Sin[x]", 6), WolframEditor.insert("Sin[x]", 5, 5, "]"))
        assertEquals(WolframEditor.Edit("a[[1]]", 5), WolframEditor.insert("a[[1]]", 4, 4, "]"))
        assertEquals(WolframEditor.Edit("x]", 2), WolframEditor.insert("x", 1, 1, "]"))
    }

    @Test fun wrapsSelectionAndReplacesSelectionWithOperator() {
        assertEquals(WolframEditor.Edit("(x+y)", 1, 4), WolframEditor.insert("x+y", 3, 0, "("))
        assertEquals(WolframEditor.Edit("a==b", 3), WolframEditor.insert("a=b", 1, 2, "=="))
        assertEquals(WolframEditor.Edit("(*  *)", 3), WolframEditor.insert("", 0, 0, "(* *)"))
    }

    @Test fun keyboardTypingAndPairedBackspace() {
        assertEquals(WolframEditor.Edit("D[]", 2), WolframEditor.keyboardEdit("D", 1, 1, "D[", 2, 2))
        assertEquals(WolframEditor.Edit("D[x]", 4), WolframEditor.keyboardEdit("D[x]", 3, 3, "D[x]]", 4, 4))
        assertEquals(WolframEditor.Edit("D", 1), WolframEditor.keyboardEdit("D[]", 2, 2, "D]", 1, 1))
        assertEquals(WolframEditor.Edit("(abc)", 1, 4), WolframEditor.keyboardEdit("abc", 0, 3, "(", 1, 1))
        assertNull(WolframEditor.keyboardEdit("D", 1, 1, "D[x]", 4, 4))
        assertNull(WolframEditor.keyboardEdit("abc", 1, 1, "abc", 2, 2))
    }

    @Test fun preservesDummySpaceAndLiteralBracketsInStringsAndComments() {
        assertEquals(WolframEditor.Edit(" []", 2), WolframEditor.insert(" ", 0, 0, "[", 1))
        assertEquals(WolframEditor.Edit(" \"[", 3), WolframEditor.insert(" \"", 2, 2, "[", 1))
        assertEquals(WolframEditor.Edit("(* [", 4), WolframEditor.insert("(* ", 3, 3, "["))
        assertEquals(WolframEditor.Edit("(* (* *) [", 10), WolframEditor.insert("(* (* *) ", 9, 9, "["))
        assertNull(WolframEditor.keyboardEdit(" []", 1, 1, "[]", 0, 0, 1))
    }
}
