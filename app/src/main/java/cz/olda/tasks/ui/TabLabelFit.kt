package cz.olda.tasks.ui

/**
 * Whether the bar can keep the words under its icons: true when every label's text, in pixels, fits
 * inside a tab of [tabWidth] once [inset] is taken off each side.
 *
 * The inset is for the pill: it is round, so a label at the foot of the selected tab has less room
 * than the tab is wide, and a label that only just fits the tab would poke out of the pill's ends.
 *
 * All or none, never one label dropped on its own: five tabs where one has no word under it read as
 * a mistake. With the words gone the bar is icons alone and each tab says its name to a screen
 * reader instead (see `TabItem`).
 */
fun tabLabelsFit(labelWidths: List<Int>, tabWidth: Int, inset: Int): Boolean =
    labelWidths.all { it <= tabWidth - 2 * inset }
