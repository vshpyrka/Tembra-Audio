package audio.tembra.ui.profile

/**
 * Whether the navigation shows Profile, in every build. False since 2026-12-27 (the owner's decision): the screen is a
 * placeholder until its feature lands. Hidden, the bar and the rail have no Profile, its digit (6) opens nothing, and the
 * shortcut sheet, Android's Meta+/ list and the iPad's menu bar do not name it; the sheet itself still opens with the
 * primary modifier and "/". Set it to true to bring Profile back.
 */
internal val ProfileShown: Boolean = false
