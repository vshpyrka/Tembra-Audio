package audio.tembra.ui.automation

import audio.tembra.core.automation.SettingKey
import audio.tembra.ui.perf.PerfAnchors
import audio.tembra.ui.session.AutomationNotice

/**
 * Every `testTag` of automation's parts (feature 015, contracts/automation-ui.md §13): aliases of [PerfAnchors], which
 * the journeys on both platforms mirror. Rows and places count from 0; the Master row's lane has a tag of its own.
 * Some tags are not anchors, because no journey reads them, and are spelled out here: the bar's readout, the track's
 * name on a strip that leads with it, the two lists of a lane's settings themselves, and the two menus a secondary
 * click opens over a lane. A row of an effect's settings is the anchors' list entry with its key built here
 * ([listSetting]).
 */
object AutomationTestTags {
    const val TRACK_MENU_ENTRY = PerfAnchors.TIMELINE_TRACK_MENU_AUTOMATION
    const val OVERFLOW_MASTER = PerfAnchors.TIMELINE_OVERFLOW_MASTER_AUTOMATION
    const val LANE_MASTER = PerfAnchors.AUTOMATION_LANE_MASTER

    const val BAR_LOWER = PerfAnchors.AUTOMATION_BAR_LOWER
    const val BAR_RAISE = PerfAnchors.AUTOMATION_BAR_RAISE
    const val BAR_EARLIER = PerfAnchors.AUTOMATION_BAR_EARLIER
    const val BAR_LATER = PerfAnchors.AUTOMATION_BAR_LATER
    const val BAR_DELETE = PerfAnchors.AUTOMATION_BAR_DELETE

    /** The bar's readout between "−" and "+": one point's value and place, or the number of several. */
    const val BAR_READOUT = "automation.bar.readout"

    const val NOTICE_SHOW = PerfAnchors.AUTOMATION_NOTICE_SHOW
    const val NOTICE_TURN_ON = PerfAnchors.AUTOMATION_NOTICE_TURN_ON
    const val NOTICE_UNDO = PerfAnchors.AUTOMATION_NOTICE_UNDO

    /**
     * The tag of the action [notice]'s message offers: "Show" of a recorded pass, "Turn on" of a hand-over, "Undo" of
     * a cleared curve; null for a notice that only says why.
     */
    fun noticeAction(notice: AutomationNotice): String? = when (notice) {
        is AutomationNotice.Recorded -> NOTICE_SHOW
        is AutomationNotice.HandedOver -> NOTICE_TURN_ON
        is AutomationNotice.Cleared -> NOTICE_UNDO
        is AutomationNotice.CurveFull -> null
    }

    /** The lane of the track in row [row]: the plot that takes the taps and the drags. */
    fun lane(row: Int): String = PerfAnchors.automationLane(row)

    /** The parts of a lane's header, by the row. */
    fun setting(row: Int): String = PerfAnchors.automationSetting(row)
    fun switch(row: Int): String = PerfAnchors.automationSwitch(row)
    fun record(row: Int): String = PerfAnchors.automationRecord(row)
    fun menu(row: Int): String = PerfAnchors.automationMenu(row)
    fun close(row: Int): String = PerfAnchors.automationClose(row)

    /** The track's name on the strip of row [row] where the strip stands in the track's place (a window shorter than 480 dp). */
    fun track(row: Int): String = "${lane(row)}.track"

    /** A row of the lane's menu: `selectAll`, `clear`, `addPoint`. */
    fun laneMenuEntry(entry: String): String = PerfAnchors.automationLaneMenuEntry(entry)

    /** The lane's menu as a secondary click on the lane opens it, at the pointer: the list itself, which its rows' tags begin with. */
    const val LANE_MENU = "automation.lane.menu"

    /** The menu a secondary click on a point opens, at the pointer, and a row of it: `delete`. */
    const val POINT_MENU = "automation.point.menu"
    fun pointMenuEntry(entry: String): String = "$POINT_MENU.$entry"

    /** The list of a lane's settings, which every row's tag begins with. */
    const val LIST = "automation.list"

    /** A row of the list of settings (`volume`, `pan`, `effect.0.mix`) and an effect's row in it. */
    fun listEntry(key: String): String = PerfAnchors.automationListEntry(key)
    fun listEffect(index: Int): String = PerfAnchors.automationListEffect(index)

    /** The settings of the effect at [effect] in the rack, from 0: the list that takes the first one's place when the effect's row is chosen. */
    fun listSettings(effect: Int): String = "${listEffect(effect)}.settings"

    /**
     * The row of the knob [key] among the settings of the effect at [effect]: `automation.list.effect.0.mix`, and an
     * equaliser's with its band counted from 1 as on screen, `automation.list.effect.1.band3.frequency`.
     */
    fun listSetting(effect: Int, key: SettingKey): String {
        val band = key.band
        val setting = if (band == null) key.name else "band${band + 1}.${key.name}"
        return "${listEffect(effect)}.$setting"
    }

    /** The point at [index] of the curve in row [row], and the bend handle after it. */
    fun point(row: Int, index: Int): String = PerfAnchors.automationPoint(row, index)
    fun bend(row: Int, index: Int): String = PerfAnchors.automationBend(row, index)

    /** A row of a control's menu: `show`, `record`, `switch`, `clear`. */
    fun controlMenuEntry(entry: String): String = PerfAnchors.automationControlMenuEntry(entry)
}
