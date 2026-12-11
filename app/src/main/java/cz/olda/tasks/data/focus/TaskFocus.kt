package cz.olda.tasks.data.focus

/** Whether a task has the session that is open right now. */
enum class TaskRun { Idle, Running, Paused }

/**
 * What a task's detail says about focus: the time already recorded and whether a session on it is
 * open. They are two facts and never one number: [closedMillis] has only closed sessions in it, so
 * the session that is running is not folded in half-counted.
 */
data class TaskFocus(val closedMillis: Long, val run: TaskRun) {
    companion object {
        val None = TaskFocus(0L, TaskRun.Idle)
    }
}
