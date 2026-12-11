package cz.olda.tasks.data.stats

import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.dao.FocusSessionDao
import cz.olda.tasks.data.dao.TaskDao
import java.time.Clock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow

/**
 * The statistics screen's one source: rows out of Room, [summarise] over them, one
 * [StatsSummary] out.
 *
 * The only file in this package that touches the database. Everything it leans on is pure, so the
 * screen has nothing left to compute and a test of the maths needs no database at all.
 *
 * Nothing is cached. This screen is opened rarely — it lives behind a row in Settings — so a
 * cache would be a staleness bug waiting for a reader rather than a saving.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StatsRepository(
    private val taskDao: TaskDao,
    private val listRepository: ListRepository,
    private val focusDao: FocusSessionDao,
    private val clock: Clock,
) {

    /**
     * The whole screen for [period], re-emitted whenever the tasks behind it change.
     *
     * The earliest completion comes first because [StatsPeriod.All] needs it to know where the
     * window starts; for the other two periods it is read and ignored, which keeps one code path.
     * `completedAt` carries no index, so that query and the completions query are both scans —
     * of a table holding one person's tasks, which is why it is left alone.
     *
     * The Inbox's id is read once per collection rather than hard-coded: it is a seeded row, not a
     * constant, and a restore from backup can give it another id.
     */
    fun observe(period: StatsPeriod): Flow<StatsSummary> = flow {
        val inboxListId = listRepository.inboxId()
        emitAll(
            taskDao.earliestCompletion().flatMapLatest { earliest ->
                val window = windowFor(period, clock, earliest)
                combine(
                    taskDao.observeCompletions(window.fromMillis, window.toMillis),
                    taskDao.observeOpenForStats(),
                    focusDao.observeFocusRows(window.fromMillis, window.toMillis),
                ) { completions, open, focus ->
                    summarise(completions, open, inboxListId, window, clock, focus)
                }
            },
        )
    }
}
