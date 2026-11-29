package cz.olda.tasks.data.sync

import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.dao.ListDao
import cz.olda.tasks.data.dao.TaskDao
import java.time.Clock
import kotlinx.coroutines.CancellationException

/**
 * One sync run: line up the lists, pull what changed in Google, push what changed here.
 *
 * It takes both DAOs **and** [TaskRepository], which looks like one dependency too many and is not:
 * the DAOs are for the sync columns, and the repository is there because a completion arriving from
 * Google must go through `TaskRepository.setDone` — the one door every completion in this app goes
 * through, and therefore the only way a repeat ticked in Gmail creates its next occurrence on the
 * phone.
 *
 * Nothing here touches Android or the network: [api] is an interface and the engine is tested
 * against an in-memory implementation of it.
 */
class SyncEngine(
    private val api: GoogleTasksApi,
    private val taskDao: TaskDao,
    private val listDao: ListDao,
    private val taskRepository: TaskRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
) {
    private val lists = ListSync(api, listDao, taskDao, clock)
    private val reset = SyncReset(taskDao, listDao, settings)
    private val tasks = TaskSync(api, taskDao, listDao, taskRepository, settings, clock)

    /**
     * Runs once and reports what happened. **It does not throw.**
     *
     * Being signed out is [SyncOutcome.NOTHING], not a failure: a signed-out app syncing nothing is
     * correct. Anything else becomes [SyncOutcome.error], which Settings shows and which tells
     * `SyncWorker` to ask WorkManager for a retry — and whatever the run finished before it failed
     * keeps its shadows, so the next run resumes rather than starting over.
     */
    suspend fun runOnce(): SyncOutcome = try {
        // Google's own default list first, and for two reasons. Its id is stable per account, so a
        // different one means Olda has signed in somewhere else and every stored id belongs to that
        // other account — the one guard against a mis-tap in the account picker that works even
        // when Play services declines to name the address. And the Inbox adopts it.
        val default = api.getTaskList(DEFAULT_TASK_LIST)
        reset.forDefaultList(default.id)
        // The order matters in one place: list deletions come last. Deleting a Google task list
        // takes its tasks with it, and deleting a list here re-homes its tasks in the Inbox, so the
        // push has to move them in Google before the list goes.
        val created = lists.reconcile(default)
        val pull = tasks.pull()
        val push = tasks.push()
        lists.pushDeletions()
        SyncOutcome(
            listsCreated = created,
            pulled = pull.pulled,
            deletedHere = pull.deletedHere,
            pushed = push.pushed,
            deletedThere = push.deletedThere,
        )
    } catch (_: NotSignedInException) {
        SyncOutcome.NOTHING
    } catch (cancelled: CancellationException) {
        // Not a sync failure: the worker was cancelled, which pull-to-refresh does routinely by
        // replacing a run in flight. Reporting it as an error would put a line in Settings for
        // something Olda just asked for, and swallowing it would break cancellation itself.
        throw cancelled
    } catch (failure: SyncHttpException) {
        // The status is named, because "HTTP 503" and "HTTP 401" mean quite different things to
        // whoever reads the line in Settings, and the message alone does not carry it.
        SyncOutcome(error = "HTTP ${failure.status}: ${failure.message}")
    } catch (failure: Exception) {
        SyncOutcome(error = failure.message ?: failure.javaClass.simpleName)
    }
}
