package cz.olda.tasks.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The test that stands between a migration and Olda's 31 real tasks. It runs version 1 from the
 * committed `app/schemas/cz.olda.tasks.data.AppDatabase/1.json`, writes a task the way Phase 1
 * wrote them, migrates, and checks the task came through with everything it had.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
    )

    @Test
    fun aTaskWrittenAtVersionOneSurvivesWithNoRepeat() {
        helper.createDatabase(DB, 1).use { db ->
            db.execSQL(
                "INSERT INTO lists (name, colorHex, position, isInbox, updatedAt) " +
                    "VALUES ('🌊Práce', '#3D6BE0', 0, 1, 0)",
            )
            db.execSQL(
                "INSERT INTO tasks (title, notes, titleNormalised, notesNormalised, listId, " +
                    "priority, done, position, dueDate, dueMinute, updatedAt) " +
                    "VALUES ('Koupit zimní kabát', '', 'koupit zimni kabat', '', 1, 2, 0, 0, 20785, 900, 7)",
            )
        }

        helper.runMigrationsAndValidate(DB, 2, true, MIGRATION_1_2).use { db ->
            db.query(
                "SELECT title, notes, titleNormalised, listId, dueDate, dueMinute, priority, " +
                    "done, position, updatedAt, recurrence FROM tasks",
            ).use { row ->
                assertTrue("the task is gone", row.moveToFirst())
                assertEquals("Koupit zimní kabát", row.getString(0))
                assertEquals("", row.getString(1))
                assertEquals("koupit zimni kabat", row.getString(2))
                assertEquals(1L, row.getLong(3))
                assertEquals(20785L, row.getLong(4))
                assertEquals(900, row.getInt(5))
                assertEquals(2, row.getInt(6))
                assertEquals(0, row.getInt(7))
                assertEquals(0, row.getInt(8))
                assertEquals(7L, row.getLong(9))
                assertTrue("a migrated task must have no repeat", row.isNull(10))
                assertEquals("exactly one task", 1, row.count)
            }
        }
    }

    /**
     * The same guard one version on. Version 2 is what is on Olda's phone, so this is the run that
     * stands between `MIGRATION_2_3` and his 31 tasks: the task must come through with its repeat
     * intact, carrying no snooze, and the new `settings` table must arrive empty.
     */
    @Test
    fun aTaskWrittenAtVersionTwoSurvivesWithNoSnooze() {
        helper.createDatabase(DB, 2).use { db ->
            db.execSQL(
                "INSERT INTO lists (name, colorHex, position, isInbox, updatedAt) " +
                    "VALUES ('🌊Práce', '#3D6BE0', 0, 1, 0)",
            )
            db.execSQL(
                "INSERT INTO tasks (title, notes, titleNormalised, notesNormalised, listId, " +
                    "priority, done, position, dueDate, dueMinute, recurrence, updatedAt) " +
                    "VALUES ('Číst při Týdenním resetu (pondělí).', '', " +
                    "'cist pri tydennim resetu (pondeli).', '', 1, 2, 0, 0, 20785, 900, " +
                    "'FREQ=WEEKLY;BYDAY=MO', 7)",
            )
        }

        helper.runMigrationsAndValidate(DB, 3, true, MIGRATION_1_2, MIGRATION_2_3).use { db ->
            db.query("SELECT title, dueDate, dueMinute, recurrence, snoozedUntil FROM tasks").use { row ->
                assertTrue("the task is gone", row.moveToFirst())
                assertEquals("Číst při Týdenním resetu (pondělí).", row.getString(0))
                assertEquals(20785L, row.getLong(1))
                assertEquals(900, row.getInt(2))
                assertEquals("FREQ=WEEKLY;BYDAY=MO", row.getString(3))
                assertTrue("a migrated task must have no snooze", row.isNull(4))
                assertEquals("exactly one task", 1, row.count)
            }
            db.query("SELECT COUNT(*) FROM settings").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("the settings table starts empty", 0, row.getInt(0))
            }
        }
    }

    /**
     * One version on again. Version 3 is what is on Olda's phone with his 31 tasks, so this is the
     * run that stands between `MIGRATION_3_4` and them: the task must come through with its repeat
     * and its date, carrying no shadow and rolled from nothing, and its list must keep its name
     * while gaining a shadow of its own.
     *
     * A null shadow is not an empty one — it is how the engine knows this row has never been
     * agreed on with Google, which is true of all 31 of his tasks before the first sync.
     */
    @Test
    fun aTaskWrittenAtVersionThreeSurvivesWithNoShadow() {
        helper.createDatabase(DB, 3).use { db ->
            db.execSQL(
                "INSERT INTO lists (name, colorHex, position, isInbox, updatedAt) " +
                    "VALUES ('🌊Práce', '#3D6BE0', 0, 1, 0)",
            )
            db.execSQL(
                "INSERT INTO tasks (title, notes, titleNormalised, notesNormalised, listId, " +
                    "priority, done, position, dueDate, dueMinute, recurrence, snoozedUntil, updatedAt) " +
                    "VALUES ('Číst při Týdenním resetu (pondělí).', '', " +
                    "'cist pri tydennim resetu (pondeli).', '', 1, 2, 0, 0, 20785, 900, " +
                    "'FREQ=WEEKLY;BYDAY=MO', NULL, 7)",
            )
        }

        helper.runMigrationsAndValidate(DB, 4, true, MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).use { db ->
            db.query(
                "SELECT title, dueDate, dueMinute, recurrence, syncShadow, rolledFromTaskId, " +
                    "googleId FROM tasks",
            ).use { row ->
                assertTrue("the task is gone", row.moveToFirst())
                assertEquals("Číst při Týdenním resetu (pondělí).", row.getString(0))
                assertEquals(20785L, row.getLong(1))
                assertEquals(900, row.getInt(2))
                assertEquals("FREQ=WEEKLY;BYDAY=MO", row.getString(3))
                assertTrue("a migrated task must have no shadow", row.isNull(4))
                assertTrue("a migrated task was rolled from nothing", row.isNull(5))
                assertTrue("and has never been to Google", row.isNull(6))
                assertEquals("exactly one task", 1, row.count)
            }
            db.query("SELECT name, syncShadow, googleListId FROM lists").use { row ->
                assertTrue("the list is gone", row.moveToFirst())
                assertEquals("🌊Práce", row.getString(0))
                assertTrue("a migrated list must have no shadow", row.isNull(1))
                assertTrue("and no Google list id", row.isNull(2))
            }
        }
    }

    /**
     * One version on again, and this one is version 4 — what is on Olda's phone with his 31 tasks
     * and a month of Google sync behind them. The column it adds says where a repeat's series was
     * before a gesture slipped one of its occurrences, so a task that has never slipped must come
     * through carrying **null**: null is what "the due date is the anchor" means, and that is
     * every task that exists today. A migration that filled it in with anything would change the
     * rhythm of every repeat he has.
     */
    @Test
    fun aTaskWrittenAtVersionFourSurvivesWithNoAnchor() {
        helper.createDatabase(DB, 4).use { db ->
            db.execSQL(
                "INSERT INTO lists (name, colorHex, position, isInbox, updatedAt) " +
                    "VALUES ('🌊Práce', '#3D6BE0', 0, 1, 0)",
            )
            db.execSQL(
                "INSERT INTO tasks (title, notes, titleNormalised, notesNormalised, listId, " +
                    "priority, done, position, dueDate, dueMinute, recurrence, snoozedUntil, " +
                    "syncShadow, googleId, updatedAt) " +
                    "VALUES ('Číst při Týdenním resetu (pondělí).', '', " +
                    "'cist pri tydennim resetu (pondeli).', '', 1, 2, 0, 0, 20785, 900, " +
                    "'FREQ=WEEKLY;BYDAY=MO', NULL, '{\"title\":\"x\"}', 'abc123', 7)",
            )
        }

        helper.runMigrationsAndValidate(DB, 5, true, MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5).use { db ->
            db.query(
                "SELECT title, dueDate, dueMinute, recurrence, syncShadow, googleId, " +
                    "seriesAnchor FROM tasks",
            ).use { row ->
                assertTrue("the task is gone", row.moveToFirst())
                assertEquals("Číst při Týdenním resetu (pondělí).", row.getString(0))
                assertEquals(20785L, row.getLong(1))
                assertEquals(900, row.getInt(2))
                assertEquals("FREQ=WEEKLY;BYDAY=MO", row.getString(3))
                assertEquals("the shadow must survive untouched", "{\"title\":\"x\"}", row.getString(4))
                assertEquals("and so must the Google id", "abc123", row.getString(5))
                assertTrue("a task that has never slipped has no anchor", row.isNull(6))
                assertEquals("exactly one task", 1, row.count)
            }
        }
    }

    /**
     * Version 5 is what is on Olda's phone, so this is the run that stands between
     * `MIGRATION_5_6` and his real tasks. It adds the two columns that remember the day a line
     * Olda captured in Do-day mentioned — a wish, not a commitment — and the table of standing
     * goals that Do-day keeps here from now on.
     *
     * A task that has been through it must come out with everything it had and **no wish**: null
     * is what "he never mentioned a day" means, and that is every task that exists today. The
     * `goals` table must arrive **empty**, so the first thing Do-day reads from it is the handful
     * of goals it moves over, not something this migration invented.
     */
    @Test
    fun aTaskWrittenAtVersionFiveSurvivesWithNoWishAndNoGoals() {
        helper.createDatabase(DB, 5).use { db ->
            db.execSQL(
                "INSERT INTO lists (name, colorHex, position, isInbox, updatedAt) " +
                    "VALUES ('🌊Práce', '#3D6BE0', 0, 1, 0)",
            )
            db.execSQL(
                "INSERT INTO tasks (title, notes, titleNormalised, notesNormalised, listId, " +
                    "priority, done, position, dueDate, dueMinute, recurrence, seriesAnchor, " +
                    "durationMinutes, goalId, syncShadow, googleId, updatedAt) " +
                    "VALUES ('Běhat v pondělí', '', 'behat v pondeli', '', 1, 2, 0, 0, 20785, " +
                    "900, 'FREQ=WEEKLY;BYDAY=MO', 20778, 45, 42, '{\"title\":\"x\"}', 'abc123', 7)",
            )
        }

        helper.runMigrationsAndValidate(
            DB,
            6,
            true,
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
        ).use { db ->
            db.query(
                "SELECT title, dueDate, dueMinute, recurrence, seriesAnchor, durationMinutes, " +
                    "goalId, syncShadow, googleId, updatedAt, wishedForDate, wishedForMinute " +
                    "FROM tasks",
            ).use { row ->
                assertTrue("the task is gone", row.moveToFirst())
                assertEquals("Běhat v pondělí", row.getString(0))
                assertEquals(20785L, row.getLong(1))
                assertEquals(900, row.getInt(2))
                assertEquals("FREQ=WEEKLY;BYDAY=MO", row.getString(3))
                assertEquals("the slipped anchor must survive", 20778L, row.getLong(4))
                assertEquals("and the length", 45, row.getInt(5))
                assertEquals("and the goal it counts toward", 42L, row.getLong(6))
                assertEquals("the shadow must survive untouched", "{\"title\":\"x\"}", row.getString(7))
                assertEquals("and so must the Google id", "abc123", row.getString(8))
                assertEquals(7L, row.getLong(9))
                assertTrue("a migrated task mentions no day", row.isNull(10))
                assertTrue("and no minute", row.isNull(11))
                assertEquals("exactly one task", 1, row.count)
            }
            db.query("SELECT COUNT(*) FROM goals").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals("the goals table arrives empty", 0, row.getInt(0))
            }
        }
    }

    private companion object {
        const val DB = "migration-test.db"
    }
}
