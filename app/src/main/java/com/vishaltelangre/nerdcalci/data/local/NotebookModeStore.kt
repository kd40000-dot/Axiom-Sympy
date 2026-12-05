package com.vishaltelangre.nerdcalci.data.local

import android.content.SharedPreferences

/** Temporary shared mode registry; moving mode into Room is the next schema milestone. */
object NotebookModeStore {
    const val KEY = "axiom.symbolicNotebooks"

    @Synchronized
    fun read(prefs: SharedPreferences?): Set<String> =
        prefs?.getStringSet(KEY, emptySet())?.toSet().orEmpty()

    @Synchronized
    fun set(prefs: SharedPreferences?, syncId: String, symbolic: Boolean): Set<String> {
        val current = read(prefs)
        val next = if (symbolic) current + syncId else current - syncId
        prefs?.edit()?.putStringSet(KEY, next)?.apply()
        return next
    }
}
