package audio.tembra.ui.automation

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.EffectSettingScale
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.SettingScale
import audio.tembra.core.automation.VolumeScale
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.Beats
import audio.tembra.core.project.TrackId
import audio.tembra.ui.designsystem.averageColorAt
import audio.tembra.ui.designsystem.distanceTo
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The lane's header as its strip arranges it (feature 015, contracts/automation-ui.md §2, §5 and §7; spec FR-011,
 * FR-016, FR-031, FR-038, FR-042, FR-044; T050, T067): the setting button with the setting's name and its value in
 * the setting's own unit, the automation switch with its state, unavailable while the setting has no curve, "Record
 * moves", lit in the record colour while its setting is armed and unavailable while a take runs, the menu's button
 * "More", and Close; what each reports; the 44 dp touch areas; the hover states and the tooltips, driven through an
 * injected interaction source; the name that is shortened where the strip is narrower than its content, and never a
 * control; the header column's own arrangement of the same parts; and the value drawn from its source while the
 * project plays, written again only when it changes.
 *
 * With points of the lane's curve selected (spec FR-024, FR-053; T077) the point bar stands in the place of the switch,
 * "Record moves", the menu's button and Close: what it shows and reports through the lane's callbacks, and how the
 * strip shares a phone's 360 dp between the setting button, the bar's five buttons and its readout, at twice the font
 * size too: beside the readout the setting's value gives way before its name does, and it is back as soon as no point
 * is selected. In the short arrangement the strip leads with the track's colour and name, which give way before the
 * setting's name and never before a control. The bar's own parts are `PointBarTest`'s.
 *
 * In the header column (spec FR-024, FR-053, FR-054; contracts/automation-ui.md §2) the bar stands under the controls
 * in two rows and takes the place of none of them: where each of its parts stands, in a column that reads from the
 * right too and in one that has a pixel or two less than its rows, what it shows and reports, that it is unavailable
 * while a take runs under a switch and a Close that still answer, and that at twice the font size every part of the
 * column keeps its touch area and its row, the long name shortened with its beginning and its end kept. A phone's
 * strip at twice the font size keeps its controls whole in the same way.
 *
 * The setting button opens the list of its row's settings (spec FR-012, FR-038; T088) in the strip and in the header
 * column, also while a take runs and while points are selected; a setting chosen there is reported with the lane's
 * row; and the list, which hangs from the button, moves no part of the header. The list's own rows are
 * `SettingListTest`'s.
 *
 * The menu (spec FR-028, FR-038, FR-044; contracts/automation-ui.md §5) hangs from its button between "Record moves"
 * and Close, in the strip and in the header column: "Select all" above "Clear automation", each reported with the
 * lane's setting and each listed whatever the lane shows. "Clear automation" is unavailable while the setting has no
 * curve and while a take runs; "Select all" without points, while a take runs and while a pass holds the lane's
 * curve (T103). The open menu moves no part of the header and leaves the list of settings closed.
 */
@OptIn(ExperimentalTestApi::class)
class LaneHeaderTest {

    private val turned = mutableListOf<Pair<AutomationTarget, Boolean>>()
    private val closed = mutableListOf<RackTarget>()
    private val armings = mutableListOf<Pair<AutomationTarget, Boolean>>()
    private val steps = mutableListOf<Int>()
    private val nudges = mutableListOf<Int>()
    private var deletions = 0
    private val chosen = mutableListOf<Pair<RackTarget, AutomationTarget>>()
    private val cleared = mutableListOf<AutomationTarget>()
    private val selectedAll = mutableListOf<AutomationTarget>()
    private val callbacks = AutomationCallbacks.None.copy(
        onSetOn = { target, on -> turned += target to on },
        onClear = { cleared += it },
        onSelectAll = { selectedAll += it },
        onCloseLane = { closed += it },
        onChooseSetting = { owner, target -> chosen += owner to target },
        onArm = { target, armed -> armings += target to armed },
        onStep = { steps += it },
        onNudge = { nudges += it },
        onDeleteSelection = { deletions += 1 },
    )
    private var pixelDensity: Density = Density(1f)
    private var recordColour = Color.Unspecified
    private var restColour = Color.Unspecified
    private var trackColours: List<Color> = emptyList()

    /** The readout's rooms in pixels, as [setStripIn] composed them: a case's ground for the arrangement it expects. */
    private var readoutRoom: ReadoutRoom? = null

    private val track = TrackId("t1")
    private val volume = AutomationTarget.TrackVolume(track)
    private val fade = AutomationCurve(on = true, points = persistentListOf(AutomationPoint(Beats(0.0), 0f), AutomationPoint(Beats(8.0), -12f)))

    /** A ride of four points, for the cases that select a whole curve. */
    private val ride = AutomationCurve(
        on = true,
        points = persistentListOf(AutomationPoint(Beats(0.0), -6f), AutomationPoint(Beats(2.0), -12f), AutomationPoint(Beats(4.0), -9f), AutomationPoint(Beats(8.0), -20f)),
    )
    private val pan = AutomationTarget.TrackPan(track)
    private val reverbMix = AutomationTarget.EffectKnob(RackTarget.Track(track), EffectId("e1"), SettingKey.of(ReverbSettings.Mix))

    /** The list of a track with a reverb: its volume, which follows a curve, its pan, and the reverb with its Mix. */
    private val settings = LaneListUi(
        fixed = persistentListOf(
            LaneEntryUi(target = volume, label = AutomationCopy.volume, mark = AutomationMark.On),
            LaneEntryUi(target = pan, label = AutomationCopy.pan),
        ),
        effects = persistentListOf(
            LaneEffectUi(effect = EffectId("e1"), index = 0, label = "Reverb", entries = persistentListOf(LaneEntryUi(target = reverbMix, label = "Mix"))),
        ),
    )

    /** The lane of a track's volume at −6 dB: with [curve] it follows it or not as [on] says, without one it has nothing to switch. */
    private fun volumeLane(curve: AutomationCurve? = fade, on: Boolean = curve != null, title: String = AutomationCopy.volume, scale: SettingScale = VolumeScale) = LaneUi(
        owner = RackTarget.Track(track),
        target = volume,
        title = title,
        ownerName = "Track 1",
        curve = curve?.copy(on = on),
        scale = scale,
        plain = -6f,
        on = on,
    )

