package com.vishaltelangre.nerdcalci.ui.calculator

/** Pure editor operations; offsets include the editor's leading dummy space, if present. */
internal object WolframEditor {
    data class Edit(val text: String, val start: Int, val end: Int = start)
    data class Shortcut(val text: String, val alternatives: List<String> = emptyList())

    val shortcuts = listOf(
        Shortcut("[", listOf("[[]]")), Shortcut("]"),
        Shortcut("{"), Shortcut("}"), Shortcut(","),
        Shortcut("="), Shortcut("==", listOf("!=", "<=", ">=")),
        Shortcut(":=", listOf("=.")), Shortcut("_", listOf("__", "___")),
        Shortcut("->", listOf(":>")), Shortcut("/.", listOf("//.")),
        Shortcut("^"), Shortcut("*"), Shortcut("/"), Shortcut("+"), Shortcut("-"),
        Shortcut(";", listOf("(* *)")), Shortcut("%", listOf("%%")),
        Shortcut("("), Shortcut(")"), Shortcut("."), Shortcut("\""),
        Shortcut("'"), Shortcut("#", listOf("##")), Shortcut("&"),
        Shortcut("!", listOf("&&", "||")), Shortcut("<"), Shortcut(">"),
        Shortcut("Pi"), Shortcut("Infinity"), Shortcut("I"), Shortcut("E")
    )

    private val pairs = mapOf("[" to "]", "{" to "}", "(" to ")",
        "[[]]" to "]]", "(* *)" to "*)")

    // Skip automatic pairing inside strings and nested Wolfram comments.
    private fun isCode(text: String, offset: Int): Boolean {
        var i = 0
        var inString = false
        var comments = 0
        while (i < offset) {
            val c = text[i]
            val next = text.getOrNull(i + 1)
            when {
                inString && c == '\\' -> i++
                inString && c == '"' -> inString = false
                !inString && c == '(' && next == '*' && i + 1 < offset -> {
                    comments++
                    i++
                }
                comments > 0 && c == '*' && next == ')' && i + 1 < offset -> {
                    comments--
                    i++
                }
                comments == 0 && c == '"' -> inString = true
            }
            i++
        }
        return !inString && comments == 0
    }

    fun insert(text: String, selectionStart: Int, selectionEnd: Int, token: String,
               minOffset: Int = 0): Edit {
        val start = minOf(selectionStart, selectionEnd).coerceIn(minOffset, text.length)
        val end = maxOf(selectionStart, selectionEnd).coerceIn(minOffset, text.length)
        val code = isCode(text, start)
        val close = pairs[token]
        if (code && close != null) {
            val open = when (token) {
                "[[]]" -> "[["
                "(* *)" -> "(* "
                else -> token
            }
            val suffix = if (token == "(* *)") " *)" else close
            val selected = text.substring(start, end)
            return Edit(text.replaceRange(start, end, open + selected + suffix),
                start + open.length, start + open.length + selected.length)
        }
        if (code && start == end && token in listOf("]", "}", ")") &&
            text.startsWith(token, start)) {
            return Edit(text, start + token.length)
        }
        return Edit(text.replaceRange(start, end, token), start + token.length)
    }

    /**
     * Recognize only exact single-key edits. Multi-character paste, IME composing
     * text and arbitrary replacements remain untouched.
     */
    fun keyboardEdit(old: String, oldStart: Int, oldEnd: Int, new: String,
                     newStart: Int, newEnd: Int, minOffset: Int = 0): Edit? {
        val start = minOf(oldStart, oldEnd)
        val end = maxOf(oldStart, oldEnd)
        if (start < minOffset || newStart != newEnd) return null
        if (newStart == start + 1 && newStart <= new.length) {
            val token = new.substring(start, start + 1)
            if (token in listOf("[", "]", "{", "}", "(", ")") &&
                new == old.replaceRange(start, end, token)) {
                return insert(old, start, end, token, minOffset)
            }
        }
        if (start == end && start > minOffset && newStart == start - 1 &&
            new == old.removeRange(start - 1, start)) {
            val left = old.substring(start - 1, start)
            val right = pairs[left]
            if (right != null && isCode(old, start - 1) && old.startsWith(right, start)) {
                return Edit(old.removeRange(start - 1, start + right.length), start - 1)
            }
        }
        return null
    }
}
