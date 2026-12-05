package cz.olda.tasks.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.R
import cz.olda.tasks.data.dao.GoalDao
import cz.olda.tasks.data.entity.GoalEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The table this app keeps for Do-day: a standing goal, such as "Běh, 2× týdně, 45 min".
 *
 * Nothing in this app reads it — no screen, no sync. Its only reader is the content provider,
 * which is why the DAO is tested on its own rather than through a repository that does not exist.
 * Deletion is soft, like every other table here, so the sync that will one day carry goals has a
 * tombstone to push rather than a row that simply stopped being there.
 */
@RunWith(AndroidJUnit4::class)
class GoalDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var goals: GoalDao

    @Before fun open() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        goals = db.goalDao()
    }

    @After fun close() = db.close()

    @Test fun aGoalComesBackWithEverythingItWasGiven() = runBlocking<Unit> {
        val id = goals.insert(
            GoalEntity(
                title = "Běh",
                lengthMinutes = 45,
                timesPerPeriod = 2,
                period = "WEEK",
                updatedAt = 7,
            ),
        )

        val stored = goals.allLive()

        assertEquals("exactly one goal", 1, stored.size)
        assertEquals(id, stored[0].id)
        assertEquals("Běh", stored[0].title)
        assertEquals(45, stored[0].lengthMinutes)
        assertEquals(2, stored[0].timesPerPeriod)
        assertEquals("WEEK", stored[0].period)
        assertEquals(7L, stored[0].updatedAt)
        assertNull("a live goal has no deletion stamp", stored[0].deletedAt)
    }

    @Test fun aDeletedGoalIsGoneFromTheLiveList() = runBlocking<Unit> {
        val id = goals.insert(
            GoalEntity(title = "Plavání", lengthMinutes = 60, timesPerPeriod = 1, period = "WEEK"),
        )

        assertEquals("one row marked", 1, goals.markDeleted(id, now = 99))

        assertEquals("nothing is live", emptyList<GoalEntity>(), goals.allLive())
        assertNull("and it cannot be read by its id either", goals.goal(id))
    }

    @Test fun editingAGoalThatIsDeletedChangesNothing() = runBlocking<Unit> {
        val id = goals.insert(
            GoalEntity(title = "Kolo", lengthMinutes = 90, timesPerPeriod = 2, period = "MONTH"),
        )
        goals.markDeleted(id, now = 99)

        val touched = goals.edit(
            id = id,
            title = "Kolo delší",
            lengthMinutes = 120,
            timesPerPeriod = 3,
            period = "WEEK",
            now = 100,
        )

        assertEquals("a deleted goal is not there to edit", 0, touched)
    }

    @Test fun markingAGoalDeletedTwiceTouchesOneRowThenNone() = runBlocking<Unit> {
        val id = goals.insert(
            GoalEntity(title = "Jóga", lengthMinutes = 30, timesPerPeriod = 3, period = "WEEK"),
        )

        assertEquals(1, goals.markDeleted(id, now = 99))
        assertEquals("the second delete has nothing to take", 0, goals.markDeleted(id, now = 100))
    }

    @Test fun editingALiveGoalWritesEveryColumnAndTheStamp() = runBlocking<Unit> {
        val id = goals.insert(
            GoalEntity(
                title = "Kolo",
                lengthMinutes = 90,
                timesPerPeriod = 2,
                period = "MONTH",
                updatedAt = 7,
            ),
        )

        val touched = goals.edit(
            id = id,
            title = "Kolo delší",
            lengthMinutes = 120,
            timesPerPeriod = 3,
            period = "WEEK",
            now = 100,
        )

        assertEquals(1, touched)
        val stored = goals.goal(id)!!
        assertEquals("Kolo delší", stored.title)
        assertEquals(120, stored.lengthMinutes)
        assertEquals(3, stored.timesPerPeriod)
        assertEquals("WEEK", stored.period)
        assertEquals(100L, stored.updatedAt)
    }
}
