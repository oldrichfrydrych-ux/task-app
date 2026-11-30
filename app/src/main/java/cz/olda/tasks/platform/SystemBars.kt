package cz.olda.tasks.platform

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge

/**
 * Hands the theme to the two things Compose does not own: the window the app is drawn in, and
 * the status and navigation bars above and below it.
 *
 * Both matter the moment a theme can be dark while the phone is in light mode. `enableEdgeToEdge`
 * with no arguments asks Android for icon colours based on *its* light/dark setting, which under
 * Carbon puts dark clock and battery icons on near-black paper. And the window background is
 * what Android paints in the frames before Compose has drawn anything, so leaving it on the
 * light warm colour makes Carbon open with a flash of paper.
 *
 * Takes plain values rather than an `AppPalette`, so `platform/` keeps depending on nothing in
 * `ui/`.
 *
 * Safe to call again when the theme changes: both calls replace what the last one set.
 */
fun ComponentActivity.applyThemeToWindow(paperArgb: Int, paperIsDark: Boolean) {
    window.setBackgroundDrawable(ColorDrawable(paperArgb))
    val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { paperIsDark }
    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
}
