package cz.olda.tasks.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Swallows every touch while [blocked], before anything underneath sees it.
 *
 * `graphicsLayer { alpha }` changes what is drawn and nothing else, so a view fading in is fully
 * tappable while it is still invisible — a tap during the switch between List and Day landed on a
 * body the eye had not been given time to read. Consuming in [PointerEventPass.Initial] is what
 * makes this run before the children rather than after them.
 */
fun Modifier.blockInputWhile(blocked: Boolean): Modifier = this.pointerInput(blocked) {
    if (!blocked) return@pointerInput
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}