    private fun ComposeUiTest.setStrip(lane: LaneUi, width: Dp = WIDE, live: LiveValue? = null, playing: Boolean = false) {
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                recordColour = TembraTheme.daw.record
                restColour = TembraTheme.colors.onSurfaceVariant
                Box(Modifier.width(width).background(TembraTheme.colors.surface)) {
                    LaneStrip(lane = lane, row = ROW, live = live, callbacks = callbacks, playing = playing)
                }
            }
        }
    }

    /** [volumeLane] with points of its curve selected: [count] of them from the point at [first]. */
    private fun selectedLane(first: Int = 1, count: Int = 1) = volumeLane().copy(selection = PointSelection(volume, first, count))

    /** The lane of an equaliser's third band's frequency, the longest name a setting has, with a point off the beat selected. */
    private fun frequencyLane(): LaneUi {
        val frequency = EqSettings.frequency(2)
        val rack = RackTarget.Track(track)
        val target = AutomationTarget.EffectKnob(rack, EffectId("e1"), SettingKey.of(frequency))
        return LaneUi(
            owner = rack,
            target = target,
            title = EQ_TITLE,
            ownerName = "Track 1",
            curve = AutomationCurve(on = true, points = persistentListOf(AutomationPoint(Beats(0.0), 450f), AutomationPoint(Beats(34.5), 12_500f))),
            scale = EffectSettingScale.of(frequency),
            plain = 450f,
            on = true,
            selection = PointSelection(target, first = 1),
        )
    }

    /**
     * The strip as its row makes it, as wide as a window of [width] whatever the device's own, at [fontScale] times the
     * usual font size; with the readout's rooms, for the cases whose ground they are. It begins at the window's own
     * start, so what leads it (the track's disc, which three cases probe by its colour) is drawn on a device whose
     * window is narrower than [width], where a strip held in the middle would be cut at both ends.
     */
    private fun ComposeUiTest.setStripIn(
        width: Dp,
        lane: LaneUi,
        fontScale: Float = 1f,
        signature: TimeSignature = TimeSignature.Default,
        leadsWithTrack: Boolean = false,
    ) {
        setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = fontScale)) {
                TembraTheme {
                    pixelDensity = LocalDensity.current
                    trackColours = TembraTheme.daw.trackTints
                    readoutRoom = rememberReadoutRoom(lane.scale)
                    Box(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).requiredWidth(width).background(TembraTheme.colors.surface).testTag(STRIP)) {
                        LaneStrip(
                            lane = lane,
                            row = ROW,
                            live = null,
                            callbacks = callbacks,
                            modifier = Modifier.fillMaxWidth(),
                            signature = signature,
                            leadsWithTrack = leadsWithTrack,
                        )
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.boundsOf(tag: String): DpRect = onNodeWithTag(tag).getUnclippedBoundsInRoot()

    private fun ComposeUiTest.sizeOf(tag: String): IntSize = onNodeWithTag(tag).fetchSemanticsNode().size

    /** The parts tagged [parts] stand from the strip's leading edge each beside the last, none over another, and all inside the strip. */
    private fun ComposeUiTest.assertStandInTheStrip(parts: List<String>) {
        val strip = boundsOf(STRIP)
        val bounds = parts.map { boundsOf(it) }
        assertTrue(bounds.first().left >= strip.left - EDGE, "${parts.first()} begins at ${bounds.first().left}, before the strip (${strip.left})")
        for (index in 1 until parts.size) {
            assertTrue(bounds[index - 1].right <= bounds[index].left + EDGE, "${parts[index - 1]} (${bounds[index - 1].right}) runs under ${parts[index]} (${bounds[index].left})")
        }
        assertTrue(bounds.last().right <= strip.right + EDGE, "${parts.last()} leaves the strip: ${bounds.last().right} of ${strip.right}")
        for (index in parts.indices) {
            assertTrue(
                bounds[index].top >= strip.top - EDGE && bounds[index].bottom <= strip.bottom + EDGE,
                "${parts[index]} leaves the strip's height: ${bounds[index].top} to ${bounds[index].bottom} of ${strip.top} to ${strip.bottom}",
            )
        }
    }

    /**
     * [lane], which has points selected, in a phone's strip at [fontScale] times the usual font size (spec FR-053),
     * and what holds there whichever parts give way: the strip keeps its height; the setting button and the bar's five
     * buttons keep their touch areas and stand each beside the last inside the strip, the readout between "−" and
     * "+"; and the button's words for a screen reader are its name and its value whether the value is on show or not.
     * Gives the readout's size, which is nothing where it is left out.
     */
    private fun ComposeUiTest.assertThePhonesStripHoldsItsBar(lane: LaneUi, fontScale: Float): IntSize {
        setStripIn(PHONE, lane, fontScale)
        onNodeWithTag(STRIP).assertHeightIsEqualTo(STRIP_HEIGHT)
        for (tag in BAR + AutomationTestTags.setting(ROW)) onNodeWithTag(tag).assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)
        assertStandInTheStrip(listOf(AutomationTestTags.setting(ROW), AutomationTestTags.BAR_LOWER, AutomationTestTags.BAR_READOUT) + BAR.drop(1))
        onNodeWithTag(AutomationTestTags.setting(ROW))
            .assertContentDescriptionEquals(AutomationCopy.settingButton(lane.title, lane.scale.format(lane.value)))
            .assertHasClickAction()
        return sizeOf(AutomationTestTags.BAR_READOUT)
    }

    /**
     * True while the setting button shows its value, which reads [value]. Left out, the value's text is still composed
     * and is not placed: nothing of it is drawn and it takes no room.
     */
    private fun ComposeUiTest.showsItsValue(value: String): Boolean = onNodeWithText(value, useUnmergedTree = true).fetchSemanticsNode().layoutInfo.isPlaced

    /** The setting button keeps no room for a value: it is as wide as its [name]'s words and its padding, to the rounding of each. */
    private fun ComposeUiTest.assertTheSettingButtonHoldsItsNameAlone(name: String) {
        val button = sizeOf(AutomationTestTags.setting(ROW)).width
        val words = onNodeWithText(name, useUnmergedTree = true).fetchSemanticsNode().size.width
        val padding = with(pixelDensity) { SETTING_PADDING.roundToPx() }
        assertTrue(words >= button - padding - ROUNDING, "the button keeps room beside its name: $button px wide, its name $words px and its padding $padding px")
    }

    /** Whether two lines of the readout's type fit the strip's height at the font size [setStripIn] composed: the ground of a case's arrangement. */
    private fun twoLinesFitTheStrip(): Boolean = checkNotNull(readoutRoom).stacks(with(pixelDensity) { STRIP_HEIGHT.roundToPx() })

    /** The header column's arrangement, as wide as the column is. */
    private fun ComposeUiTest.setColumn(lane: LaneUi, width: Dp = NARROW) {
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                Box(Modifier.width(width).background(TembraTheme.colors.surface)) {
                    LaneColumn(lane = lane, row = ROW, live = null, callbacks = callbacks)
                }
            }
        }
    }

    /**
     * The header column's arrangement in a column of its own width, the box tagged [COLUMN], at [fontScale] times the
     * usual font size, with the project's [signature] and in the reading order [direction]. [lane] is read while the
     * column is composed, so a case that keeps its lane in a state changes what the column shows. With [short] the box
     * has that many pixels less than the column's four rows, as a track's row has where the rows were rounded up to
     * whole pixels each.
     */
    private fun ComposeUiTest.setColumnIn(
        fontScale: Float = 1f,
        signature: TimeSignature = TimeSignature.Default,
        direction: LayoutDirection = LayoutDirection.Ltr,
        short: Int = 0,
        lane: () -> LaneUi,
    ) {
        setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = fontScale)) {
                TembraTheme {
                    pixelDensity = LocalDensity.current
                    // A box that is given no such limit is as tall as its column.
                    val room = if (short > 0) Modifier.heightIn(max = with(LocalDensity.current) { (TARGET.roundToPx() * COLUMN_ROWS - short).toDp() }) else Modifier
                    CompositionLocalProvider(LocalLayoutDirection provides direction) {
                        Box(Modifier.width(NARROW).then(room).background(TembraTheme.colors.surface).testTag(COLUMN)) {
                            LaneColumn(lane = lane(), row = ROW, live = null, callbacks = callbacks, modifier = Modifier.fillMaxWidth(), signature = signature)
                        }
                    }
                }
            }
        }
    }

    /**
     * Where the part tagged [tag] stands in the box tagged [COLUMN], in whole pixels from the box's top left corner.
     * In pixels, since the column's rows are a touch target rounded to whole pixels each: four of them are not four
     * times 44 dp on a screen whose density is not a whole number.
     */
    private fun ComposeUiTest.placeInTheColumn(tag: String): IntRect {
        val column = onNodeWithTag(COLUMN).fetchSemanticsNode().positionInRoot
        val node = onNodeWithTag(tag).fetchSemanticsNode()
        val left = (node.positionInRoot.x - column.x).roundToInt()
        val top = (node.positionInRoot.y - column.y).roundToInt()
        return IntRect(left, top, left + node.size.width, top + node.size.height)
    }

    /** A touch target in the pixels the column's rows are made of. */
    private fun rowPx(): Int = with(pixelDensity) { TARGET.roundToPx() }

    /** [place] is a whole touch target that begins [left] and [top] pixels into the column, to a pixel. */
    private fun assertIsATargetAt(what: String, place: IntRect, left: Int, top: Int) {
        val row = rowPx()
        assertTrue(
            place.left in (left - PLACE)..(left + PLACE) && place.top in (top - PLACE)..(top + PLACE) && place.width in (row - PLACE)..(row + PLACE) && place.height in (row - PLACE)..(row + PLACE),
            "$what stands at $place, not as a target of $row px at $left, $top",
        )
    }

    private fun ComposeUiTest.setPart(part: @Composable () -> Unit) {
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                Box(Modifier.background(TembraTheme.colors.surface)) { part() }
            }
        }
    }

    /** The colour [dx] and [dy] inside the node tagged [tag], from its top-left corner. */
    private fun ComposeUiTest.colourIn(tag: String, dx: Dp, dy: Dp): Color {
        val node = onNodeWithTag(tag)
        val bounds = node.getUnclippedBoundsInRoot()
        return node.averageColorAt(node.captureToImage(), DpOffset(bounds.left + dx, bounds.top + dy), pixelDensity, radius = 0)
    }

    /** The layout of the one text that reads [text], which its node keeps whole however it is drawn. */
    private fun ComposeUiTest.layoutOf(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { val _ = it(layouts) }
        return layouts.single()
    }

    /** What a layout was given and what it made of it, for a failure's message. */
    private fun TextLayoutResult.told(): String =
        "size $size, constraints ${layoutInput.constraints}, softWrap ${layoutInput.softWrap}, laid out ${multiParagraph.width} by ${multiParagraph.height}, " +
            "asks ${multiParagraph.maxIntrinsicWidth}, $lineCount line(s), past its lines ${multiParagraph.didExceedMaxLines}, width $didOverflowWidth, height $didOverflowHeight"

    /**
     * True when the text stands on one line as wide as its words ask. `hasVisualOverflow` cannot tell it here: the
     * layout a test is handed for a plain text was measured at the widest the text could have had (756 px on the
     * Pixel 6 Pro for a value 138 px wide), so its paragraph is always wider than the node and reads as cut off.
     */
    private fun TextLayoutResult.isWhole(): Boolean = lineCount == 1 && !multiParagraph.didExceedMaxLines && size.width >= multiParagraph.maxIntrinsicWidth

    /** True when the text was given the width it asks for on one line. */
    private fun TextLayoutResult.hasItsRoom(): Boolean = layoutInput.constraints.maxWidth >= multiParagraph.maxIntrinsicWidth

    /** True when two captures of one node differ anywhere by more than a rounding. */
    private fun ImageBitmap.differsFrom(other: ImageBitmap): Boolean {
        if (width != other.width || height != other.height) return true
        val mine = toPixelMap()
        val theirs = other.toPixelMap()
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (mine[x, y].distanceTo(theirs[x, y]) > PIXEL_TOLERANCE) return true
            }
        }
        return false
    }

    // --- The setting button (FR-011, FR-016) --------------------------------------------------------------------------

    @Test
    fun theSettingButtonShowsTheSettingsNameAndItsValue() = runComposeUiTest {
        setStrip(volumeLane())
        val value = VolumeScale.format(-6f)
        onNodeWithTag(AutomationTestTags.setting(ROW))
            .assertContentDescriptionEquals(AutomationCopy.settingButton("Volume", value))
            .assertHasClickAction()
        onNodeWithText("Volume", useUnmergedTree = true).assertExists()
        onNodeWithText(value, useUnmergedTree = true).assertExists()
    }

    @Test
    fun anEffectsSettingReadsWithItsEffectAndInItsOwnUnit() = runComposeUiTest {
        val tone = DistortionSettings.Tone
        val rack = RackTarget.Track(track)
        val lane = LaneUi(
            owner = rack,
            target = AutomationTarget.EffectKnob(rack, EffectId("e1"), SettingKey.of(tone)),
            title = "Distortion · Tone",
            ownerName = "Track 1",
            curve = null,
            scale = EffectSettingScale.of(tone),
            plain = 3200f,
            on = false,
        )
        setStrip(lane)
        val value = tone.format(3200f)
        onNodeWithTag(AutomationTestTags.setting(ROW)).assertContentDescriptionEquals(AutomationCopy.settingButton("Distortion · Tone", value))
        onNodeWithText("Distortion · Tone", useUnmergedTree = true).assertExists()
        onNodeWithText(value, useUnmergedTree = true).assertExists()
    }

    @Test
    fun theValueOnShowIsTheOneAtTheSessionsPlace() = runComposeUiTest {
        // The curve's value where the session stands, not the setting's stored one, while the setting follows its curve.
        setStrip(volumeLane().copy(value = -9f))
        onNodeWithTag(AutomationTestTags.setting(ROW)).assertContentDescriptionEquals(AutomationCopy.settingButton("Volume", VolumeScale.format(-9f)))
    }

    // --- The automation switch (FR-042) -------------------------------------------------------------------------------

    @Test
    fun theSwitchReadsAutomationOnAndTurnsTheCurveOff() = runComposeUiTest {
        setStrip(volumeLane(on = true))
        onNodeWithTag(AutomationTestTags.switch(ROW))
            .assertContentDescriptionEquals(AutomationCopy.automation)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertIsOn()
            .assertIsEnabled()
            .performClick()
        assertEquals(listOf<Pair<AutomationTarget, Boolean>>(volume to false), turned)
    }

    @Test
    fun theSwitchReadsAutomationOffAndTurnsTheCurveOn() = runComposeUiTest {
        setStrip(volumeLane(on = false))
        onNodeWithTag(AutomationTestTags.switch(ROW))
            .assertContentDescriptionEquals(AutomationCopy.automation)
            .assertIsOff()
            .assertIsEnabled()
            .performClick()
        assertEquals(listOf<Pair<AutomationTarget, Boolean>>(volume to true), turned)
    }

    @Test
    fun withoutACurveTheSwitchIsUnavailable() = runComposeUiTest {
        setStrip(volumeLane(curve = null))
        onNodeWithTag(AutomationTestTags.switch(ROW))
            .assertContentDescriptionEquals(AutomationCopy.automation)
            .assertIsOff()
            .assertIsNotEnabled()
            .performClick()
        assertTrue(turned.isEmpty(), "a setting without a curve was switched: $turned")
    }

    // --- "Record moves" (FR-031, FR-038) --------------------------------------------------------------------------------

    @Test
    fun recordMovesArmsTheLanesSetting() = runComposeUiTest {
        setStrip(volumeLane())
        onNodeWithTag(AutomationTestTags.record(ROW))
            .assertContentDescriptionEquals(AutomationCopy.recordMoves)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertIsEnabled()
            .assertHasClickAction()
            .performClick()
        assertEquals(listOf<Pair<AutomationTarget, Boolean>>(volume to true), armings)
        // At rest the ring and its dot are the header's own grey, not the record colour.
        assertTrue(colourIn(AutomationTestTags.record(ROW), 22.dp, 22.dp).distanceTo(restColour) <= PIXEL_TOLERANCE, "the dot at rest is not the header's grey")
    }

    @Test
    fun whileItsSettingIsArmedRecordMovesIsLitInTheRecordColourAndDisarms() = runComposeUiTest {
        setStrip(volumeLane().copy(armed = true))
        onNodeWithTag(AutomationTestTags.record(ROW))
            .assertContentDescriptionEquals(AutomationCopy.recordState(armed = true))
            .assertIsEnabled()
        // The dot at the target's centre and the ring eight dp from it.
        val dot = colourIn(AutomationTestTags.record(ROW), 22.dp, 22.dp)
        val ring = colourIn(AutomationTestTags.record(ROW), 14.dp, 22.dp)
        assertTrue(dot.distanceTo(recordColour) <= PIXEL_TOLERANCE, "the dot of an armed setting is $dot, not the record colour $recordColour")
        assertTrue(ring.distanceTo(recordColour) <= PIXEL_TOLERANCE, "the ring of an armed setting is $ring, not the record colour $recordColour")

        onNodeWithTag(AutomationTestTags.record(ROW)).performClick()
        assertEquals(listOf<Pair<AutomationTarget, Boolean>>(volume to false), armings)
    }

    /** Spec FR-038: while a count-in or a take runs nothing is armed; the switch and Close keep working. */
    @Test
    fun whileATakeRunsRecordMovesIsUnavailable() = runComposeUiTest {
        setStrip(volumeLane().copy(locked = true))
        onNodeWithTag(AutomationTestTags.record(ROW))
            .assertContentDescriptionEquals(AutomationCopy.recordMoves)
            .assertIsNotEnabled()
            .performClick()
        assertTrue(armings.isEmpty(), "a setting was armed while a take runs: $armings")
        assertTrue(colourIn(AutomationTestTags.record(ROW), 22.dp, 22.dp).distanceTo(restColour) > PIXEL_TOLERANCE, "an unavailable button is drawn as an available one")

        onNodeWithTag(AutomationTestTags.switch(ROW)).assertIsEnabled().performClick()
        onNodeWithTag(AutomationTestTags.close(ROW)).performClick()
        assertEquals(listOf<Pair<AutomationTarget, Boolean>>(volume to false), turned)
        assertEquals(listOf<RackTarget>(RackTarget.Track(track)), closed)
    }

    // --- Close --------------------------------------------------------------------------------------------------------

    @Test
    fun closeHidesTheTracksLane() = runComposeUiTest {
        setStrip(volumeLane())
        onNodeWithTag(AutomationTestTags.close(ROW))
            .assertContentDescriptionEquals(AutomationCopy.hideAutomation)
            .assertHasClickAction()
            .performClick()
        assertEquals(listOf<RackTarget>(RackTarget.Track(track)), closed)
    }

    @Test
    fun theMasterRowsCloseSaysWhatItHides() = runComposeUiTest {
        setStrip(volumeLane().copy(owner = RackTarget.Master, target = AutomationTarget.MasterVolume, title = AutomationCopy.masterVolume, ownerName = "Master"))
        onNodeWithTag(AutomationTestTags.close(ROW)).assertContentDescriptionEquals(AutomationCopy.hideMasterAutomation).performClick()
        assertEquals(listOf<RackTarget>(RackTarget.Master), closed)
    }

    // --- Sizes (FR-011; constitution, Principle IV) -------------------------------------------------------------------

    @Test
    fun everyControlHasATouchAreaOfFortyFourDp() = runComposeUiTest {
        setStrip(volumeLane())
        for (tag in listOf(AutomationTestTags.setting(ROW), AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.menu(ROW), AutomationTestTags.close(ROW))) {
            onNodeWithTag(tag).assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)
        }
    }

    /** The strip is as wide as its window, a phone's at the least: there a long name gives way to the five controls. */
    @Test
    fun whereTheStripIsNarrowTheNameIsShortenedAndNeverAControl() = runComposeUiTest {
        setStrip(volumeLane(title = LONG_TITLE).copy(value = -60f))
        val setting = onNodeWithTag(AutomationTestTags.setting(ROW)).getUnclippedBoundsInRoot()
        val switch = onNodeWithTag(AutomationTestTags.switch(ROW)).getUnclippedBoundsInRoot()
        val record = onNodeWithTag(AutomationTestTags.record(ROW)).getUnclippedBoundsInRoot()
        val menu = onNodeWithTag(AutomationTestTags.menu(ROW)).getUnclippedBoundsInRoot()
        val close = onNodeWithTag(AutomationTestTags.close(ROW)).getUnclippedBoundsInRoot()
        for (tag in listOf(AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.menu(ROW), AutomationTestTags.close(ROW))) {
            onNodeWithTag(tag).assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)
        }
        onNodeWithTag(AutomationTestTags.setting(ROW)).assertWidthIsAtLeast(TARGET)
        // From the leading edge, each beside the last and all inside the strip.
        assertTrue(setting.right <= switch.left + EDGE, "the setting button (${setting.right}) runs under the switch (${switch.left})")
        assertTrue(switch.right <= record.left + EDGE, "the switch (${switch.right}) runs under \"Record moves\" (${record.left})")
        assertTrue(record.right <= menu.left + EDGE, "\"Record moves\" (${record.right}) runs under the menu's button (${menu.left})")
        assertTrue(menu.right <= close.left + EDGE, "the menu's button (${menu.right}) runs under Close (${close.left})")
        assertTrue(close.right <= WIDE + EDGE, "Close leaves the strip: ${close.right} of $WIDE")
        // The name gives way, its beginning and its end kept; the value is written whole.
        val name = layoutOf(LONG_TITLE)
        assertEquals(TextOverflow.MiddleEllipsis, name.layoutInput.overflow)
        assertEquals(1, name.layoutInput.maxLines)
        assertFalse(name.hasItsRoom(), "the name was not shortened in a strip of $WIDE")
        assertTrue(layoutOf(VolumeScale.format(-60f)).isWhole(), "the value was shortened: ${layoutOf(VolumeScale.format(-60f)).told()}")
    }

    /**
     * A fader moved while the project is stopped, a value that plays: the button's words change from one to the next,
     * some shorter and some longer, and the switch, "Record moves", the menu's button and Close stay where a finger
     * expects them.
     */
    @Test
    fun theControlsKeepTheirPlacesWhileTheValuesWordsChange() = runComposeUiTest {
        var lane by mutableStateOf(volumeLane().copy(value = 0f))
        setContent {
            TembraTheme {
                Box(Modifier.width(WIDE).background(TembraTheme.colors.surface)) {
                    LaneStrip(lane = lane, row = ROW, live = null, callbacks = callbacks)
                }
            }
        }
        val parts = listOf(AutomationTestTags.setting(ROW), AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.menu(ROW), AutomationTestTags.close(ROW))
        fun places() = parts.map { onNodeWithTag(it).getUnclippedBoundsInRoot() }
        onNodeWithText(VolumeScale.format(0f), useUnmergedTree = true).assertExists()
        val first = places()
        for (value in listOf(Float.NEGATIVE_INFINITY, -60f, -12.5f, 6f, -0.5f)) {
            lane = lane.copy(value = value)
            waitForIdle()
            onNodeWithText(VolumeScale.format(value), useUnmergedTree = true).assertExists()
            assertEquals(first, places(), "the parts' places with ${VolumeScale.format(value)} on the button, after ${VolumeScale.format(0f)}")
        }
    }

    /** An effect's setting has its own unit, whose readings differ in length more than a fader's: the same holds for it. */
    @Test
    fun theControlsKeepTheirPlacesWhileAnEffectsSettingChangesItsUnit() = runComposeUiTest {
        val tone = DistortionSettings.Tone
        val rack = RackTarget.Track(track)
        var lane by mutableStateOf(
            LaneUi(
                owner = rack,
                target = AutomationTarget.EffectKnob(rack, EffectId("e1"), SettingKey.of(tone)),
                title = "Distortion · Tone",
                ownerName = "Track 1",
                curve = null,
                scale = EffectSettingScale.of(tone),
                plain = tone.range.start,
                on = false,
            ),
        )
        setContent {
            TembraTheme {
                Box(Modifier.width(WIDE).background(TembraTheme.colors.surface)) {
                    LaneStrip(lane = lane, row = ROW, live = null, callbacks = callbacks)
                }
            }
        }
        val parts = listOf(AutomationTestTags.setting(ROW), AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.menu(ROW), AutomationTestTags.close(ROW))
        fun places() = parts.map { onNodeWithTag(it).getUnclippedBoundsInRoot() }
        val first = places()
        val lengths = mutableSetOf(tone.format(tone.range.start).length)
        for (step in 1..TRAVEL_STEPS) {
            val value = tone.valueOf(step.toFloat() / TRAVEL_STEPS)
            lane = lane.copy(value = value)
            waitForIdle()
            lengths += tone.format(value).length
            assertEquals(first, places(), "the parts' places with ${tone.format(value)} on the button, after ${tone.format(tone.range.start)}")
        }
        assertTrue(lengths.size > 1, "the test's own ground: every reading of the tone was as long as the first")
    }

    // --- The header column's arrangement (contracts/automation-ui.md §1, §2) ---------------------------------------------

    /** The column is narrower than the strip's one row of parts: the setting button has a row of its own above the controls. */
    @Test
    fun inTheHeaderColumnTheSettingStandsAboveTheControlsAndAllStayInside() = runComposeUiTest {
        setColumn(volumeLane(title = LONG_TITLE).copy(value = -60f))
        val setting = onNodeWithTag(AutomationTestTags.setting(ROW)).getUnclippedBoundsInRoot()
        val switch = onNodeWithTag(AutomationTestTags.switch(ROW)).getUnclippedBoundsInRoot()
        val record = onNodeWithTag(AutomationTestTags.record(ROW)).getUnclippedBoundsInRoot()
        val menu = onNodeWithTag(AutomationTestTags.menu(ROW)).getUnclippedBoundsInRoot()
        val close = onNodeWithTag(AutomationTestTags.close(ROW)).getUnclippedBoundsInRoot()
        for (tag in listOf(AutomationTestTags.setting(ROW), AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.menu(ROW), AutomationTestTags.close(ROW))) {
            onNodeWithTag(tag).assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)
        }
        assertTrue(setting.right <= NARROW + EDGE, "the setting button leaves the column: ${setting.right} of $NARROW")
        for ((name, bounds) in listOf("the switch" to switch, "\"Record moves\"" to record, "the menu's button" to menu, "Close" to close)) {
            assertTrue(setting.bottom <= bounds.top + EDGE, "the setting button (${setting.bottom}) runs over $name (${bounds.top})")
        }
        assertTrue(switch.right <= record.left + EDGE, "the switch (${switch.right}) runs under \"Record moves\" (${record.left})")
        assertTrue(record.right <= menu.left + EDGE, "\"Record moves\" (${record.right}) runs under the menu's button (${menu.left})")
        assertTrue(menu.right <= close.left + EDGE, "the menu's button (${menu.right}) runs under Close (${close.left})")
        assertTrue(close.right <= NARROW + EDGE, "Close leaves the column: ${close.right} of $NARROW")
        // Two rows, each a touch target high: what the row's geometry keeps for them under the track's header.
        assertTrue(close.bottom <= TARGET * 2 + EDGE, "the controls end at ${close.bottom}, under the two rows the column has")
        // The name gives way, its beginning and its end kept; the value is written whole.
        assertFalse(layoutOf(LONG_TITLE).hasItsRoom(), "the name was not shortened in a column of $NARROW")
        assertTrue(layoutOf(VolumeScale.format(-60f)).isWhole(), "the value was shortened: ${layoutOf(VolumeScale.format(-60f)).told()}")
    }

    @Test
    fun theHeaderColumnsPartsReportAsTheStripsDo() = runComposeUiTest {
        setColumn(volumeLane())
        onNodeWithTag(AutomationTestTags.setting(ROW)).assertContentDescriptionEquals(AutomationCopy.settingButton("Volume", VolumeScale.format(-6f)))
        onNodeWithTag(AutomationTestTags.switch(ROW)).assertIsOn().performClick()
        onNodeWithTag(AutomationTestTags.record(ROW)).assertContentDescriptionEquals(AutomationCopy.recordMoves).performClick()
        onNodeWithTag(AutomationTestTags.close(ROW)).assertContentDescriptionEquals(AutomationCopy.hideAutomation).performClick()
        assertEquals(listOf<Pair<AutomationTarget, Boolean>>(volume to false), turned)
        assertEquals(listOf<Pair<AutomationTarget, Boolean>>(volume to true), armings)
        assertEquals(listOf<RackTarget>(RackTarget.Track(track)), closed)
    }

    @Test
    fun inTheHeaderColumnATakeLeavesRecordMovesUnavailable() = runComposeUiTest {
        setColumn(volumeLane().copy(locked = true, armed = false))
        onNodeWithTag(AutomationTestTags.record(ROW)).assertIsNotEnabled().performClick()
        assertTrue(armings.isEmpty(), "a setting was armed while a take runs: $armings")
    }

    @Test
    fun whereThereIsRoomTheNameIsWrittenWhole() = runComposeUiTest {
        setStrip(volumeLane())
        assertTrue(layoutOf("Volume").hasItsRoom(), "the name was shortened in a strip of $WIDE")
        assertTrue(layoutOf(VolumeScale.format(-6f)).isWhole(), "the value was shortened: ${layoutOf(VolumeScale.format(-6f)).told()}")
    }

    // --- The point bar in the header column (FR-024, FR-053; contracts/automation-ui.md §2, §5) ---------------------------

    /**
     * The column has the room the strip has not: the bar stands under the controls, in two rows of a touch target
     * each, and the setting button and the four controls stand where they stood without it.
     */
    @Test
    fun inTheHeaderColumnThePointBarStandsUnderTheControlsInTwoRowsAndTakesNoPlaceOfTheirs() = runComposeUiTest {
        var lane by mutableStateOf(volumeLane())
        setColumnIn { lane }
        val controls = listOf(AutomationTestTags.setting(ROW), AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.menu(ROW), AutomationTestTags.close(ROW))
        val row = rowPx()
        val before = controls.map { placeInTheColumn(it) }
        for (tag in BAR + AutomationTestTags.BAR_READOUT) onNodeWithTag(tag).assertDoesNotExist()
        assertEquals(row * 2, sizeOf(COLUMN).height, "the column without a selection is its setting button over its controls")

        lane = selectedLane()
        waitForIdle()
        assertEquals(before, controls.map { placeInTheColumn(it) }, "the setting button's and the controls' places with a point selected")
        val width = sizeOf(COLUMN).width
        assertEquals(row * COLUMN_ROWS, sizeOf(COLUMN).height, "the column with its bar: two rows more")
        // The first row: "−" at the column's start, "+" at its end and the readout between them.
        val lower = placeInTheColumn(AutomationTestTags.BAR_LOWER)
        val raise = placeInTheColumn(AutomationTestTags.BAR_RAISE)
        assertIsATargetAt("\"−\"", lower, left = 0, top = row * 2)
        assertIsATargetAt("\"+\"", raise, left = width - row, top = row * 2)
        val readout = placeInTheColumn(AutomationTestTags.BAR_READOUT)
        assertTrue(readout.width > 0 && readout.height > 0, "the readout of a volume's point is left out of the column's bar")
        assertTrue(
            readout.left >= lower.right && readout.right <= raise.left && readout.top >= row * 2 && readout.bottom <= row * 3,
            "the readout $readout leaves its place between \"−\" $lower and \"+\" $raise in the bar's first row",
        )
        // The second row: "Earlier" and "Later" from the column's start, Delete at its end.
        assertIsATargetAt("\"Earlier\"", placeInTheColumn(AutomationTestTags.BAR_EARLIER), left = 0, top = row * 3)
        assertIsATargetAt("\"Later\"", placeInTheColumn(AutomationTestTags.BAR_LATER), left = row, top = row * 3)
        assertIsATargetAt("Delete", placeInTheColumn(AutomationTestTags.BAR_DELETE), left = width - row, top = row * 3)

        // The selection cleared, the bar is gone and nothing else has moved.
        lane = volumeLane()
        waitForIdle()
        for (tag in BAR + AutomationTestTags.BAR_READOUT) onNodeWithTag(tag).assertDoesNotExist()
        assertEquals(before, controls.map { placeInTheColumn(it) }, "the setting button's and the controls' places after the selection was cleared")
    }

    /**
     * The column's rows are a touch target rounded to whole pixels each, and a track's row is its 272 dp rounded once:
     * on a screen whose density is not a whole number the bar is given a pixel or two less than its two rows. Its
     * second row then ends at the bar's foot, so that nothing of the bar stands outside the track's row; the first row
     * stays where it is and every button is whole.
     */
    @Test
    fun aBarThatIsGivenTwoPixelsLessThanItsTwoRowsEndsItsSecondRowAtItsFoot() = runComposeUiTest {
        setColumnIn(short = 2) { selectedLane() }
        val row = rowPx()
        val width = sizeOf(COLUMN).width
        val height = sizeOf(COLUMN).height
        assertEquals(row * COLUMN_ROWS - 2, height, "the case's own ground: the column has two pixels less than its four rows")
        assertIsATargetAt("\"−\"", placeInTheColumn(AutomationTestTags.BAR_LOWER), left = 0, top = row * 2)
        assertIsATargetAt("\"+\"", placeInTheColumn(AutomationTestTags.BAR_RAISE), left = width - row, top = row * 2)
        assertIsATargetAt("\"Earlier\"", placeInTheColumn(AutomationTestTags.BAR_EARLIER), left = 0, top = height - row)
        assertIsATargetAt("\"Later\"", placeInTheColumn(AutomationTestTags.BAR_LATER), left = row, top = height - row)
        assertIsATargetAt("Delete", placeInTheColumn(AutomationTestTags.BAR_DELETE), left = width - row, top = height - row)
        for (tag in listOf(AutomationTestTags.BAR_EARLIER, AutomationTestTags.BAR_LATER, AutomationTestTags.BAR_DELETE)) {
            val place = placeInTheColumn(tag)
            assertTrue(place.bottom <= height, "$tag $place stands outside a column of $height px")
        }
    }

    /** A selection the curve does not have counts as none in the column too, as in the lane. */
    @Test
    fun inTheHeaderColumnASelectionTheCurveDoesNotHaveShowsNoBar() = runComposeUiTest {
        var lane by mutableStateOf(selectedLane())
        setColumnIn { lane }
        onNodeWithTag(AutomationTestTags.BAR_DELETE).assertExists()
        val none = listOf(
            "a run past the curve's last point" to volumeLane().copy(selection = PointSelection(volume, first = 1, count = 2)),
            "a point before the first" to volumeLane().copy(selection = PointSelection(volume, first = -1)),
            "a run of no points" to volumeLane().copy(selection = PointSelection(volume, first = 0, count = 0)),
            "a setting without a curve" to volumeLane(curve = null).copy(selection = PointSelection(volume, first = 0)),
        )
        for ((what, other) in none) {
            lane = other
            waitForIdle()
            val shown = (BAR + AutomationTestTags.BAR_READOUT).filter { onAllNodesWithTag(it).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(shown.isEmpty(), "$what shows the bar in the column: $shown")
            onNodeWithTag(AutomationTestTags.close(ROW)).assertExists()
        }
    }

    @Test
    fun theColumnsBarReadsOnePointInTheProjectsSignatureAndCountsSeveral() = runComposeUiTest {
        var lane by mutableStateOf(selectedLane())
        setColumnIn(signature = TimeSignature.ThreeFour) { lane }
        // The curve's second point: −12 dB on the ninth beat, which is the third bar's third in 3/4 and its first in 4/4.
        val inThree = AutomationCopy.pointReadout(PointReadout.of(Beats(8.0), -12f, VolumeScale, TimeSignature.ThreeFour))
        assertNotEquals(AutomationCopy.pointReadout(PointReadout.of(Beats(8.0), -12f, VolumeScale, TimeSignature.FourFour)), inThree, "the case's own ground")
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals(inThree)
        onNodeWithTag(AutomationTestTags.BAR_DELETE).assertContentDescriptionEquals(AutomationCopy.deletePoints(1))

        lane = selectedLane(first = 0, count = 2)
        waitForIdle()
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals("2 points")
        onNodeWithTag(AutomationTestTags.BAR_DELETE).assertContentDescriptionEquals("Delete 2 points")
    }

    @Test
    fun theColumnsBarStepsMovesAndRemovesAndTheControlsOverItStillAnswer() = runComposeUiTest {
        setColumnIn { selectedLane() }
        for (tag in BAR) onNodeWithTag(tag).assertIsEnabled().performClick()
        assertEquals(listOf(-1, 1), steps)
        assertEquals(listOf(-1, 1), nudges)
        assertEquals(1, deletions)
        assertTrue(turned.isEmpty() && armings.isEmpty() && closed.isEmpty(), "the column's bar reported as a control: $turned, $armings, $closed")

        onNodeWithTag(AutomationTestTags.switch(ROW)).assertIsOn().performClick()
        onNodeWithTag(AutomationTestTags.record(ROW)).performClick()
        onNodeWithTag(AutomationTestTags.close(ROW)).performClick()
        assertEquals(listOf<Pair<AutomationTarget, Boolean>>(volume to false), turned)
        assertEquals(listOf<Pair<AutomationTarget, Boolean>>(volume to true), armings)
        assertEquals(listOf<RackTarget>(RackTarget.Track(track)), closed)
        assertEquals(listOf(-1, 1), steps, "a control over the bar stepped the selection")
    }

    /**
     * Spec FR-038 and contracts/automation-ui.md §5: while a count-in or a take runs nothing is stepped, moved or
     * removed. In the column the bar takes no control's place, so it stays for what is selected, unavailable, under
     * the switch and Close, which keep working.
     */
    @Test
    fun whileATakeRunsTheColumnsBarIsUnavailableUnderControlsThatStillAnswer() = runComposeUiTest {
        val lane = selectedLane().copy(locked = true)
        setColumnIn { lane }
        for (tag in BAR) onNodeWithTag(tag).assertIsNotEnabled().performClick()
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals(AutomationCopy.pointReadout(PointReadout.of(Beats(8.0), -12f, VolumeScale, TimeSignature.Default)))
        assertTrue(steps.isEmpty() && nudges.isEmpty() && deletions == 0, "the column's bar reported while a take runs: $steps, $nudges, $deletions")

        onNodeWithTag(AutomationTestTags.switch(ROW)).assertIsEnabled().performClick()
        assertEquals(listOf(lane.target to !lane.on), turned)
        onNodeWithTag(AutomationTestTags.close(ROW)).assertIsEnabled().performClick()
        assertEquals(listOf(lane.owner), closed)
        onNodeWithTag(AutomationTestTags.record(ROW)).assertIsNotEnabled()
    }

    /** The lane's time runs from the left whatever the reading order is: the column is mirrored, "Earlier" and "Later" are not. */
    @Test
    fun inAColumnThatReadsFromTheRightEarlierStillStandsToTheLeftOfLater() = runComposeUiTest {
        setColumnIn(direction = LayoutDirection.Rtl) { selectedLane() }
        val row = rowPx()
        val width = sizeOf(COLUMN).width
        val earlier = placeInTheColumn(AutomationTestTags.BAR_EARLIER)
        val later = placeInTheColumn(AutomationTestTags.BAR_LATER)
        assertTrue(earlier.right <= later.left + PLACE, "\"Earlier\" $earlier stands to the right of \"Later\" $later")
        // The pair stands at the column's start, which is its right edge here, and the rest is mirrored with the column.
        assertIsATargetAt("\"Later\"", later, left = width - row, top = row * 3)
        assertIsATargetAt("\"Earlier\"", earlier, left = width - row * 2, top = row * 3)
        assertIsATargetAt("\"−\"", placeInTheColumn(AutomationTestTags.BAR_LOWER), left = width - row, top = row * 2)
        assertIsATargetAt("\"+\"", placeInTheColumn(AutomationTestTags.BAR_RAISE), left = 0, top = row * 2)
        assertIsATargetAt("Delete", placeInTheColumn(AutomationTestTags.BAR_DELETE), left = 0, top = row * 3)
    }

    /**
     * Spec FR-053, FR-054: at twice the font size the column is as tall as at the usual one, every part keeps its
     * touch area inside the column and its own row, the setting's long name is shortened with its beginning and its
     * end kept and its value is whole. The bar's readout is whole between "−" and "+" or left out, never cut.
     */
    @Test
    fun atTwiceTheFontSizeTheColumnsPartsAreWholeInTheirRowsAndTheLongNameIsShortened() = runComposeUiTest {
        val lane = frequencyLane()
        setColumnIn(fontScale = 2f) { lane }
        val row = rowPx()
        val width = sizeOf(COLUMN).width
        assertEquals(row * COLUMN_ROWS, sizeOf(COLUMN).height, "the column's height at twice the font size")

        // Each part in its row, from the column's top: the setting button, the controls, and the bar's two rows.
        val rows = listOf(
            listOf(AutomationTestTags.setting(ROW)),
            listOf(AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.menu(ROW), AutomationTestTags.close(ROW)),
            listOf(AutomationTestTags.BAR_LOWER, AutomationTestTags.BAR_RAISE),
            listOf(AutomationTestTags.BAR_EARLIER, AutomationTestTags.BAR_LATER, AutomationTestTags.BAR_DELETE),
        )
        for ((index, parts) in rows.withIndex()) {
            val places = parts.map { placeInTheColumn(it) }
            for ((part, place) in parts.zip(places)) {
                assertTrue(place.width >= row - PLACE && place.height >= row - PLACE, "$part is $place at twice the font size, less than a touch target of $row px")
                assertTrue(place.left >= -PLACE && place.right <= width + PLACE, "$part $place leaves the column of $width px")
                assertTrue(place.top >= row * index - PLACE && place.bottom <= row * (index + 1) + PLACE, "$part $place leaves row $index of the column, $row px high")
            }
            for (next in 1 until places.size) {
                assertTrue(places[next - 1].right <= places[next].left + PLACE, "${parts[next - 1]} ${places[next - 1]} runs under ${parts[next]} ${places[next]}")
            }
        }

        val name = layoutOf(EQ_TITLE)
        assertEquals(TextOverflow.MiddleEllipsis, name.layoutInput.overflow)
        assertEquals(1, name.layoutInput.maxLines)
        assertFalse(name.hasItsRoom(), "\"$EQ_TITLE\" is written whole in a column of $NARROW at twice the font size")
        val value = lane.scale.format(lane.value)
        assertTrue(showsItsValue(value), "the setting's value is left out of the column")
        assertTrue(layoutOf(value).isWhole(), "the setting's value was shortened: ${layoutOf(value).told()}")
        onNodeWithTag(AutomationTestTags.setting(ROW)).assertContentDescriptionEquals(AutomationCopy.settingButton(EQ_TITLE, value))

        // The readout is said whatever is drawn of it, and what is drawn is whole in its place or nothing.
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals(AutomationCopy.pointReadout(PointReadout.of(Beats(34.5), 12_500f, lane.scale, TimeSignature.Default)))
        val readout = placeInTheColumn(AutomationTestTags.BAR_READOUT)
        if (readout.width > 0) {
            val lower = placeInTheColumn(AutomationTestTags.BAR_LOWER)
            val raise = placeInTheColumn(AutomationTestTags.BAR_RAISE)
            assertTrue(
                readout.left >= lower.right && readout.right <= raise.left && readout.top >= row * 2 && readout.bottom <= row * 3,
                "the readout $readout leaves its place between \"−\" $lower and \"+\" $raise in the bar's first row",
            )
        }
    }

    // --- The list of settings (FR-012, FR-038; contracts/automation-ui.md §6) --------------------------------------------

    private fun ComposeUiTest.assertTheListIsClosed() {
        for (row in LIST_ROWS) onNodeWithTag(row).assertDoesNotExist()
    }

    /** A press on the setting button, which opens its list. */
    private fun ComposeUiTest.openTheList() {
        onNodeWithTag(AutomationTestTags.setting(ROW)).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.chooseInTheList(row: String) {
        onNodeWithTag(row).performClick()
        waitForIdle()
    }

    @Test
    fun theSettingButtonOpensTheListOfItsRowsSettings() = runComposeUiTest {
        setStrip(volumeLane().copy(settings = settings))
        assertTheListIsClosed()
        openTheList()
        // The lane's own setting is the checked one, and a mark stands as the list was given it.
        onNodeWithTag(LIST_VOLUME).assertTextEquals("Volume").assertContentDescriptionEquals("Volume, automated").assertIsSelected()
        onNodeWithTag(LIST_PAN).assertTextEquals("Pan").assertIsNotSelected()
        onNodeWithTag(AutomationTestTags.listEffect(0)).assertTextEquals("Reverb")
        assertTrue(chosen.isEmpty(), "opening the list chose a setting: $chosen")
        // The button is the lane's own all the while.
        onNodeWithTag(AutomationTestTags.setting(ROW)).assertContentDescriptionEquals(AutomationCopy.settingButton("Volume", VolumeScale.format(-6f)))
    }

    @Test
    fun aSettingChosenInTheListIsReportedWithTheLanesRow() = runComposeUiTest {
        setStrip(volumeLane().copy(settings = settings))
        openTheList()
        chooseInTheList(LIST_PAN)
        assertEquals(listOf<Pair<RackTarget, AutomationTarget>>(RackTarget.Track(track) to pan), chosen)
        assertTheListIsClosed()

        // An effect's setting, through the effect's own list.
        openTheList()
        chooseInTheList(AutomationTestTags.listEffect(0))
        assertEquals(1, chosen.size, "opening an effect chose a setting: $chosen")
        chooseInTheList(AutomationTestTags.listSetting(0, SettingKey.of(ReverbSettings.Mix)))
        assertEquals(listOf<Pair<RackTarget, AutomationTarget>>(RackTarget.Track(track) to pan, RackTarget.Track(track) to reverbMix), chosen)
        assertTheListIsClosed()
        assertTrue(turned.isEmpty() && armings.isEmpty() && closed.isEmpty(), "choosing a setting reported as another control: $turned, $armings, $closed")
    }

    @Test
    fun inTheHeaderColumnTheSettingButtonOpensTheListToo() = runComposeUiTest {
        setColumn(volumeLane().copy(settings = settings))
        assertTheListIsClosed()
        openTheList()
        onNodeWithTag(LIST_VOLUME).assertIsSelected()
        onNodeWithTag(AutomationTestTags.listEffect(0)).assertTextEquals("Reverb")
        chooseInTheList(LIST_PAN)
        assertEquals(listOf<Pair<RackTarget, AutomationTarget>>(RackTarget.Track(track) to pan), chosen)
        assertTheListIsClosed()
    }

    /** The Master row's list is the master's: its volume alone, and its own line where its rack is empty. */
    @Test
    fun theMasterRowsButtonOpensTheMastersList() = runComposeUiTest {
        val masters = LaneListUi(fixed = persistentListOf(LaneEntryUi(target = AutomationTarget.MasterVolume, label = AutomationCopy.masterVolume)))
        setStrip(volumeLane().copy(owner = RackTarget.Master, target = AutomationTarget.MasterVolume, title = AutomationCopy.masterVolume, ownerName = "Master", settings = masters))
        openTheList()
        onNodeWithTag(LIST_VOLUME).assertTextEquals("Master volume").assertIsSelected()
        onNodeWithTag(LIST_PAN).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.listEntry("noEffects")).assertTextEquals("No effects on the master").assertIsNotEnabled()
        chooseInTheList(LIST_VOLUME)
        assertEquals(listOf<Pair<RackTarget, AutomationTarget>>(RackTarget.Master to AutomationTarget.MasterVolume), chosen)
    }

    /** Spec FR-038: choosing the setting a lane shows keeps working while a count-in or a take runs, as the switch and Close do. */
    @Test
    fun theListOpensAndASettingIsChosenWhileATakeRuns() = runComposeUiTest {
        setStripIn(PHONE, selectedLane().copy(locked = true, settings = settings))
        onNodeWithTag(AutomationTestTags.record(ROW)).assertIsNotEnabled()
        openTheList()
        onNodeWithTag(LIST_VOLUME).assertIsEnabled().assertIsSelected()
        chooseInTheList(LIST_PAN)
        assertEquals(listOf<Pair<RackTarget, AutomationTarget>>(RackTarget.Track(track) to pan), chosen)
        assertTheListIsClosed()
    }

    @Test
    fun inTheHeaderColumnTheListOpensWhileATakeRuns() = runComposeUiTest {
        setColumn(volumeLane().copy(locked = true, settings = settings))
        openTheList()
        chooseInTheList(AutomationTestTags.listEffect(0))
        chooseInTheList(AutomationTestTags.listSetting(0, SettingKey.of(ReverbSettings.Mix)))
        assertEquals(listOf<Pair<RackTarget, AutomationTarget>>(RackTarget.Track(track) to reverbMix), chosen)
    }

    /** The point bar stands after the setting button and takes nothing of it: the button opens its list beside the bar. */
    @Test
    fun theListOpensWhilePointsAreSelectedAndTheBarKeepsItsPlace() = runComposeUiTest {
        setStripIn(PHONE, selectedLane().copy(settings = settings))
        val parts = listOf(AutomationTestTags.setting(ROW)) + BAR
        fun places() = parts.map { boundsOf(it) }
        val before = places()
        openTheList()
        onNodeWithTag(LIST_VOLUME).assertIsSelected()
        assertEquals(before, places(), "the open list moved the setting button or the bar")
        chooseInTheList(LIST_PAN)
        assertEquals(listOf<Pair<RackTarget, AutomationTarget>>(RackTarget.Track(track) to pan), chosen)
        assertTheListIsClosed()
        assertEquals(before, places(), "choosing a setting moved the setting button or the bar")
        assertTrue(steps.isEmpty() && nudges.isEmpty() && deletions == 0, "the list reported as the bar: $steps, $nudges, $deletions")
    }

    /** The list hangs from the button and is laid out in the button's own box: the strip's parts stand where they stood. */
    @Test
    fun theOpenListMovesNoPartOfTheStrip() = runComposeUiTest {
        setStrip(volumeLane(title = LONG_TITLE).copy(value = -60f, settings = settings))
        val parts = listOf(AutomationTestTags.setting(ROW), AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.menu(ROW), AutomationTestTags.close(ROW))
        fun places() = parts.map { boundsOf(it) }
        val before = places()
        openTheList()
        onNodeWithTag(LIST_VOLUME).assertExists()
        assertEquals(before, places(), "the open list moved a part of the strip")
        // The name is shortened and the value written whole, as without a list.
        assertFalse(layoutOf(LONG_TITLE).hasItsRoom(), "the name was not shortened in a strip of $WIDE")
        assertTrue(layoutOf(VolumeScale.format(-60f)).isWhole(), "the value was shortened: ${layoutOf(VolumeScale.format(-60f)).told()}")
    }

    // --- The menu (FR-038, FR-044; contracts/automation-ui.md §5) --------------------------------------------------------

    /** A press on the menu's button, which opens the menu. */
    private fun ComposeUiTest.openTheMenu() {
        onNodeWithTag(AutomationTestTags.menu(ROW)).performClick()
        waitForIdle()
    }

    @Test
    fun theMenuButtonIsNamedMoreAndStandsBetweenRecordMovesAndClose() = runComposeUiTest {
        setStrip(volumeLane())
        onNodeWithTag(AutomationTestTags.menu(ROW))
            .assertContentDescriptionEquals(AutomationCopy.more)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertIsEnabled()
            .assertHasClickAction()
        val record = boundsOf(AutomationTestTags.record(ROW))
        val menu = boundsOf(AutomationTestTags.menu(ROW))
        val close = boundsOf(AutomationTestTags.close(ROW))
        assertTrue(record.right <= menu.left + EDGE, "\"Record moves\" (${record.right}) does not stand before the menu's button (${menu.left})")
        assertTrue(menu.right <= close.left + EDGE, "the menu's button (${menu.right}) does not stand before Close (${close.left})")
        // Closed until it is asked for.
        onNodeWithTag(CLEAR).assertDoesNotExist()
    }

    @Test
    fun theMenuOffersClearAutomationAndReportsItWithTheLanesSetting() = runComposeUiTest {
        setStrip(volumeLane())
        openTheMenu()
        onNodeWithTag(CLEAR).assertTextEquals(AutomationCopy.clearAutomation).assertIsEnabled()
        assertTrue(cleared.isEmpty(), "opening the menu cleared a curve: $cleared")

        onNodeWithTag(CLEAR).performClick()
        waitForIdle()
        assertEquals(listOf<AutomationTarget>(volume), cleared)
        onNodeWithTag(CLEAR).assertDoesNotExist()
        assertTrue(turned.isEmpty() && armings.isEmpty() && closed.isEmpty() && chosen.isEmpty(), "clearing reported as another control: $turned, $armings, $closed, $chosen")
    }

    /** A setting without a curve has nothing to clear: the entry stays listed, reads as unavailable and reports nothing. */
    @Test
    fun withoutACurveClearAutomationIsUnavailable() = runComposeUiTest {
        setStrip(volumeLane(curve = null))
        onNodeWithTag(AutomationTestTags.menu(ROW)).assertIsEnabled()
        openTheMenu()
        onNodeWithTag(CLEAR).assertTextEquals(AutomationCopy.clearAutomation).assertIsNotEnabled().performClick()
        waitForIdle()
        assertTrue(cleared.isEmpty(), "a setting without a curve was cleared: $cleared")
    }

    /** Spec FR-038: while a count-in or a take runs no curve is cleared; the menu opens all the same and says so. */
    @Test
    fun whileATakeRunsClearAutomationIsUnavailable() = runComposeUiTest {
        setStrip(volumeLane().copy(locked = true))
        onNodeWithTag(AutomationTestTags.menu(ROW)).assertIsEnabled()
        openTheMenu()
        onNodeWithTag(CLEAR).assertTextEquals(AutomationCopy.clearAutomation).assertIsNotEnabled().performClick()
        waitForIdle()
        assertTrue(cleared.isEmpty(), "a curve was cleared while a take runs: $cleared")
    }

    /** The menu hangs from its button and is laid out in the button's own box: the strip's parts stand where they stood, and the list of settings stays closed. */
    @Test
    fun theOpenMenuMovesNoPartOfTheStripAndLeavesTheListOfSettingsClosed() = runComposeUiTest {
        setStrip(volumeLane(title = LONG_TITLE).copy(value = -60f, settings = settings))
        val parts = listOf(AutomationTestTags.setting(ROW), AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.menu(ROW), AutomationTestTags.close(ROW))
        fun places() = parts.map { boundsOf(it) }
        val before = places()
        openTheMenu()
        onNodeWithTag(CLEAR).assertExists()
        assertEquals(before, places(), "the open menu moved a part of the strip")
        assertTheListIsClosed()
        assertTrue(chosen.isEmpty(), "opening the menu chose a setting: $chosen")
    }

    /** The other way round: the list of settings opens from its own button and the menu stays closed. */
    @Test
    fun theOpenListOfSettingsLeavesTheMenuClosed() = runComposeUiTest {
        setStrip(volumeLane().copy(settings = settings))
        openTheList()
        onNodeWithTag(LIST_VOLUME).assertExists()
        onNodeWithTag(CLEAR).assertDoesNotExist()
        assertTrue(cleared.isEmpty(), "opening the list cleared a curve: $cleared")
    }

    @Test
    fun inTheHeaderColumnTheMenuOffersClearAutomationToo() = runComposeUiTest {
        setColumn(volumeLane())
        onNodeWithTag(AutomationTestTags.menu(ROW)).assertContentDescriptionEquals(AutomationCopy.more).assertIsEnabled()
        onNodeWithTag(CLEAR).assertDoesNotExist()
        openTheMenu()
        onNodeWithTag(CLEAR).assertTextEquals(AutomationCopy.clearAutomation).assertIsEnabled().performClick()
        waitForIdle()
        assertEquals(listOf<AutomationTarget>(volume), cleared)
        onNodeWithTag(CLEAR).assertDoesNotExist()
    }

    @Test
    fun inTheHeaderColumnClearAutomationIsUnavailableWithoutACurve() = runComposeUiTest {
        setColumn(volumeLane(curve = null))
        openTheMenu()
        onNodeWithTag(CLEAR).assertIsNotEnabled().performClick()
        waitForIdle()
        assertTrue(cleared.isEmpty(), "a setting without a curve was cleared: $cleared")
    }

    @Test
    fun inTheHeaderColumnATakeLeavesClearAutomationUnavailable() = runComposeUiTest {
        setColumn(volumeLane().copy(locked = true))
        openTheMenu()
        onNodeWithTag(CLEAR).assertIsNotEnabled().performClick()
        waitForIdle()
        assertTrue(cleared.isEmpty(), "a curve was cleared while a take runs: $cleared")
    }

    // --- "Select all" (FR-028, FR-038; contracts/automation-ui.md §5) ----------------------------------------------------

    @Test
    fun theMenuOffersSelectAllAboveClearAutomationAndReportsItWithTheLanesSetting() = runComposeUiTest {
        setStrip(volumeLane())
        assertEquals("automation.lane.menu.selectAll", SELECT_ALL, "the entry's tag, as the contract spells it")
        onNodeWithTag(SELECT_ALL).assertDoesNotExist()
        openTheMenu()
        onNodeWithTag(SELECT_ALL).assertTextEquals(AutomationCopy.selectAll).assertIsEnabled().assertHeightIsAtLeast(TARGET)
        val selectAll = boundsOf(SELECT_ALL)
        val clear = boundsOf(CLEAR)
        assertTrue(selectAll.bottom <= clear.top + EDGE, "\"Select all\" (${selectAll.bottom}) does not stand above \"Clear automation\" (${clear.top})")
        assertTrue(selectedAll.isEmpty(), "opening the menu selected a curve: $selectedAll")

        onNodeWithTag(SELECT_ALL).performClick()
        waitForIdle()
        assertEquals(listOf<AutomationTarget>(volume), selectedAll)
        onNodeWithTag(SELECT_ALL).assertDoesNotExist()
        assertTrue(
            cleared.isEmpty() && turned.isEmpty() && armings.isEmpty() && closed.isEmpty() && chosen.isEmpty(),
            "\"Select all\" reported as another control: $cleared, $turned, $armings, $closed, $chosen",
        )
    }

    /** A setting without a curve has no point to select: the entry stays listed, reads as unavailable and reports nothing. */
    @Test
    fun withoutPointsSelectAllIsUnavailable() = runComposeUiTest {
        setStrip(volumeLane(curve = null))
        onNodeWithTag(AutomationTestTags.menu(ROW)).assertIsEnabled()
        openTheMenu()
        onNodeWithTag(SELECT_ALL).assertTextEquals(AutomationCopy.selectAll).assertIsNotEnabled().performClick()
        waitForIdle()
        assertTrue(selectedAll.isEmpty(), "a setting without points had them selected: $selectedAll")
    }

    /** Spec FR-038: while a count-in or a take runs no point is selected; the menu opens all the same and says so. */
    @Test
    fun whileATakeRunsSelectAllIsUnavailable() = runComposeUiTest {
        setStrip(volumeLane().copy(locked = true))
        onNodeWithTag(AutomationTestTags.menu(ROW)).assertIsEnabled()
        openTheMenu()
        onNodeWithTag(SELECT_ALL).assertTextEquals(AutomationCopy.selectAll).assertIsNotEnabled().performClick()
        waitForIdle()
        assertTrue(selectedAll.isEmpty(), "a curve was selected while a take runs: $selectedAll")
    }

    /** The line of a setting a pass has written is the pass's until it ends: its points are not selected meanwhile, by the menu as by a tap. */
    @Test
    fun whileAPassHoldsTheLanesCurveSelectAllIsUnavailable() = runComposeUiTest {
        setStrip(volumeLane().copy(written = true))
        openTheMenu()
        onNodeWithTag(SELECT_ALL).assertTextEquals(AutomationCopy.selectAll).assertIsNotEnabled().performClick()
        waitForIdle()
        assertTrue(selectedAll.isEmpty(), "the points of a pass's working curve were selected: $selectedAll")
    }

    @Test
    fun inTheHeaderColumnTheMenuOffersSelectAllToo() = runComposeUiTest {
        setColumn(volumeLane())
        onNodeWithTag(SELECT_ALL).assertDoesNotExist()
        openTheMenu()
        onNodeWithTag(SELECT_ALL).assertTextEquals(AutomationCopy.selectAll).assertIsEnabled()
        val selectAll = boundsOf(SELECT_ALL)
        val clear = boundsOf(CLEAR)
        assertTrue(selectAll.bottom <= clear.top + EDGE, "\"Select all\" (${selectAll.bottom}) does not stand above \"Clear automation\" (${clear.top})")
        onNodeWithTag(SELECT_ALL).performClick()
        waitForIdle()
        assertEquals(listOf<AutomationTarget>(volume), selectedAll)
        onNodeWithTag(SELECT_ALL).assertDoesNotExist()
        assertTrue(cleared.isEmpty(), "\"Select all\" cleared a curve: $cleared")
    }

    @Test
    fun inTheHeaderColumnSelectAllIsUnavailableWithoutPoints() = runComposeUiTest {
        setColumn(volumeLane(curve = null))
        openTheMenu()
        onNodeWithTag(SELECT_ALL).assertIsNotEnabled().performClick()
        waitForIdle()
        assertTrue(selectedAll.isEmpty(), "a setting without points had them selected: $selectedAll")
    }

    @Test
    fun inTheHeaderColumnATakeLeavesSelectAllUnavailable() = runComposeUiTest {
        setColumn(volumeLane().copy(locked = true))
        openTheMenu()
        onNodeWithTag(SELECT_ALL).assertIsNotEnabled().performClick()
        waitForIdle()
        assertTrue(selectedAll.isEmpty(), "a curve was selected while a take runs: $selectedAll")
    }

    /** In the header column too, the line of a setting a pass has written is the pass's until it ends. */
    @Test
    fun inTheHeaderColumnAPassThatHoldsTheCurveLeavesSelectAllUnavailable() = runComposeUiTest {
        setColumn(volumeLane().copy(written = true))
        openTheMenu()
        onNodeWithTag(SELECT_ALL).assertIsNotEnabled().performClick()
        waitForIdle()
        assertTrue(selectedAll.isEmpty(), "the points of a pass's working curve were selected: $selectedAll")
    }

    /**
     * Quickstart §10: "Select all" chosen, the lane's selection is its whole curve, and the point bar stands in the
     * place of the controls, the menu's button among them, and counts every point: its buttons then report for all.
     */
    @Test
    fun afterSelectAllThePointBarCountsEveryPointOfTheCurve() = runComposeUiTest {
        var lane by mutableStateOf(volumeLane(curve = ride))
        // What the screen does with the command: the lane it shows next has its whole curve selected.
        val wired = callbacks.copy(onSelectAll = { target -> lane = lane.copy(selection = PointSelection(target, first = 0, count = lane.pointCount)) })
        setContent {
            TembraTheme {
                Box(Modifier.requiredWidth(PHONE).background(TembraTheme.colors.surface)) {
                    LaneStrip(lane = lane, row = ROW, live = null, callbacks = wired, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertDoesNotExist()
        openTheMenu()
        onNodeWithTag(SELECT_ALL).assertIsEnabled().performClick()
        waitForIdle()

        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals("4 points")
        onNodeWithTag(AutomationTestTags.BAR_DELETE).assertContentDescriptionEquals("Delete 4 points")
        for (tag in BAR) onNodeWithTag(tag).assertIsEnabled()
        // The menu left with the controls it stands among, and its list with it.
        onNodeWithTag(AutomationTestTags.menu(ROW)).assertDoesNotExist()
        onNodeWithTag(SELECT_ALL).assertDoesNotExist()
        onNodeWithTag(CLEAR).assertDoesNotExist()

        // Two taps on "−" are two steps down for the whole selection, and Delete one removal.
        repeat(2) { onNodeWithTag(AutomationTestTags.BAR_LOWER).performClick() }
        onNodeWithTag(AutomationTestTags.BAR_DELETE).performClick()
        assertEquals(listOf(-1, -1), steps)
        assertEquals(1, deletions)
        assertTrue(nudges.isEmpty() && cleared.isEmpty(), "the bar of a whole curve reported more: $nudges, $cleared")
    }

    // --- The point bar in the strip (FR-024; contracts/automation-ui.md §5) ----------------------------------------------

    @Test
    fun whilePointsAreSelectedThePointBarTakesThePlaceOfTheControls() = runComposeUiTest {
        setStripIn(PHONE, selectedLane())
        for (tag in BAR) onNodeWithTag(tag).assertExists()
        for (tag in listOf(AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.menu(ROW), AutomationTestTags.close(ROW))) onNodeWithTag(tag).assertDoesNotExist()
        // The setting button stays, before the bar.
        onNodeWithTag(AutomationTestTags.setting(ROW))
            .assertContentDescriptionEquals(AutomationCopy.settingButton("Volume", VolumeScale.format(-6f)))
            .assertHasClickAction()
        assertStandInTheStrip(listOf(AutomationTestTags.setting(ROW)) + BAR)
    }

    @Test
    fun withoutASelectionTheStripHasItsControlsAndNoBar() = runComposeUiTest {
        setStripIn(PHONE, volumeLane())
        for (tag in BAR + AutomationTestTags.BAR_READOUT) onNodeWithTag(tag).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.track(ROW)).assertDoesNotExist()
        assertStandInTheStrip(listOf(AutomationTestTags.setting(ROW), AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.menu(ROW), AutomationTestTags.close(ROW)))
    }

    /** A selection the curve does not have counts as none, as in the lane: the strip keeps its controls. */
    @Test
    fun aSelectionTheCurveDoesNotHaveCountsAsNone() = runComposeUiTest {
        var lane by mutableStateOf(selectedLane())
        setContent {
            TembraTheme {
                Box(Modifier.requiredWidth(PHONE)) { LaneStrip(lane = lane, row = ROW, live = null, callbacks = callbacks) }
            }
        }
        onNodeWithTag(AutomationTestTags.BAR_DELETE).assertExists()
        val none = listOf(
            "a run past the curve's last point" to volumeLane().copy(selection = PointSelection(volume, first = 1, count = 2)),
            "a point before the first" to volumeLane().copy(selection = PointSelection(volume, first = -1)),
            "a run of no points" to volumeLane().copy(selection = PointSelection(volume, first = 0, count = 0)),
            "a setting without a curve" to volumeLane(curve = null).copy(selection = PointSelection(volume, first = 0)),
        )
        for ((what, other) in none) {
            lane = other
            waitForIdle()
            val shown = (BAR + AutomationTestTags.BAR_READOUT).filter { onAllNodesWithTag(it).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(shown.isEmpty(), "$what shows the bar: $shown")
            onNodeWithTag(AutomationTestTags.close(ROW)).assertExists()
        }
    }

    @Test
    fun theBarsReadoutIsTheSelectedPointsValueAndItsPlaceInTheProjectsSignature() = runComposeUiTest {
        setStripIn(PHONE, selectedLane(), signature = TimeSignature.ThreeFour)
        // The curve's second point: −12 dB on the ninth beat, which is the third bar's third in 3/4 and its first in 4/4.
        val inThree = AutomationCopy.pointReadout(PointReadout.of(Beats(8.0), -12f, VolumeScale, TimeSignature.ThreeFour))
        assertNotEquals(AutomationCopy.pointReadout(PointReadout.of(Beats(8.0), -12f, VolumeScale, TimeSignature.FourFour)), inThree, "the case's own ground")
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals(inThree)
        onNodeWithTag(AutomationTestTags.BAR_DELETE).assertContentDescriptionEquals(AutomationCopy.deletePoints(1))
    }

    @Test
    fun forSeveralSelectedPointsTheBarCountsThem() = runComposeUiTest {
        setStripIn(PHONE, selectedLane(first = 0, count = 2))
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals("2 points")
        onNodeWithTag(AutomationTestTags.BAR_DELETE).assertContentDescriptionEquals("Delete 2 points")
    }

    @Test
    fun theBarStepsMovesAndRemovesThroughTheLanesCallbacks() = runComposeUiTest {
        setStripIn(PHONE, selectedLane())
        for (tag in BAR) onNodeWithTag(tag).assertIsEnabled().performClick()
        assertEquals(listOf(-1, 1), steps)
        assertEquals(listOf(-1, 1), nudges)
        assertEquals(1, deletions)
        assertTrue(turned.isEmpty() && armings.isEmpty() && closed.isEmpty(), "the bar reported as a control it replaced: $turned, $armings, $closed")
    }

    /**
     * Spec FR-038 (and FR-018 of feature 010): while a count-in or a take runs nothing is stepped, moved or removed,
     * and the automation switch and Close keep working. So the strip is the lane's header then, whatever is selected:
     * a bar that could change nothing would stand in the place of the two that still can.
     */
    @Test
    fun whileATakeRunsTheStripIsTheHeaderWhateverIsSelected() = runComposeUiTest {
        val lane = selectedLane().copy(locked = true)
        setStripIn(PHONE, lane)
        for (tag in BAR) onNodeWithTag(tag).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertDoesNotExist()
        assertTrue(showsItsValue(lane.scale.format(lane.value)), "the setting's value is not on show in the header of a take")

        onNodeWithTag(AutomationTestTags.switch(ROW)).assertIsEnabled().performClick()
        assertEquals(listOf(lane.target to !lane.on), turned)
        onNodeWithTag(AutomationTestTags.close(ROW)).assertIsEnabled().performClick()
        assertEquals(listOf(lane.owner), closed)
        onNodeWithTag(AutomationTestTags.record(ROW)).assertIsNotEnabled()
        assertTrue(steps.isEmpty() && nudges.isEmpty() && deletions == 0, "the strip of a take reported: $steps, $nudges, $deletions")
    }

    /** The take over, the bar is back for the points that are still selected. */
    @Test
    fun whenTheTakeIsOverTheBarStandsAgainForWhatIsStillSelected() = runComposeUiTest {
        var lane by mutableStateOf(selectedLane().copy(locked = true))
        setContent {
            TembraTheme {
                Box(Modifier.requiredWidth(PHONE).background(TembraTheme.colors.surface)) {
                    LaneStrip(lane = lane, row = ROW, live = null, callbacks = callbacks, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        onNodeWithTag(AutomationTestTags.BAR_DELETE).assertDoesNotExist()
        lane = selectedLane()
        waitForIdle()
        for (tag in BAR) onNodeWithTag(tag).assertIsEnabled()
        onNodeWithTag(AutomationTestTags.close(ROW)).assertDoesNotExist()
    }

    // --- A phone's width (FR-053): the buttons, the setting's name, the bar's readout, and the setting's value last -------

    /**
     * 360 dp hold the five buttons, the setting's name whole and the readout with its value over its place: the
     * setting's own value is what gives way, since the name says which setting is edited and stands nowhere else.
     */
    @Test
    fun atAPhonesWidthTheSettingsValueGivesWayAndTheReadoutStandsInTwoLines() = runComposeUiTest {
        val lane = selectedLane()
        val readout = assertThePhonesStripHoldsItsBar(lane, fontScale = 1f)
        assertTrue(twoLinesFitTheStrip(), "the case's own ground: two lines of the readout are higher than the strip")
        val name = layoutOf("Volume")
        assertTrue(name.hasItsRoom(), "the setting's name was shortened beside the bar in $PHONE: ${name.told()}")
        assertFalse(showsItsValue(lane.scale.format(lane.value)), "the setting's value is on show beside the readout in $PHONE")
        assertTheSettingButtonHoldsItsNameAlone("Volume")
        assertTrue(readout.width > 0, "the readout of a volume's point is left out of a phone's strip")
        assertTrue(readout.height > name.size.height * 3 / 2, "the readout is not set in two lines: ${readout.height} px high, a line of the name ${name.size.height}")
    }

    /**
     * The longest name a setting has does not fit beside the readout even without its value: it is shortened, its
     * beginning and its end kept, in a button no narrower than a touch target, and the readout keeps its two lines.
     */
    @Test
    fun atAPhonesWidthTheLongestSettingsNameIsShortenedBesideTheReadout() = runComposeUiTest {
        val lane = frequencyLane()
        val readout = assertThePhonesStripHoldsItsBar(lane, fontScale = 1f)
        assertTrue(twoLinesFitTheStrip(), "the case's own ground: two lines of the readout are higher than the strip")
        val name = layoutOf(EQ_TITLE)
        assertEquals(TextOverflow.MiddleEllipsis, name.layoutInput.overflow)
        assertEquals(1, name.layoutInput.maxLines)
        assertFalse(name.hasItsRoom(), "\"$EQ_TITLE\" is written whole beside five buttons in $PHONE")
        assertFalse(showsItsValue(lane.scale.format(lane.value)), "the setting's value is on show where its name is shortened for the readout")
        assertTheSettingButtonHoldsItsNameAlone(EQ_TITLE)
        assertTrue(readout.width > 0, "the readout gave way to a name that can be shortened")
        assertTrue(readout.height > name.size.height * 3 / 2, "the readout is not set in two lines: ${readout.height} px high, a line of the name ${name.size.height}")
    }

    /**
     * Two lines of twice the size are higher than the strip, and one line is wider than what is left: the readout is
     * left out, and the setting button is as it is without a bar, its value whole.
     */
    @Test
    fun atTwiceTheFontSizeThePhonesStripLeavesTheReadoutOutAndShowsTheSettingsValue() = runComposeUiTest {
        val lane = selectedLane()
        val readout = assertThePhonesStripHoldsItsBar(lane, fontScale = 2f)
        assertFalse(twoLinesFitTheStrip(), "the case's own ground: two lines of twice the size fit the strip")
        assertEquals(IntSize.Zero, readout, "the readout at twice the font size")
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals(AutomationCopy.pointReadout(PointReadout.of(Beats(8.0), -12f, VolumeScale, TimeSignature.Default)))
        val value = lane.scale.format(lane.value)
        assertTrue(showsItsValue(value), "the setting's value is left out where there is no readout for it to give way to")
        assertTrue(layoutOf(value).isWhole(), "the setting's value was shortened: ${layoutOf(value).told()}")
    }

    @Test
    fun atTwiceTheFontSizeTheLongestSettingsNameStillLeavesEveryButtonWhole() = runComposeUiTest {
        val lane = frequencyLane()
        val readout = assertThePhonesStripHoldsItsBar(lane, fontScale = 2f)
        assertEquals(IntSize.Zero, readout, "the readout at twice the font size")
        val value = lane.scale.format(lane.value)
        assertTrue(showsItsValue(value), "the setting's value is left out where there is no readout for it to give way to")
        assertTrue(layoutOf(value).isWhole(), "the setting's value was shortened: ${layoutOf(value).told()}")
        assertFalse(layoutOf(EQ_TITLE).hasItsRoom(), "\"$EQ_TITLE\" is written whole beside its value and five buttons in $PHONE at twice the font size")
    }

    /**
     * Spec FR-053, FR-054: without a selection the phone's strip at twice the font size is as high as at the usual
     * one, its setting button and its four controls keep their touch areas side by side inside it, and the long name
     * is what gives way, its beginning and its end kept, beside a value that is whole.
     */
    @Test
    fun atTwiceTheFontSizeThePhonesStripKeepsItsControlsWholeAndShortensTheLongName() = runComposeUiTest {
        val lane = volumeLane(title = LONG_TITLE).copy(value = -60f)
        setStripIn(PHONE, lane, fontScale = 2f)
        onNodeWithTag(STRIP).assertHeightIsEqualTo(STRIP_HEIGHT)
        val parts = listOf(AutomationTestTags.setting(ROW), AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.menu(ROW), AutomationTestTags.close(ROW))
        for (tag in parts) onNodeWithTag(tag).assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)
        assertStandInTheStrip(parts)
        for (tag in BAR + AutomationTestTags.BAR_READOUT) onNodeWithTag(tag).assertDoesNotExist()

        val name = layoutOf(LONG_TITLE)
        assertEquals(TextOverflow.MiddleEllipsis, name.layoutInput.overflow)
        assertEquals(1, name.layoutInput.maxLines)
        assertFalse(name.hasItsRoom(), "\"$LONG_TITLE\" is written whole beside four controls in $PHONE at twice the font size")
        val value = VolumeScale.format(-60f)
        assertTrue(showsItsValue(value), "the setting's value is left out of the strip without a bar")
        assertTrue(layoutOf(value).isWhole(), "the setting's value was shortened: ${layoutOf(value).told()}")
        onNodeWithTag(AutomationTestTags.setting(ROW)).assertContentDescriptionEquals(AutomationCopy.settingButton(LONG_TITLE, value))
    }

    /** The value gives way to the readout and to nothing else: as soon as no point is selected it is on show again, whole, beside the name. */
    @Test
    fun theSettingsValueIsOnShowAgainAsSoonAsTheSelectionIsCleared() = runComposeUiTest {
        var lane by mutableStateOf(selectedLane())
        setContent {
            TembraTheme {
                Box(Modifier.requiredWidth(PHONE).background(TembraTheme.colors.surface)) {
                    LaneStrip(lane = lane, row = ROW, live = null, callbacks = callbacks, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        val value = VolumeScale.format(-6f)
        assertFalse(showsItsValue(value), "the case's own ground: the setting's value is on show beside the readout in $PHONE")
        val besideTheBar = sizeOf(AutomationTestTags.setting(ROW)).width

        lane = volumeLane()
        waitForIdle()
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.close(ROW)).assertExists()
        assertTrue(showsItsValue(value), "the setting's value stayed out after the selection was cleared")
        assertTrue(layoutOf(value).isWhole(), "the setting's value was shortened: ${layoutOf(value).told()}")
        assertTrue(layoutOf("Volume").hasItsRoom(), "the setting's name was shortened without a bar in $PHONE")
        assertTrue(sizeOf(AutomationTestTags.setting(ROW)).width > besideTheBar, "the button has no room for the value that is back")

        // A point selected again: the value gives way again.
        lane = selectedLane()
        waitForIdle()
        assertFalse(showsItsValue(value), "the setting's value stayed on show beside the readout")
        assertEquals(besideTheBar, sizeOf(AutomationTestTags.setting(ROW)).width, "the button's width beside the bar, the second time")
    }

    /** Left out, the value costs nothing while the project plays: nothing is drawn for it and its source is not read (spec FR-040). */
    @Test
    fun aValueLeftOutForTheReadoutIsNotReadFromItsSource() = runComposeUiTest {
        val source = ScriptedValue(-12f)
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                Box(Modifier.requiredWidth(PHONE).background(TembraTheme.colors.surface)) {
                    LaneStrip(lane = selectedLane(), row = ROW, live = source, callbacks = callbacks, modifier = Modifier.fillMaxWidth(), playing = true)
                }
            }
        }
        mainClock.autoAdvance = false
        frames(HELD_FRAMES)
        assertFalse(showsItsValue(VolumeScale.format(-6f)), "the case's own ground: the setting's value is on show beside the readout in $PHONE")
        assertEquals(0, source.reads, "a value that is left out was read from its playing source")
    }

    /** Where the strip is wide enough for the name, the value and the readout's one line, nothing gives way. */
    @Test
    fun inAWiderStripTheReadoutStandsOnOneLine() = runComposeUiTest {
        val lane = selectedLane()
        setStripIn(TABLET, lane)
        val value = lane.scale.format(lane.value)
        assertTrue(showsItsValue(value), "the setting's value is left out of a strip of $TABLET")
        assertTrue(layoutOf(value).isWhole(), "the setting's value was shortened: ${layoutOf(value).told()}")
        val line = layoutOf(value).size.height
        val readout = sizeOf(AutomationTestTags.BAR_READOUT)
        assertTrue(readout.width > 0, "the readout is left out of a strip of $TABLET")
        assertTrue(readout.height < line * 3 / 2, "the readout is not on one line: ${readout.height} px high, a line $line")
        assertTrue(layoutOf("Volume").hasItsRoom(), "the name was shortened in a strip of $TABLET")
        for (tag in BAR) onNodeWithTag(tag).assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)
    }

    /** A stepped or moved point changes the readout's words under the finger: the strip gives them a room that does not depend on them. */
    @Test
    fun theBarsButtonsKeepTheirPlacesWhileThePointIsSteppedAndMoved() = runComposeUiTest {
        var lane by mutableStateOf(selectedLane())
        setContent {
            TembraTheme {
                Box(Modifier.requiredWidth(PHONE).background(TembraTheme.colors.surface)) {
                    LaneStrip(lane = lane, row = ROW, live = null, callbacks = callbacks, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        val parts = listOf(AutomationTestTags.setting(ROW)) + BAR
        fun places() = parts.map { onNodeWithTag(it).getUnclippedBoundsInRoot() }
        val first = places()
        for ((value, beats) in listOf(Float.NEGATIVE_INFINITY to 8.0, -0.5f to 8.25, 6f to 130.5, -45.3f to 399.75)) {
            lane = lane.copy(curve = fade.copy(points = persistentListOf(fade.points[0], AutomationPoint(Beats(beats), value))))
            waitForIdle()
            val words = AutomationCopy.pointReadout(PointReadout.of(Beats(beats), value, VolumeScale, TimeSignature.Default))
            onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals(words)
            assertEquals(first, places(), "the parts' places with \"$words\" between \"−\" and \"+\"")
        }
    }

    // --- The short arrangement (FR-053; contracts/automation-ui.md §2): the strip in the track's place -----------------

    @Test
    fun theShortArrangementLeadsWithTheTracksColourAndItsName() = runComposeUiTest {
        setStripIn(SHORT_WITH_NAME, volumeLane().copy(colorIndex = 2), leadsWithTrack = true)
        onNodeWithTag(AutomationTestTags.track(ROW)).assertTextEquals("Track 1")
        assertStandInTheStrip(
            listOf(AutomationTestTags.track(ROW), AutomationTestTags.setting(ROW), AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.menu(ROW), AutomationTestTags.close(ROW)),
        )
        // The disc in the track's colour before the name: its centre, mid-height in the strip.
        assertTrue(trackColours.size > 2, "the case's own ground: the theme has ${trackColours.size} track colours")
        val disc = colourIn(STRIP, DISC_CENTRE, STRIP_HEIGHT / 2)
        assertTrue(disc.distanceTo(trackColours[2]) <= PIXEL_TOLERANCE, "the disc is $disc, not the track's colour ${trackColours[2]}")
        assertTrue(boundsOf(AutomationTestTags.track(ROW)).left >= boundsOf(STRIP).left + DISC_CENTRE, "the name stands over the disc")
        // With room for all of it, nothing is shortened.
        assertTrue(layoutOf("Track 1").hasItsRoom(), "the track's name was shortened in a strip of $SHORT_WITH_NAME")
        assertTrue(layoutOf("Volume").hasItsRoom(), "the setting's name was shortened in a strip of $SHORT_WITH_NAME")
    }

    /**
     * The master is no track and has no colour of one (spec FR-006; Phase 9 review R11): in the short arrangement its
     * strip leads with "Master" where a track's name stands, and the disc's place before it is the strip's own ground,
     * whatever colour number the lane carries.
     */
    @Test
    fun theShortArrangementLeadsTheMastersStripWithItsNameAndNoTracksColour() = runComposeUiTest {
        val master = volumeLane().copy(owner = RackTarget.Master, target = AutomationTarget.MasterVolume, title = AutomationCopy.masterVolume, ownerName = "Master", colorIndex = 0)
        setStripIn(SHORT_WITH_NAME, master, leadsWithTrack = true)
        onNodeWithTag(AutomationTestTags.track(ROW)).assertTextEquals("Master")
        val place = colourIn(STRIP, DISC_CENTRE, STRIP_HEIGHT / 2)
        // The strip's ground beside the disc's place: the padding before it, at the same height.
        val ground = colourIn(STRIP, GROUND_BEFORE_DISC, STRIP_HEIGHT / 2)
        assertTrue(place.distanceTo(ground) <= PIXEL_TOLERANCE, "the disc's place in the master's strip is $place, not the strip's ground $ground")
        assertTrue(place.distanceTo(trackColours[0]) > PIXEL_TOLERANCE, "the master's strip leads with the first track's colour ${trackColours[0]}")
        // The name starts where a track's does: after the disc's place and the gaps on its two sides.
        val name = boundsOf(AutomationTestTags.track(ROW)).left - boundsOf(STRIP).left
        assertTrue(name in (NAME_AFTER_DISC - EDGE)..(NAME_AFTER_DISC + EDGE), "\"Master\" starts at $name of the strip, a track's name at $NAME_AFTER_DISC")
    }

    @Test
    fun whereRoomIsShortTheTracksNameGivesWayBeforeTheSettingAndNeverAControl() = runComposeUiTest {
        setStripIn(SHORT_WITH_NAME, volumeLane().copy(ownerName = LONG_TRACK, value = -60f), leadsWithTrack = true)
        val controls = listOf(AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.menu(ROW), AutomationTestTags.close(ROW))
        for (tag in controls + AutomationTestTags.setting(ROW)) onNodeWithTag(tag).assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)
        assertStandInTheStrip(listOf(AutomationTestTags.track(ROW), AutomationTestTags.setting(ROW)) + controls)
        // The track's name is shortened at its end; the setting's name and its value are whole.
        val name = layoutOf(LONG_TRACK)
        assertEquals(TextOverflow.Ellipsis, name.layoutInput.overflow)
        assertEquals(1, name.layoutInput.maxLines)
        assertFalse(name.hasItsRoom(), "the track's name was not shortened in a strip of $SHORT_WITH_NAME")
        assertTrue(sizeOf(AutomationTestTags.track(ROW)).width > 0, "the track's name is left out where it has room for a part of it")
        assertTrue(layoutOf("Volume").hasItsRoom(), "the setting's name gave way before the track's")
        assertTrue(layoutOf(VolumeScale.format(-60f)).isWhole(), "the value was shortened: ${layoutOf(VolumeScale.format(-60f)).told()}")
    }

    /** A long setting's name takes what the controls leave: the track's name is left out, and its colour still says whose lane it is. */
    @Test
    fun whereThereIsNoRoomForItTheTracksNameIsLeftOutAndTheValueStaysWhole() = runComposeUiTest {
        setStripIn(PHONE, volumeLane(title = LONG_TITLE).copy(ownerName = LONG_TRACK, value = -60f, colorIndex = 1), leadsWithTrack = true)
        val controls = listOf(AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.menu(ROW), AutomationTestTags.close(ROW))
        for (tag in controls + AutomationTestTags.setting(ROW)) onNodeWithTag(tag).assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)
        assertStandInTheStrip(listOf(AutomationTestTags.track(ROW), AutomationTestTags.setting(ROW)) + controls)
        assertEquals(0, sizeOf(AutomationTestTags.track(ROW)).width, "the track's name where the setting's own is shortened")
        assertFalse(layoutOf(LONG_TITLE).hasItsRoom(), "the case's own ground: the setting's name has its room in a strip of $PHONE")
        assertTrue(layoutOf(VolumeScale.format(-60f)).isWhole(), "the value was shortened: ${layoutOf(VolumeScale.format(-60f)).told()}")
        val disc = colourIn(STRIP, DISC_CENTRE, STRIP_HEIGHT / 2)
        assertTrue(disc.distanceTo(trackColours[1]) <= PIXEL_TOLERANCE, "the disc is $disc, not the track's colour ${trackColours[1]}")
    }

    /**
     * A phone's 360 dp, where the short arrangement is a window shorter than 480 dp: the four controls and "Volume" with
     * its value leave the track's name less than it is shown from. The name is left out, the disc in the track's colour
     * says whose lane it is, and nothing else gives way.
     */
    @Test
    fun inAPhonesWidthTheShortArrangementLeavesTheTracksNameOutAndKeepsEveryControl() = runComposeUiTest {
        setStripIn(PHONE, volumeLane().copy(colorIndex = 2), leadsWithTrack = true)
        val controls = listOf(AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.menu(ROW), AutomationTestTags.close(ROW))
        for (tag in controls + AutomationTestTags.setting(ROW)) onNodeWithTag(tag).assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)
        assertStandInTheStrip(listOf(AutomationTestTags.track(ROW), AutomationTestTags.setting(ROW)) + controls)
        assertEquals(0, sizeOf(AutomationTestTags.track(ROW)).width, "the track's name beside \"Volume\", its value and four controls in $PHONE")
        assertTrue(trackColours.size > 2, "the case's own ground: the theme has ${trackColours.size} track colours")
        val disc = colourIn(STRIP, DISC_CENTRE, STRIP_HEIGHT / 2)
        assertTrue(disc.distanceTo(trackColours[2]) <= PIXEL_TOLERANCE, "the disc is $disc, not the track's colour ${trackColours[2]}")
        assertTrue(layoutOf("Volume").hasItsRoom(), "the setting's name was shortened in a strip of $PHONE")
        assertTrue(layoutOf(VolumeScale.format(-6f)).isWhole(), "the value was shortened: ${layoutOf(VolumeScale.format(-6f)).told()}")
    }

    /**
     * The lead and the bar together in a phone's width: the buttons stay, the readout has its two lines, the setting's
     * value gives way to it, and the track's name, which has what all of these leave, is left out.
     */
    @Test
    fun theShortArrangementsBarKeepsItsButtonsAndItsReadoutInAPhonesWidth() = runComposeUiTest {
        val lane = selectedLane().copy(ownerName = LONG_TRACK)
        setStripIn(PHONE, lane, leadsWithTrack = true)
        onNodeWithTag(STRIP).assertHeightIsEqualTo(STRIP_HEIGHT)
        for (tag in BAR + AutomationTestTags.setting(ROW)) onNodeWithTag(tag).assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)
        assertStandInTheStrip(listOf(AutomationTestTags.track(ROW), AutomationTestTags.setting(ROW), AutomationTestTags.BAR_LOWER, AutomationTestTags.BAR_READOUT) + BAR.drop(1))
        assertFalse(showsItsValue(lane.scale.format(lane.value)), "the setting's value is on show beside the readout and the track's disc in $PHONE")
        val readout = sizeOf(AutomationTestTags.BAR_READOUT)
        assertTrue(readout.width > 0, "the readout is left out of the short arrangement's strip in $PHONE")
        assertTrue(readout.height > layoutOf("Volume").size.height * 3 / 2, "the readout is not set in two lines: ${readout.height} px high")
        assertEquals(0, sizeOf(AutomationTestTags.track(ROW)).width, "the track's name where the setting's value has given way")
    }

    /**
     * A phone on its side, where the short arrangement is in use: the strip holds all of it whole on one line, the
     * track's name, the setting's name and its value, and the readout between the bar's buttons.
     */
    @Test
    fun inAPhoneOnItsSideTheShortArrangementHoldsEverythingWholeOnOneLine() = runComposeUiTest {
        val lane = selectedLane()
        setStripIn(SIDEWAYS, lane, leadsWithTrack = true)
        onNodeWithTag(STRIP).assertHeightIsEqualTo(STRIP_HEIGHT)
        for (tag in BAR + AutomationTestTags.setting(ROW)) onNodeWithTag(tag).assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)
        assertStandInTheStrip(listOf(AutomationTestTags.track(ROW), AutomationTestTags.setting(ROW), AutomationTestTags.BAR_LOWER, AutomationTestTags.BAR_READOUT) + BAR.drop(1))
        assertTrue(layoutOf("Track 1").hasItsRoom(), "the track's name was shortened in a strip of $SIDEWAYS")
        assertTrue(layoutOf("Volume").hasItsRoom(), "the setting's name was shortened in a strip of $SIDEWAYS")
        val value = lane.scale.format(lane.value)
        assertTrue(showsItsValue(value), "the setting's value is left out of a strip of $SIDEWAYS")
        assertTrue(layoutOf(value).isWhole(), "the setting's value was shortened: ${layoutOf(value).told()}")
        val line = layoutOf(value).size.height
        val readout = sizeOf(AutomationTestTags.BAR_READOUT)
        assertTrue(readout.width > 0, "the readout is left out of a strip of $SIDEWAYS")
        assertTrue(readout.height < line * 3 / 2, "the readout is not on one line: ${readout.height} px high, a line $line")
        onNodeWithTag(AutomationTestTags.BAR_READOUT).assertTextEquals(AutomationCopy.pointReadout(PointReadout.of(Beats(8.0), -12f, VolumeScale, TimeSignature.Default)))
    }

    // --- Hover and tooltips (FR-011), through an injected interaction source -------------------------------------------

    @Test
    fun theSettingButtonHasAHoverState() = runComposeUiTest {
        val source = MutableInteractionSource()
        setPart { LaneSettingButton(name = "Volume", value = -6f, scale = VolumeScale, onClick = {}, interactionSource = source, testTag = PART) }
        // Inside the button's leading padding, clear of its texts.
        val plain = colourIn(PART, 4.dp, 22.dp)
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        assertNotEquals(plain, colourIn(PART, 4.dp, 22.dp), "the hover state left the setting button as it was")
    }

    @Test
    fun theSwitchHasAHoverStateAndATooltipWithItsName() = runComposeUiTest {
        val source = MutableInteractionSource()
        setPart { LaneSwitch(on = true, onChange = {}, interactionSource = source, testTag = PART) }
        onNodeWithText(AutomationCopy.automation).assertDoesNotExist()
        // Above the drawn switch, inside its 44 dp target.
        val plain = colourIn(PART, 22.dp, 6.dp)
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        onNodeWithText(AutomationCopy.automation).assertExists()
        assertNotEquals(plain, colourIn(PART, 22.dp, 6.dp), "the hover state left the switch as it was")
    }

    @Test
    fun anUnavailableSwitchStillNamesItselfOnHover() = runComposeUiTest {
        val source = MutableInteractionSource()
        setPart { LaneSwitch(on = false, onChange = {}, enabled = false, interactionSource = source, testTag = PART) }
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        onNodeWithText(AutomationCopy.automation).assertExists()
    }

    @Test
    fun recordMovesHasAHoverStateAndATooltipWithItsName() = runComposeUiTest {
        val source = MutableInteractionSource()
        setPart { LaneRecord(armed = false, onChange = {}, interactionSource = source, testTag = PART) }
        onNodeWithText(AutomationCopy.recordMoves).assertDoesNotExist()
        // Above the ring, inside the round target.
        val plain = colourIn(PART, 22.dp, 6.dp)
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        onNodeWithText(AutomationCopy.recordMoves).assertExists()
        assertNotEquals(plain, colourIn(PART, 22.dp, 6.dp), "the hover state left \"Record moves\" as it was")
    }

    @Test
    fun anUnavailableRecordMovesStillNamesItselfOnHoverAndIsNotLifted() = runComposeUiTest {
        val source = MutableInteractionSource()
        setPart { LaneRecord(armed = false, onChange = {}, enabled = false, interactionSource = source, testTag = PART) }
        val plain = colourIn(PART, 22.dp, 6.dp)
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        onNodeWithText(AutomationCopy.recordMoves).assertExists()
        assertEquals(plain, colourIn(PART, 22.dp, 6.dp), "an unavailable button answered the pointer as an available one")
    }

    @Test
    fun closeHasAHoverStateAndATooltipWithItsName() = runComposeUiTest {
        val source = MutableInteractionSource()
        setPart { LaneClose(master = false, onClick = {}, interactionSource = source, testTag = PART) }
        onNodeWithText(AutomationCopy.hideAutomation).assertDoesNotExist()
        // Above the glyph, inside the round target.
        val plain = colourIn(PART, 22.dp, 6.dp)
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        onNodeWithText(AutomationCopy.hideAutomation).assertExists()
        assertNotEquals(plain, colourIn(PART, 22.dp, 6.dp), "the hover state left Close as it was")
    }

    @Test
    fun theMasterRowsCloseCarriesItsOwnTooltip() = runComposeUiTest {
        val source = MutableInteractionSource()
        setPart { LaneClose(master = true, onClick = {}, interactionSource = source, testTag = PART) }
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        onNodeWithText(AutomationCopy.hideMasterAutomation).assertExists()
    }

    @Test
    fun theMenuButtonHasAHoverStateAndATooltipWithItsName() = runComposeUiTest {
        val source = MutableInteractionSource()
        setPart { LaneMenu(expanded = false, onOpen = {}, onDismiss = {}, onSelectAll = {}, onClear = {}, interactionSource = source, testTag = PART) }
        onNodeWithText(AutomationCopy.more).assertDoesNotExist()
        // Above the glyph's three dots, inside the round target.
        val plain = colourIn(PART, 22.dp, 6.dp)
        assertTrue(source.tryEmit(HoverInteraction.Enter()))
        waitForIdle()
        onNodeWithText(AutomationCopy.more).assertExists()
        assertNotEquals(plain, colourIn(PART, 22.dp, 6.dp), "the hover state left the menu's button as it was")
    }

    // --- The value while the project plays (FR-016, FR-040) -----------------------------------------------------------

    /** A scale that counts how often a value is written out: once each time the button composes, and once for each text the draw phase makes. */
    private class CountingScale(private val scale: SettingScale) : SettingScale by scale {
        var written = 0
            private set

        override fun format(value: Float): String {
            written++
            return scale.format(value)
        }
    }

    /** A scale that writes one value, [wide], in words longer than any other of its readings. */
    private class OneWideValue(private val scale: SettingScale, private val wide: Float, private val words: String) : SettingScale by scale {
        override fun format(value: Float): String = if (value == wide) words else scale.format(value)
    }

    /** A source that says what it is told to and counts its reads. */
    private class ScriptedValue(var value: Float) : LiveValue {
        var reads = 0
            private set

        override fun read(frameNanos: Long): Float {
            reads++
            return value
        }
    }

    private fun ComposeUiTest.frames(count: Int) = repeat(count) { mainClock.advanceTimeByFrame() }

    @Test
    fun whilePlayingTheValueIsDrawnFromItsSourceAndWrittenAgainOnlyWhenItChanges() = runComposeUiTest {
        val scale = CountingScale(VolumeScale)
        val source = ScriptedValue(-6f)
        mainClock.autoAdvance = false
        setStrip(volumeLane(scale = scale), live = source, playing = true)
        mainClock.autoAdvance = false
        frames(2)
        val still = onNodeWithTag(AutomationTestTags.setting(ROW)).captureToImage()
        val written = scale.written
        val read = source.reads
        assertTrue(read > 0, "the playing value was not read from its source")
        // A curve that holds: every frame reads it, nothing is written again and nothing composes again.
        frames(HELD_FRAMES)
        // Read in the draw phase, which follows the frame that asked for it: the last frame's may be still to come.
        assertTrue(source.reads >= read + HELD_FRAMES - 1, "the value was not read once a frame: ${source.reads - read} reads in $HELD_FRAMES frames")
        assertEquals(written, scale.written, "a value that did not change was written again")
        // A new value is written once, however many frames show it.
        source.value = -12f
        frames(HELD_FRAMES)
        assertEquals(written + 1, scale.written, "a changed value is written once")
        val moved = onNodeWithTag(AutomationTestTags.setting(ROW)).captureToImage()
        assertTrue(still.differsFrom(moved), "the button still shows the value it had before its source changed")
        // The button's own words stay the composed ones: no node speaks a change by itself (FR-040).
        onNodeWithTag(AutomationTestTags.setting(ROW)).assertContentDescriptionEquals(AutomationCopy.settingButton("Volume", VolumeScale.format(-6f)))
    }

    /**
     * Contracts/automation-ui.md §10 and skills-and-audit.md part A ("a drawn readout's string is rebuilt only when its
     * shown digits change"): a value that glides is read at every frame and written out only when a figure of its
     * readout changes. Twelve frames inside one tenth of a decibel write nothing; the frame that crosses to the next
     * tenth writes once.
     */
    @Test
    fun aGlidingValueIsWrittenOnlyWhenAFigureOfItsReadoutChanges() = runComposeUiTest {
        val scale = CountingScale(VolumeScale)
        val source = ScriptedValue(-6f)
        mainClock.autoAdvance = false
        setStrip(volumeLane(scale = scale), live = source, playing = true)
        mainClock.autoAdvance = false
        frames(2)
        val written = scale.written
        val read = source.reads
        repeat(HELD_FRAMES) {
            source.value += 0.004f // from −6.000 to −5.952 dB: "−6.0dB" throughout
            frames(1)
        }
        assertTrue(source.reads >= read + HELD_FRAMES - 1, "the gliding value was not read at every frame: ${source.reads - read} reads")
        assertEquals(written, scale.written, "a value whose readout did not change was written out again")
        source.value = -5.94f
        frames(2)
        assertEquals(written + 1, scale.written, "the frame that crosses to −5.9dB writes it once")
    }

    /**
     * A playing value that needs more room than the composed one ("−45.3dB" where a silent track reads "−∞") is given
     * it: the value's place grows to hold it whole and the name gives way, without a composition. The room only
     * grows, so a value that crosses back and forth moves nothing a second time.
     */
    @Test
    fun aPlayingValueWiderThanTheComposedOneIsGivenItsRoomOnce() = runComposeUiTest {
        val silence = VolumeScale.format(Float.NEGATIVE_INFINITY)
        // Wider than every reading the value's room is measured for: the room has to grow for it when it comes.
        val wide = VolumeScale.format(-45.3f) + ", held"
        val scale = OneWideValue(VolumeScale, -45.3f, wide)
        val source = ScriptedValue(Float.NaN)
        mainClock.autoAdvance = false
        setContent {
            TembraTheme {
                pixelDensity = LocalDensity.current
                Column(Modifier.background(TembraTheme.colors.surface)) {
                    Box(Modifier.width(WIDE)) {
                        LaneStrip(lane = volumeLane(title = LONG_TITLE, scale = scale).copy(value = Float.NEGATIVE_INFINITY), row = ROW, live = source, callbacks = callbacks, playing = true)
                    }
                    // The wide value as the button writes it, for its width alone.
                    Text(text = wide, style = TembraTheme.typographyExtras.tabularParam, maxLines = 1, modifier = Modifier.testTag(REFERENCE))
                }
            }
        }
        mainClock.autoAdvance = false
        frames(2)
        fun valueWidth() = onNodeWithText(silence, useUnmergedTree = true).fetchSemanticsNode().size.width
        fun nameWidth() = onNodeWithText(LONG_TITLE, useUnmergedTree = true).fetchSemanticsNode().size.width
        val needed = onNodeWithTag(REFERENCE).fetchSemanticsNode().size.width
        val narrow = valueWidth()
        val name = nameWidth()
        assertTrue(narrow < needed, "the composed value is as wide as the playing one: $narrow px of $needed")

        // The source speaks: within two frames the value has its room and the name has given it.
        source.value = -45.3f
        frames(3)
        val grown = valueWidth()
        assertTrue(grown >= needed, "the playing value has $grown px of the $needed it needs")
        assertTrue(nameWidth() <= name - (grown - narrow) + 1, "the name did not give way: $name px, then ${nameWidth()}")

        // Back to silence and out again: the room stays, and so does the name.
        val settled = nameWidth()
        source.value = Float.NEGATIVE_INFINITY
        frames(3)
        assertEquals(grown, valueWidth(), "the value's room shrank again")
        source.value = -45.3f
        frames(3)
        assertEquals(grown, valueWidth())
        assertEquals(settled, nameWidth(), "the name moved a second time")
    }

    @Test
    fun whileStoppedTheSourceIsNotRead() = runComposeUiTest {
        val source = ScriptedValue(-12f)
        mainClock.autoAdvance = false
        setStrip(volumeLane(), live = source, playing = false)
        mainClock.autoAdvance = false
        frames(HELD_FRAMES)
        assertEquals(0, source.reads, "a stopped project's value was read from the playing source")
        onNodeWithText(VolumeScale.format(-6f), useUnmergedTree = true).assertExists()
    }

    private companion object {
        const val ROW = 2
        const val PART = "part"
        const val REFERENCE = "reference"
        const val HELD_FRAMES = 12

        /** The places along a knob's travel a case walks it through. */
        const val TRAVEL_STEPS = 40
        const val LONG_TITLE = "Parametric EQ 2 · Band 3 · Frequency"

        /** The longest name a setting has (spec FR-053). */
        const val EQ_TITLE = "Parametric EQ · Band 3 · Frequency"

        /** A track's name longer than a phone's strip has room for beside a setting. */
        const val LONG_TRACK = "Lead vocal, the second take of the chorus"

        /** The box a case's strip stands in, as wide as the case's window. */
        const val STRIP = "strip"

        /** The box a case's header column stands in, as wide as the column. */
        const val COLUMN = "column"

        /** The rows of the header column with its bar: the setting button, the controls and the bar's two. */
        const val COLUMN_ROWS = 4

        /** What a place in whole pixels may be off by. */
        const val PLACE = 1

        /** The point bar's buttons from the leading edge. */
        val BAR = listOf(
            AutomationTestTags.BAR_LOWER, AutomationTestTags.BAR_RAISE, AutomationTestTags.BAR_EARLIER, AutomationTestTags.BAR_LATER, AutomationTestTags.BAR_DELETE,
        )

        /** The rows of the list of settings that the cases read, and those every list here has. */
        val LIST_VOLUME = AutomationTestTags.listEntry("volume")
        val LIST_PAN = AutomationTestTags.listEntry("pan")
        val LIST_ROWS = listOf(LIST_VOLUME, LIST_PAN, AutomationTestTags.listEffect(0))

        /** The entries of the lane's menu, from its top. */
        val SELECT_ALL = AutomationTestTags.laneMenuEntry("selectAll")
        val CLEAR = AutomationTestTags.laneMenuEntry("clear")

        /** The narrowest phone among the targets, a tablet's window upright, and a phone on its side, where the short arrangement is in use. */
        val PHONE = 360.dp
        val TABLET = 600.dp
        val SIDEWAYS = 740.dp

        /**
         * A strip of the short arrangement with room for a track's name. A phone's 360 dp hold the track's disc (30 dp),
         * the gap before the setting button (8 dp), "Volume" with its value (about 115 dp) and the four controls after
         * it (176 dp), which leave the name about 31 dp of the 44 dp it is shown from; a touch target more leaves it
         * about 75 dp.
         */
        val SHORT_WITH_NAME = 404.dp

        /** The strip's height (`spacing.automationLaneStrip`), whatever the font. */
        val STRIP_HEIGHT = 48.dp

        /** The setting button's padding on both sides of its words, 8 dp each. */
        val SETTING_PADDING = 16.dp

        /** What a width in pixels may be off by where it is the sum of parts that are rounded each by itself. */
        const val ROUNDING = 2

        /** The track's disc from the strip's leading edge: 12 dp, and half its 10 dp. */
        val DISC_CENTRE = 17.dp

        /** Inside the 12 dp before the disc, where the strip shows its ground. */
        val GROUND_BEFORE_DISC = 4.dp

        /** Where the name after the disc starts: the 12 dp before the disc, its 10 dp and the 8 dp after it. */
        val NAME_AFTER_DISC = 30.dp

        /** Narrower than the narrowest phone among the targets (360 dp), so the strip fits every device's window. */
        val WIDE = 320.dp

        /** The header column's width: narrower than the strip's one row of parts, so the column arranges them in two. */
        val NARROW = 200.dp
        val TARGET = 44.dp

        /** What a bound may be off by after the layout's rounding to whole pixels. */
        val EDGE = 0.5.dp

        /** Two captures of the same drawing agree to well within this distance in colour. */
        const val PIXEL_TOLERANCE = 0.1f
    }
}
