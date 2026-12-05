package com.vishaltelangre.nerdcalci.data.backup

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class AutoBackupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "AutoBackupWorker"
    }

    override suspend fun doWork(): Result {
        val settings = BackupManager.readSettings(BackupManager.prefs(applicationContext))
        if (!settings.enabled) {
            return Result.success()
        }

        val db = com.vishaltelangre.nerdcalci.data.local.NotebookDatabase.get(applicationContext)

        return try {
            val result = BackupManager.backupNow(applicationContext, db.calculatorDao())

            result.onSuccess { message ->
                Log.d(TAG, "Backup succeeded: $message")
            }
            result.onFailure { error ->
                Log.w(TAG, "Backup failed", error)
            }

            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Backup exception", e)
            Result.success()
        }
    }
}
