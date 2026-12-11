package cz.olda.tasks.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Version 1 → 2: one optional column for a repeat.
 *
 * Additive, so every task keeps everything it has and comes out with no repeat. There is no
 * destructive-migration fallback anywhere in this app and there must never be one: Olda's real
 * tasks live only on his phone. `MigrationTest` runs this against the committed version 1 schema
 * before it is ever allowed near them.
 *
 * `androidx.room` and `androidx.sqlite` are not `android.*`, so `data/` stays free of
 * platform-only APIs for Phase 8 — `DataLayerIsPlatformFreeTest` holds that line.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tasks ADD COLUMN recurrence TEXT DEFAULT NULL")
    }
}

/**
 * Version 2 → 3: one optional column for a snooze, and a table for the choices the app remembers.
 *
 * Additive again, for the same reason: version 2 is what is on Olda's phone with his 31 tasks in
 * it, and `MigrationTest` runs this against the committed version 2 schema before it is allowed
 * near them. Every task comes out with no snooze, and `settings` arrives empty, so the first read
 * of a flag gets its caller's default.
 *
 * **The `CREATE TABLE` statement is copied verbatim from the `createSql` of the `settings` entity
 * in the exported `schemas/cz.olda.tasks.data.AppDatabase/3.json`**, with `${TABLE_NAME}` filled
 * in. Room validates the schema it opens against the one it generated, column by column, so a
 * hand-written variant — a different order, a missing `NOT NULL`, `IF NOT EXISTS` left off — fails
 * at open time rather than here, with a message that does not say which difference it minded.
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tasks ADD COLUMN snoozedUntil INTEGER DEFAULT NULL")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `settings` " +
                "(`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))",
        )
    }
}

/**
 * Version 3 → 4: the three columns Google Tasks sync needs.
 *
 * Additive once more, and for the same reason as every migration before it: version 3 is what is on
 * Olda's phone with his 31 tasks, there is no destructive-migration fallback anywhere in this app
 * and there must never be one, and `MigrationTest` runs this against the committed version 3 schema
 * before it is allowed near them.
 *
 * Every task comes out with no shadow and rolled from nothing, and every list with no shadow — all
 * of which read as "this row has never been agreed on with Google", which is exactly true before
 * the first sync. No `CREATE TABLE` this time, so unlike `MIGRATION_2_3` there is no `createSql`
 * to copy: Room validates three added nullable columns against the schema it generated, and
 * `ALTER TABLE ... ADD COLUMN ... DEFAULT NULL` is what it expects for each.
 *
 * - `tasks.syncShadow` — the last state the phone and Google agreed on, as JSON.
 * - `tasks.rolledFromTaskId` — which completion created this occurrence, so a repeat cannot be
 *   created twice and an untick arriving from Google can find its successor from any process.
 * - `lists.syncShadow` — the same, holding a list's title.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tasks ADD COLUMN syncShadow TEXT DEFAULT NULL")
        db.execSQL("ALTER TABLE tasks ADD COLUMN rolledFromTaskId INTEGER DEFAULT NULL")
        db.execSQL("ALTER TABLE lists ADD COLUMN syncShadow TEXT DEFAULT NULL")
    }
}

/**
 * Phase 6's gestures: one nullable column saying where a repeat's series was, so a swipe can move
 * **one occurrence** of it without making the slip permanent (`TaskEntity.seriesAnchor`).
 *
 * **Nothing is backfilled, and that is the whole point.** Null means "the due date is the anchor",
 * which is exactly true of every task already on Olda's phone, so his repeats keep the rhythm they
 * have and this migration changes no behaviour at all. A backfill that wrote each task's own due
 * date in would be the same thing in more rows — until an edit on task detail cleared it and the
 * two stopped agreeing.
 */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tasks ADD COLUMN seriesAnchor INTEGER DEFAULT NULL")
    }
}

/**
 * Version 5 → 6: the day a captured line mentioned, and a table for Do-day's standing goals.
 *
 * Additive, like every migration before it, and for the same reason: version 5 is what is on
 * Olda's phone with his real tasks in it, and `MigrationTest` runs this against the committed
 * version 5 schema before it is allowed near them. Every task comes out mentioning no day, and
 * `goals` arrives empty, so the first thing in it is the handful Do-day moves over.
 *
 * **The `CREATE TABLE` statement is copied verbatim from the `createSql` of the `goals` entity in
 * the exported `schemas/cz.olda.tasks.data.AppDatabase/6.json`**, with `${TABLE_NAME}` filled in —
 * the rule `MIGRATION_2_3` records. Room validates the schema it opens against the one it
 * generated, column by column, so a hand-written variant fails on a phone and not here.
 *
 * `ALTER TABLE ADD COLUMN` appends to the end of the physical table, so a migrated `tasks` has
 * these two columns in a different order from a freshly created one. That is fine and already
 * true of `seriesAnchor`: Room compares a schema's columns by name, never by position.
 */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE tasks ADD COLUMN wishedForDate INTEGER DEFAULT NULL")
        db.execSQL("ALTER TABLE tasks ADD COLUMN wishedForMinute INTEGER DEFAULT NULL")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `goals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`title` TEXT NOT NULL, `lengthMinutes` INTEGER NOT NULL, " +
                "`timesPerPeriod` INTEGER NOT NULL, `period` TEXT NOT NULL, " +
                "`deletedAt` INTEGER, `updatedAt` INTEGER NOT NULL)",
        )
    }
}

/**
 * Version 6 → 7: the table the focus timer writes its sittings to.
 *
 * Additive: `tasks` is untouched and `focus_session` arrives empty. The statements are copied from
 * the `createSql` of the entity in `schemas/cz.olda.tasks.data.AppDatabase/7.json`, with
 * `${TABLE_NAME}` filled in, because Room validates the schema it opens column by column.
 */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `focus_session` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `taskId` INTEGER, " +
                "`startedAt` INTEGER NOT NULL, `endedAt` INTEGER, `pausedAt` INTEGER, " +
                "`pausedMillis` INTEGER NOT NULL, `mode` TEXT NOT NULL, `plannedMillis` INTEGER, " +
                "FOREIGN KEY(`taskId`) REFERENCES `tasks`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_focus_session_startedAt` ON `focus_session` (`startedAt`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_focus_session_taskId` ON `focus_session` (`taskId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_focus_session_endedAt` ON `focus_session` (`endedAt`)")
    }
}
