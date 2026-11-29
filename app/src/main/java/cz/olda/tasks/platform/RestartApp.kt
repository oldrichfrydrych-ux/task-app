package cz.olda.tasks.platform

import android.content.Context
import android.content.Intent
import kotlin.system.exitProcess

/**
 * Closes the app and opens it again, so a staged restore can be swapped in.
 *
 * The process has to end, not merely the activity: `AppContainer` holds the database open for the
 * life of the process, and the swap in `applyPendingRestore` happens before Room opens anything.
 * Restarting the activity alone would leave the old database still open and the staged file still
 * waiting.
 *
 * The new launch intent is queued first, so Android brings the app back rather than leaving Olda
 * on his home screen wondering what happened.
 */
fun restartApp(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    if (launch != null) context.startActivity(launch)
    exitProcess(0)
}
