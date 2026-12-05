package cz.olda.tasks.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A standing goal: something that should happen a number of times every week or every month, for
 * a length — "Běh, 2× týdně, 45 min".
 *
 * **This app stores goals and never shows them.** They are Do-day's, and they live here because
 * the Inbox lives here: the content provider is the only thing in this app that reads this table.
 * A goals screen of its own is Phase 7's business, and nothing carries goals to Google Tasks yet.
 *
 * [period] is text and not an enum, because the value that travels is the name of Do-day's
 * `GoalPeriod` — `WEEK` or `MONTH` — and a second enum here would be two spellings of one idea
 * that could drift apart. The provider refuses any other value before it reaches this table.
 *
 * [deletedAt] is a soft delete, like `tasks` and `lists`: when goals do reach Google, a deletion
 * has to be something that can be pushed rather than a row that simply stopped being there.
 */
@Entity(tableName = "goals")
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** What Do-day matches event titles against when it counts progress. */
    val title: String,
    val lengthMinutes: Int,
    val timesPerPeriod: Int,
    /** `WEEK` or `MONTH`. */
    val period: String,
    val deletedAt: Long? = null,
    val updatedAt: Long = 0,
)
