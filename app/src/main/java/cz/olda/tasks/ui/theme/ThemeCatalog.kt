package cz.olda.tasks.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The five themes that ship with the app.
 *
 * Every value is from `docs/superpowers/specs/2026-11-30-theming-design.md`, section *The five
 * palettes*, where each was checked with [contrastRatio] before it was written down;
 * `ThemeCatalog Test` checks them again on every build.
 *
 * Paper is the look the app has always had, so it is built from the constants in `Color.kt`
 * rather than from the same numbers typed a second time: one of the two would eventually be
 * edited alone.
 */
object ThemeCatalog {

    private val Paper = ThemePalette(
        light = AppPalette(
            paper = WarmBackgroundLight,
            card = WarmSurfaceLight,
            ink = WarmTextLight,
            quietInk = WarmSecondaryTextLight,
            lines = WarmLinesLight,
            accent = AddButton,
            onAccent = OnAddButton,
            error = Color(0xFFA32114),
            nowLine = NowLineLight,
            nowLineText = NowLineTextLight,
            bar = BottomBarLight,
            barSelectedPill = BottomBarSelectedLight,
            onBar = WarmTextDark,
            onBarUnselected = WarmSecondaryTextDark,
        ),
        dark = AppPalette(
            paper = WarmBackgroundDark,
            card = WarmSurfaceDark,
            ink = WarmTextDark,
            quietInk = WarmSecondaryTextDark,
            lines = WarmLinesDark,
            accent = AddButton,
            onAccent = OnAddButton,
            error = Color(0xFFFF9B8E),
            nowLine = NowLineDark,
            nowLineText = NowLineTextDark,
            bar = BottomBarDark,
            barSelectedPill = BottomBarSelectedDark,
            onBar = WarmTextDark,
            onBarUnselected = WarmSecondaryTextDark,
        ),
    )

    /** An old book: yellowed paper, brown ink, burnt orange. */
    private val Sepia = ThemePalette(
        light = AppPalette(
            paper = Color(0xFFF2E7D0),
            card = Color(0xFFFBF4E4),
            ink = Color(0xFF3A2A16),
            quietInk = Color(0xFF6E5736),
            lines = Color(0xFFDFCCA8),
            accent = Color(0xFFA3431C),
            onAccent = Color(0xFFFFFFFF),
            error = Color(0xFF9A1F12),
            nowLine = Color(0xFFA3431C),
            nowLineText = Color(0xFF8A3614),
            bar = Color(0xFF3A2A16),
            barSelectedPill = Color(0xFF55401F),
            onBar = Color(0xFFF7EDD9),
            onBarUnselected = Color(0xFFBCA782),
        ),
        dark = AppPalette(
            paper = Color(0xFF1C1610),
            card = Color(0xFF2A2117),
            ink = Color(0xFFF3E6CE),
            quietInk = Color(0xFFC9B48A),
            lines = Color(0xFF3E3322),
            accent = Color(0xFFD2693C),
            onAccent = Color(0xFFFFFFFF),
            error = Color(0xFFF2A08C),
            nowLine = Color(0xFFE07B4A),
            nowLineText = Color(0xFFEE8F60),
            bar = Color(0xFF2A2117),
            barSelectedPill = Color(0xFF3C3022),
            onBar = Color(0xFFF3E6CE),
            onBarUnselected = Color(0xFFC9B48A),
        ),
    )

    /** Cool and quiet: cold grey-blue paper, navy ink, steel blue. */
    private val Mist = ThemePalette(
        light = AppPalette(
            paper = Color(0xFFEDF1F5),
            card = Color(0xFFFFFFFF),
            ink = Color(0xFF17212E),
            quietInk = Color(0xFF55636F),
            lines = Color(0xFFD3DBE4),
            accent = Color(0xFF2F6F8F),
            onAccent = Color(0xFFFFFFFF),
            error = Color(0xFFA3201C),
            nowLine = Color(0xFF2F6F8F),
            nowLineText = Color(0xFF1F5572),
            bar = Color(0xFF17212E),
            barSelectedPill = Color(0xFF2A3745),
            onBar = Color(0xFFEAF0F6),
            onBarUnselected = Color(0xFF9AA7B4),
        ),
        dark = AppPalette(
            paper = Color(0xFF10161D),
            card = Color(0xFF1A222C),
            ink = Color(0xFFE6EDF4),
            quietInk = Color(0xFFA8B4C0),
            lines = Color(0xFF2B3540),
            accent = Color(0xFF5BA6C9),
            onAccent = Color(0xFF121212),
            error = Color(0xFFFF9C98),
            nowLine = Color(0xFF5BA6C9),
            nowLineText = Color(0xFF7FC2E0),
            bar = Color(0xFF1A222C),
            barSelectedPill = Color(0xFF28333F),
            onBar = Color(0xFFE6EDF4),
            onBarUnselected = Color(0xFFA8B4C0),
        ),
    )

