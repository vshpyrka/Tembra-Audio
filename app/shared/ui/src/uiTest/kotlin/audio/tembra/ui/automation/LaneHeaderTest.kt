package audio.tembra.ui.automation

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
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
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Beats
import audio.tembra.core.project.TrackId
import audio.tembra.ui.designsystem.averageColorAt
import audio.tembra.ui.designsystem.distanceTo
import audio.tembra.ui.session.LiveValue
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The lane's header as its strip arranges it (feature 015, contracts/automation-ui.md §2, §5 and §7; spec FR-011,
 * FR-016, FR-031, FR-038, FR-042; T050, T067): the setting button with the setting's name and its value in the
 * setting's own unit, the automation switch with its state, unavailable while the setting has no curve, "Record
 * moves", lit in the record colour while its setting is armed and unavailable while a take runs, and Close; what each
 * reports; the 44 dp touch areas; the hover states and the tooltips, driven through an injected interaction source;
 * the name that is shortened where the strip is narrower than its content, and never a control; the header column's
 * own arrangement of the same parts; and the value drawn from its source while the project plays, written again only
 * when it changes.
 */
@OptIn(ExperimentalTestApi::class)
class LaneHeaderTest {

    private val turned = mutableListOf<Pair<AutomationTarget, Boolean>>()
    private val closed = mutableListOf<RackTarget>()
    private val armings = mutableListOf<Pair<AutomationTarget, Boolean>>()
    private val callbacks = AutomationCallbacks.None.copy(
        onSetOn = { target, on -> turned += target to on },
        onCloseLane = { closed += it },
        onArm = { target, armed -> armings += target to armed },
    )
    private var pixelDensity: Density = Density(1f)
    private var recordColour = Color.Unspecified
    private var restColour = Color.Unspecified

    private val track = TrackId("t1")
    private val volume = AutomationTarget.TrackVolume(track)
    private val fade = AutomationCurve(on = true, points = persistentListOf(AutomationPoint(Beats(0.0), 0f), AutomationPoint(Beats(8.0), -12f)))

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
        for (tag in listOf(AutomationTestTags.setting(ROW), AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.close(ROW))) {
            onNodeWithTag(tag).assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)
        }
    }

    /** The strip is as wide as its window, a phone's at the least: there a long name gives way to the four controls. */
    @Test
    fun whereTheStripIsNarrowTheNameIsShortenedAndNeverAControl() = runComposeUiTest {
        setStrip(volumeLane(title = LONG_TITLE).copy(value = -60f))
        val setting = onNodeWithTag(AutomationTestTags.setting(ROW)).getUnclippedBoundsInRoot()
        val switch = onNodeWithTag(AutomationTestTags.switch(ROW)).getUnclippedBoundsInRoot()
        val record = onNodeWithTag(AutomationTestTags.record(ROW)).getUnclippedBoundsInRoot()
        val close = onNodeWithTag(AutomationTestTags.close(ROW)).getUnclippedBoundsInRoot()
        for (tag in listOf(AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.close(ROW))) {
            onNodeWithTag(tag).assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)
        }
        onNodeWithTag(AutomationTestTags.setting(ROW)).assertWidthIsAtLeast(TARGET)
        // From the leading edge, each beside the last and all inside the strip.
        assertTrue(setting.right <= switch.left + EDGE, "the setting button (${setting.right}) runs under the switch (${switch.left})")
        assertTrue(switch.right <= record.left + EDGE, "the switch (${switch.right}) runs under \"Record moves\" (${record.left})")
        assertTrue(record.right <= close.left + EDGE, "\"Record moves\" (${record.right}) runs under Close (${close.left})")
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
     * some shorter and some longer, and the switch, "Record moves" and Close stay where a finger expects them.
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
        val parts = listOf(AutomationTestTags.setting(ROW), AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.close(ROW))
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
        val parts = listOf(AutomationTestTags.setting(ROW), AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.close(ROW))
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
        val close = onNodeWithTag(AutomationTestTags.close(ROW)).getUnclippedBoundsInRoot()
        for (tag in listOf(AutomationTestTags.setting(ROW), AutomationTestTags.switch(ROW), AutomationTestTags.record(ROW), AutomationTestTags.close(ROW))) {
            onNodeWithTag(tag).assertWidthIsAtLeast(TARGET).assertHeightIsAtLeast(TARGET)
        }
        assertTrue(setting.right <= NARROW + EDGE, "the setting button leaves the column: ${setting.right} of $NARROW")
        for ((name, bounds) in listOf("the switch" to switch, "\"Record moves\"" to record, "Close" to close)) {
            assertTrue(setting.bottom <= bounds.top + EDGE, "the setting button (${setting.bottom}) runs over $name (${bounds.top})")
        }
        assertTrue(switch.right <= record.left + EDGE, "the switch (${switch.right}) runs under \"Record moves\" (${record.left})")
        assertTrue(record.right <= close.left + EDGE, "\"Record moves\" (${record.right}) runs under Close (${close.left})")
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
