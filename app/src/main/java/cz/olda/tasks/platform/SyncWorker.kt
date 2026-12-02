package cz.olda.tasks.platform

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.data.SettingsRepository

/**
 * One sync run, in the background.
 *
 * It is a thin wrapper on purpose: everything that could lose or duplicate a task lives in
 * `data/sync/` and is tested on the PC, and this file only decides what to tell WorkManager
 * afterwards.
 *
 * A failed run asks for a retry and WorkManager backs off. It posts **no** notification: a sync
 * that failed and will try again in a minute is not news, and the Settings line is where a run that
 * keeps failing becomes visible.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as TasksApplication).container
        // Through the trigger, so the run's own writes cannot ask for a sync that would REPLACE —
        // and so cancel — this very run. See SyncTrigger.whileSyncing.
        val outcome = container.syncTrigger.whileSyncing { container.syncEngine.runOnce() }
        val settings = container.settingsRepository
        settings.setString(SettingsRepository.SYNC_LAST_RUN_AT, System.currentTimeMillis().toString())
        // Cleared on success, so the Settings line does not keep explaining a failure that has
        // since been fixed.
        settings.setString(SettingsRepository.SYNC_LAST_ERROR, outcome.error)
        return if (outcome.failed) Result.retry() else Result.success()
    }
}
