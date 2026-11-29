package cz.olda.tasks.data.sync

import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.dao.ListDao
import cz.olda.tasks.data.dao.TaskDao

/**
 * Stops a different Google account inheriting this one's ids.
 *
 * Nothing in the database ties a `googleId` to an account, and the account picker is a row of
 * similar-looking rows the first time through. One wrong tap would push Olda's 31 tasks into
 * someone else's account while every patch against the stored ids failed — and signing back into
 * his own would push them all again. Duplicates on both sides, quietly, which is the phase's top
 * anti-goal reached by a single mis-tap.
 *
 * Two fingerprints, because neither alone is reliable:
 *
 * - [forAccount], the signed-in address, which is the obvious one and which Play services does not
 *   always supply (the accessor is deprecated).
 * - [forDefaultList], Google's own default task list, whose **id is stable per account**. It costs
 *   one small request a run and works whether or not the address is known, which makes it the
 *   guard that actually holds.
 */
class SyncReset(
    private val taskDao: TaskDao,
    private val listDao: ListDao,
    private val settings: SettingsRepository,
) {

    /** Called on sign-in, with whatever Play services named. */
    suspend fun forAccount(address: String?) =
        guard(SettingsRepository.SYNC_ACCOUNT, address)

    /** Called at the top of every run, with the id of Google's `@default` list. */
    suspend fun forDefaultList(googleListId: String?) =
        guard(SettingsRepository.SYNC_DEFAULT_LIST, googleListId)

    /**
     * Wipes the sync state when [now] differs from what [key] remembers, then remembers [now].
     *
     * A null [now] is "no answer", not "a different account": it changes nothing at all, because
     * resetting on a question Google declined to answer would re-upload everything for no reason.
     * A key that has never been written is the first sign-in, which adopts without wiping.
     */
    private suspend fun guard(key: String, now: String?) {
        if (now == null) return
        val before = settings.getString(key)
        if (before == now) return
        if (before != null) wipe()
        settings.setString(key, now)
    }

    /**
     * Every Google id, every shadow and every high-water mark, gone — so the new account starts
     * from a clean push instead of from another account's ids.
     *
     * The tasks and lists themselves are untouched: they are Olda's, whichever account he signs in
     * to. Only the record of what Google knows about them goes.
     */
    private suspend fun wipe() {
        taskDao.clearAllSyncState()
        listDao.clearAllSyncState()
        settings.removeSyncMarks()
    }
}
