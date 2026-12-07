package cz.olda.tasks.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService

/**
 * The tile's door: the empty sheet, exactly as the widget's pill opens it.
 *
 * A function of its own, apart from the service, because that is the part a test can read - what a
 * `TileService` does on a tap can only be driven by the system's own panel.
 */
internal fun captureIntent(context: Context): Intent = quickAddIntent(context)

/**
 * One tap from anywhere the status bar reaches - including over another app, which no widget can
 * do - and the quick-add sheet is open.
 *
 * Nothing is read and nothing is drawn: the tile's icon and label are fixed in the manifest, so
 * there is no state to keep fresh and no database to reach. The sheet it opens is the empty one;
 * the draft from a dismissed sheet is still there, as it is when the add button opens it.
 *
 * Deliberately no `showWhenLocked` on `MainActivity` (the design's §5): the tile is reachable from
 * the lock screen's panel, and Android will ask Olda to unlock before the app comes up. Capture
 * from a locked phone would mean his whole task list behind no lock at all.
 */
class CaptureTile : TileService() {

    override fun onClick() {
        super.onClick()
        val intent = captureIntent(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // The Intent overload below does not merely warn on 34+, it throws.
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this,
                    // Shared with the widget's pill on purpose: both carry the same empty-sheet
                    // intent, so the two can only ever be handed each other's copy of it.
                    widgetRequestCode(WidgetKind.QUICK_ADD, 0),
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