    /** Sage paper, almost black-green ink, amber. */
    private val Forest = ThemePalette(
        light = AppPalette(
            paper = Color(0xFFE8EDE4),
            card = Color(0xFFF6F9F2),
            ink = Color(0xFF16271B),
            quietInk = Color(0xFF4A5E4F),
            lines = Color(0xFFCBD8C6),
            accent = Color(0xFFB65A14),
            onAccent = Color(0xFFFFFFFF),
            error = Color(0xFF9C2317),
            nowLine = Color(0xFFB65A14),
            nowLineText = Color(0xFF9B4C11),
            bar = Color(0xFF16271B),
            barSelectedPill = Color(0xFF27402D),
            onBar = Color(0xFFEAF2E6),
            onBarUnselected = Color(0xFF9BAE9E),
        ),
        dark = AppPalette(
            paper = Color(0xFF101710),
            card = Color(0xFF1A231B),
            ink = Color(0xFFE7EFE4),
            quietInk = Color(0xFFAEBFAE),
            lines = Color(0xFF2A372B),
            accent = Color(0xFFE08A3C),
            onAccent = Color(0xFF121212),
            error = Color(0xFFF3A290),
            nowLine = Color(0xFFE08A3C),
            nowLineText = Color(0xFFF0A463),
            bar = Color(0xFF1A231B),
            barSelectedPill = Color(0xFF293729),
            onBar = Color(0xFFE7EFE4),
            onBarUnselected = Color(0xFFAEBFAE),
        ),
    )

    /**
     * Dark in both halves: graphite, white text, a lime accent.
     *
     * Its light half being dark is the point of it, and the reason nothing in the app may ask
     * Android whether it is in dark mode to decide how to shade a colour.
     */
    private val Carbon = ThemePalette(
        light = AppPalette(
            paper = Color(0xFF121416),
            card = Color(0xFF1C1F22),
            ink = Color(0xFFECEFF1),
            quietInk = Color(0xFF949DA4),
            lines = Color(0xFF2B3034),
            accent = Color(0xFFC9F24A),
            onAccent = Color(0xFF121212),
            error = Color(0xFFFF8E82),
            nowLine = Color(0xFFC9F24A),
            nowLineText = Color(0xFFC9F24A),
            bar = Color(0xFF1C1F22),
            barSelectedPill = Color(0xFF2E3338),
            onBar = Color(0xFFECEFF1),
            onBarUnselected = Color(0xFF949DA4),
        ),
        dark = AppPalette(
            paper = Color(0xFF0B0C0D),
            card = Color(0xFF15171A),
            ink = Color(0xFFECEFF1),
            quietInk = Color(0xFF949DA4),
            lines = Color(0xFF24282B),
            accent = Color(0xFFC9F24A),
            onAccent = Color(0xFF121212),
            error = Color(0xFFFF8E82),
            nowLine = Color(0xFFC9F24A),
            nowLineText = Color(0xFFC9F24A),
            bar = Color(0xFF15171A),
            barSelectedPill = Color(0xFF272B2E),
            onBar = Color(0xFFECEFF1),
            onBarUnselected = Color(0xFF949DA4),
        ),
    )

    /** The five, in the order Settings shows them. `Custom` is absent: it lives in the database. */
    val builtIn: Map<ThemeId, ThemePalette> = mapOf(
        ThemeId.Paper to Paper,
        ThemeId.Sepia to Sepia,
        ThemeId.Mist to Mist,
        ThemeId.Forest to Forest,
        ThemeId.Carbon to Carbon,
    )

    /** The theme every default falls back to, and the one a fresh install opens in. */
    val paper: ThemePalette = Paper
}
