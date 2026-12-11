package cz.olda.tasks.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The guard between `MIGRATION_6_7` and Olda's real tasks: a task written at version 6 must come
 * through, and the new `focus_session` table must exist, accept a row and give it back.
 */
@RunWith(AndroidJUnit4::class)
class FocusMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    private fun migratedToSeven(): SupportSQLiteDatabase {
        helper.createDatabase(DB, 6).use { db ->
            db.execSQL(
                "INSERT INTO lists (name, colorHex, position, isInbox, updatedAt) " +
                    "VALUES ('Práce', '#3D6BE0', 0, 1, 0)",
            )
            db.execSQL(
                "INSERT INTO tasks (title, notes, titleNormalised, notesNormalised, listId, " +
                    "priority, done, position, dueDate, dueMinute, durationMinutes, updatedAt) " +
                    "VALUES ('Psát zprávu', '', 'psat zpravu', '', 1, 2, 0, 0, 20785, 900, 30, 7)",
            )
        }
        return helper.runMigrationsAndValidate(
            DB, 7, true,
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
        )
    }

    @Test
    fun theTasksSurviveTheMigrationToSeven() {
        migratedToSeven().use { db ->
            db.query("SELECT title, dueDate, durationMinutes, updatedAt FROM tasks").use { row ->
                assertTrue("the task is gone", row.moveToFirst())
                assertEquals("Psát zprávu", row.getString(0))
                assertEquals(20785L, row.getLong(1))
                assertEquals(30, row.getInt(2))
                assertEquals(7L, row.getLong(3))
                assertEquals("exactly one task", 1, row.count)
            }
            db.query("SELECT COUNT(*) FROM focus_session").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("the focus_session table arrives empty", 0, row.getInt(0))
            }
        }
    }

    @Test
    fun aFocusSessionCanBeWrittenAfterTheMigration() {
        migratedToSeven().use { db ->
            db.execSQL(
                "INSERT INTO focus_session (taskId, startedAt, endedAt, pausedAt, pausedMillis, " +
                    "mode, plannedMillis) VALUES (1, 1000, NULL, NULL, 0, 'POMODORO', 1500000)",
            )
            db.query(
                "SELECT taskId, startedAt, endedAt, pausedAt, pausedMillis, mode, plannedMillis " +
                    "FROM focus_session",
            ).use { row ->
                assertTrue("the session is gone", row.moveToFirst())
                assertEquals(1L, row.getLong(0))
                assertEquals(1000L, row.getLong(1))
                assertTrue("a new session is running", row.isNull(2))
                assertTrue("and not paused", row.isNull(3))
                assertEquals(0L, row.getLong(4))
                assertEquals("POMODORO", row.getString(5))
                assertEquals(1_500_000L, row.getLong(6))
            }
            // Room switches foreign keys on when it opens a database; the migration helper does not.
            db.execSQL("PRAGMA foreign_keys = ON")
            db.execSQL("DELETE FROM tasks WHERE id = 1")
            db.query("SELECT taskId FROM focus_session").use { row ->
                assertTrue(row.moveToFirst())
                assertTrue("a deleted task leaves the minutes, loses the name", row.isNull(0))
            }
        }
    }

    private companion object {
        const val DB = "focus-migration-test.db"
    }
}
