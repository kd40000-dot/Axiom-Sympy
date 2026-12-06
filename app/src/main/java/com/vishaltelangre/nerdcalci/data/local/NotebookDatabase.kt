package com.vishaltelangre.nerdcalci.data.local

import android.content.Context
import androidx.room.Room
import com.vishaltelangre.nerdcalci.core.Constants

/** One process-wide database for foreground and backup worker. */
object NotebookDatabase {
    @Volatile private var instance: AppDatabase? = null

    fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
        instance ?: build(context.applicationContext, Constants.DATABASE_NAME).also { instance = it }
    }

    internal fun build(context: Context, name: String): AppDatabase {
        val prefs = context.getSharedPreferences("nerdcalci_prefs", Context.MODE_PRIVATE)
        val keys = prefs.getStringSet("axiom.symbolicNotebooks", emptySet())?.toSet().orEmpty()
        return Room.databaseBuilder(context, AppDatabase::class.java, name)
            .addMigrations(*DatabaseMigrations.ALL_MIGRATIONS, DatabaseMigrations.migration11To12(keys), DatabaseMigrations.MIGRATION_12_13)
            .build()
    }
}
