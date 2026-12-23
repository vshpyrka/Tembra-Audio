package audio.tembra.ui.automation

/**
 * Whether a control goes on getting the moves of a touch that was already down on it when a menu opened over it, under
 * this lane's test input, declared per platform and never probed silently. On a device it does: a menu is a window of
 * its own and the touch stays the window's it began in. Under the iOS lane's test scene it does not: an open menu is a
 * layer of the one scene, and the scene gives what lies under that layer no further move of the touch (seen on the
 * iPhone 18 Pro simulator, 2026-12-23: the fader under its own menu counted no move at all).
 *
 * So that a finger which moves after the menu opened closes it and is followed (spec FR-008) is held by
 * `ControlMenuTest` on the device lane, and on iOS by the app whole: the walk `testAutomationWalk` of
 * `iosApp/TembraPerfTests/ScreenshotMatrix.swift` holds a knob, moves on, and reads that the menu has gone and the
 * knob has turned.
 */
internal expect val testInputReachesAControlUnderItsMenu: Boolean
