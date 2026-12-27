package audio.tembra.ui.automation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.VolumeScale
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSetting
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.project.TrackId
import audio.tembra.ui.designsystem.distanceTo
import audio.tembra.ui.designsystem.onScreen
import audio.tembra.ui.testing.runComposeUiTest
import audio.tembra.ui.theme.TembraTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * The list of a lane's settings (feature 015, contracts/automation-ui.md §6 and §13; spec FR-012, FR-039; T086): a
 * menu that drops from the lane's setting button with "Volume" and "Pan" and their marks, then, under "Automated",
 * every other setting of the row that has a curve, named with its effect, then the row's effects in rack order, a
 * second one of a type numbered. An effect opens its settings in the list's place, one effect at a time; an equaliser
 * lists its twelve band by band. A setting with a curve carries its mark wherever it is listed, and the setting the
 * lane shows is the checked one wherever it is listed. A row without effects says so in the effects' place. A chosen
 * setting is reported after the list has closed.
 *
 * Plain state in and callbacks out: the lists are written here as the mapper would make them, and the button is the
 * lane's own. A mark is read from its row's words for a screen reader ("Pan, automation off"); that the two marks
 * differ in shape is read from the row's pixels.
 */
@OptIn(ExperimentalTestApi::class)
class SettingListTest {

    private enum class Drawn { Nothing, Dot, Ring }

    private val track = TrackId("t1")
    private val rack = RackTarget.Track(track)
    private val volume = AutomationTarget.TrackVolume(track)
    private val pan = AutomationTarget.TrackPan(track)
    private val reverb = EffectId("reverb")
    private val eq = EffectId("eq")
    private val secondEq = EffectId("eq-2")

    private val reverbMix = knob(reverb, ReverbSettings.Mix)
    private val eqFrequency = knob(eq, EqSettings.frequency(2))
    private val secondEqGain = knob(secondEq, EqSettings.gain(0))

    /** The settings of the track that have a curve beside its volume and its pan: the reverb's Mix is on, the two equalisers' are on and off. */
    private val marks = mapOf(reverbMix to AutomationMark.On, eqFrequency to AutomationMark.Off, secondEqGain to AutomationMark.On)

    /** A track with a reverb and two equalisers: its volume follows a curve, its pan's curve is off, and three knobs have one. */
    private val full = LaneListUi(
        fixed = persistentListOf(
            LaneEntryUi(target = volume, label = "Volume", mark = AutomationMark.On),
            LaneEntryUi(target = pan, label = "Pan", mark = AutomationMark.Off),
        ),
        automated = persistentListOf(
            LaneEntryUi(target = reverbMix, label = "Reverb · Mix", mark = AutomationMark.On),
            LaneEntryUi(target = eqFrequency, label = "Parametric EQ · Band 3 · Frequency", mark = AutomationMark.Off),
            LaneEntryUi(target = secondEqGain, label = "Parametric EQ 2 · Band 1 · Gain", mark = AutomationMark.On),
        ),
        effects = persistentListOf(
            LaneEffectUi(effect = reverb, index = 0, label = "Reverb", entries = entriesOf(reverb, EffectType.Reverb)),
            LaneEffectUi(effect = eq, index = 1, label = "Parametric EQ", entries = entriesOf(eq, EffectType.ParametricEq)),
            LaneEffectUi(effect = secondEq, index = 2, label = "Parametric EQ 2", entries = entriesOf(secondEq, EffectType.ParametricEq)),
        ),
    )

    /** The same track before anything of it has a curve. */
    private val plain = LaneListUi(
        fixed = persistentListOf(LaneEntryUi(target = volume, label = "Volume"), LaneEntryUi(target = pan, label = "Pan")),
        effects = persistentListOf(
            LaneEffectUi(effect = reverb, index = 0, label = "Reverb", entries = entriesOf(reverb, EffectType.Reverb, marked = false)),
            LaneEffectUi(effect = eq, index = 1, label = "Parametric EQ", entries = entriesOf(eq, EffectType.ParametricEq, marked = false)),
        ),
    )

    /** A track without effects. */
    private val bare = LaneListUi(
        fixed = persistentListOf(LaneEntryUi(target = volume, label = "Volume"), LaneEntryUi(target = pan, label = "Pan")),
    )

    private var list by mutableStateOf(full)
    private var current by mutableStateOf<AutomationTarget>(volume)
    private var master by mutableStateOf(false)
    private var open by mutableStateOf(false)

    /** What the list reported, in the order it did, and the settings it was asked to show. */
    private val events = mutableListOf<String>()
    private val chosen = mutableListOf<AutomationTarget>()

    private fun knob(effect: EffectId, setting: EffectSetting): AutomationTarget = AutomationTarget.EffectKnob(rack, effect, SettingKey.of(setting))

    /** The knobs of an effect of [type] as its group lists them: in the settings' order, an equaliser's named with their band, each with its mark of [marks]. */
    private fun entriesOf(effect: EffectId, type: EffectType, marked: Boolean = true): ImmutableList<LaneEntryUi> =
        EffectSettings.settingsOf(type).map { setting ->
            val target = knob(effect, setting)
            val band = setting.band
            LaneEntryUi(
                target = target,
                label = if (band == null) setting.name else "Band ${band + 1} · ${setting.name}",
                mark = if (marked) marks[target] ?: AutomationMark.None else AutomationMark.None,
            )
        }.toPersistentList()

    /** [shown] on the lane's setting button, a little inside the window, with the lane on [showing]; the button is pressed, so the list is open. */
    private fun ComposeUiTest.setList(shown: LaneListUi = full, showing: AutomationTarget = volume, ofMaster: Boolean = false) {
        list = shown
        current = showing
        master = ofMaster
        setContent {
            TembraTheme {
                Box(Modifier.fillMaxSize().background(TembraTheme.colors.surface).padding(start = BUTTON_START, top = BUTTON_TOP)) {
                    SettingList(
                        expanded = open,
                        list = list,
                        current = current,
                        onDismiss = {
                            events += DISMISSED
                            open = false
                        },
                        onChoose = {
                            events += CHOSEN
                            chosen += it
                        },
                        master = master,
                    ) {
                        LaneSettingButton(name = "Volume", value = -6f, scale = VolumeScale, onClick = { open = true }, testTag = BUTTON)
                    }
                }
            }
        }
        openList()
    }

    private fun ComposeUiTest.openList() {
        onNodeWithTag(BUTTON).performClick()
        waitForIdle()
    }

    /** Chooses the row tagged [tag], brought into view first: a long list scrolls inside the menu's height. */
    private fun ComposeUiTest.choose(tag: String) {
        onNodeWithTag(tag).performScrollTo().performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.px(dp: Dp): Int = with(density) { dp.roundToPx() }

    private fun ComposeUiTest.topOf(tag: String): Dp = onNodeWithTag(tag).getUnclippedBoundsInRoot().top

    /** The rows tagged [rows] stand one under the other in that order. */
    private fun ComposeUiTest.assertInOrder(rows: List<String>) {
        val tops = rows.map { topOf(it) }
        assertEquals(tops.sorted(), tops, "the rows are not in their order: $rows")
        assertEquals(tops.size, tops.distinct().size, "two rows stand in one place: $rows at $tops")
    }

    /**
     * What the row tagged [tag] shows in its start padding, read along the row's middle: the mark stands 4 dp from the
     * row's start and is 8 dp across, so a dot covers its middle, 8 dp in, and a ring leaves it the row's own fill.
     */
    private var markSeen = ""

    private fun ComposeUiTest.markOn(tag: String): Drawn {
        val image = onNodeWithTag(tag).captureToImage().toPixelMap()
        val row = image.height / 2
        // The row's fill, where it draws neither its words nor a check.
        val fill = image[image.width - px(FILL_FROM_END), row]
        // The row's words begin in the column where the mark ends: the last column looked at is the one before it, at
        // any density (on a simulator's test window a dp is one pixel, and half a dp short of the end is the end).
        val last = with(density) { MARK_END.toPx() }.toInt() - 1
        val inked = (px(MARK_FROM)..last).any { image[it, row].distanceTo(fill) > PIXEL_TOLERANCE }
        // For a failure's message: where the row's start is drawn on, up to where its words have begun.
        val drawn = (0 until px(WORDS_BEGUN).coerceAtMost(image.width)).filter { image[it, row].distanceTo(fill) > PIXEL_TOLERANCE }
        markSeen = "columns ${drawn.firstOrNull()} to ${drawn.lastOrNull()} of the row's middle line are drawn on (${drawn.size} of them), the mark is looked for from ${px(MARK_FROM)} to $last, the row is ${image.width} x ${image.height} px"
        return when {
            !inked -> Drawn.Nothing
            image[px(MARK_MIDDLE), row].distanceTo(fill) > PIXEL_TOLERANCE -> Drawn.Dot
            else -> Drawn.Ring
        }
    }

    private fun mix(effect: Int) = AutomationTestTags.listSetting(effect, SettingKey.of(ReverbSettings.Mix))

    private fun band(effect: Int, setting: EffectSetting) = AutomationTestTags.listSetting(effect, SettingKey.of(setting))

    // --- The first list (FR-012) ----------------------------------------------------------------------------------------

    @Test
    fun theListDropsFromItsButtonAndLeadsWithVolumeAndPan() = runComposeUiTest {
        setList()
        // The button stays where it is and the list hangs from it: under it, from its leading edge.
        val button = onNodeWithTag(BUTTON).fetchSemanticsNode().onScreen()
        val menu = onNodeWithTag(AutomationTestTags.LIST).fetchSemanticsNode().onScreen()
        val slack = px(ANCHOR_SLACK).toFloat()
        assertTrue(abs(menu.left - button.left) <= slack, "the list ($menu) does not begin at its button's leading edge ($button)")
        assertTrue(menu.top >= button.bottom - slack, "the list ($menu) lies over its button ($button)")

        onNodeWithTag(VOLUME).assertTextEquals("Volume").assertIsEnabled()
        onNodeWithTag(PAN).assertTextEquals("Pan").assertIsEnabled()
        assertInOrder(listOf(VOLUME, PAN))
        assertTrue(events.isEmpty() && chosen.isEmpty(), "opening the list reported: $events")
    }

    /** Spec FR-039: the marks of a control stand in the list, and a screen reader hears them with the setting's name. */
    @Test
    fun volumeAndPanCarryTheirMarks() = runComposeUiTest {
        setList()
        onNodeWithTag(VOLUME).assertContentDescriptionEquals("Volume, automated")
        onNodeWithTag(PAN).assertContentDescriptionEquals("Pan, automation off")
        // A filled dot while the curve is on and the same dot hollow while it is off: a shape, not a colour alone.
        assertEquals(Drawn.Dot, markOn(VOLUME), "the row of a setting whose curve is on")
        assertEquals(Drawn.Ring, markOn(PAN), "the row of a setting whose curve is off")
    }

    @Test
    fun aRowWithoutACurveReadsItsPlainLabelAndShowsNoMark() = runComposeUiTest {
        setList(plain)
        for ((row, label) in listOf(VOLUME to "Volume", PAN to "Pan")) {
            onNodeWithTag(row).assertTextEquals(label).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
            assertEquals(Drawn.Nothing, markOn(row), "the row of $label, which has no curve: $markSeen")
        }
    }

    @Test
    fun theAutomatedSettingsStandUnderTheirHeadingNamedWithTheirEffect() = runComposeUiTest {
        setList()
        onNodeWithTag(AUTOMATED).assertTextEquals("Automated")
        onNodeWithTag(automated(0)).assertTextEquals("Reverb · Mix").assertContentDescriptionEquals("Reverb · Mix, automated")
        onNodeWithTag(automated(1))
            .assertTextEquals("Parametric EQ · Band 3 · Frequency")
            .assertContentDescriptionEquals("Parametric EQ · Band 3 · Frequency, automation off")
        onNodeWithTag(automated(2)).assertTextEquals("Parametric EQ 2 · Band 1 · Gain").assertContentDescriptionEquals("Parametric EQ 2 · Band 1 · Gain, automated")
        onNodeWithTag(automated(3)).assertDoesNotExist()
        // Top to bottom: volume and pan, the heading and its settings, then the effects.
        assertInOrder(
            listOf(VOLUME, PAN, AUTOMATED, automated(0), automated(1), automated(2)) + (0..2).map { AutomationTestTags.listEffect(it) },
        )
    }

    @Test
    fun withoutAutomatedSettingsThereIsNoHeading() = runComposeUiTest {
        setList(plain)
        onNodeWithTag(AUTOMATED).assertDoesNotExist()
        onNodeWithTag(automated(0)).assertDoesNotExist()
        assertInOrder(listOf(VOLUME, PAN, AutomationTestTags.listEffect(0), AutomationTestTags.listEffect(1)))
    }

    @Test
    fun theRowsEffectsFollowInRackOrderAndASecondOfATypeIsNumbered() = runComposeUiTest {
        setList()
        val labels = listOf("Reverb", "Parametric EQ", "Parametric EQ 2")
        labels.forEachIndexed { index, label ->
            onNodeWithTag(AutomationTestTags.listEffect(index))
                .assertTextEquals(label)
                .assertIsEnabled()
                // An effect is opened, not chosen: its row is no choice and carries no mark of its own.
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        }
        onNodeWithTag(AutomationTestTags.listEffect(3)).assertDoesNotExist()
        onNodeWithTag(NO_EFFECTS).assertDoesNotExist()
        assertInOrder(labels.indices.map { AutomationTestTags.listEffect(it) })
    }

    @Test
    fun everyRowIsATouchTargetHigh() = runComposeUiTest {
        setList()
        for (row in listOf(VOLUME, PAN, AUTOMATED, automated(0), AutomationTestTags.listEffect(0))) onNodeWithTag(row).assertHeightIsAtLeast(TARGET)
        choose(AutomationTestTags.listEffect(0))
        for (setting in ReverbSettings.Settings) onNodeWithTag(AutomationTestTags.listSetting(0, SettingKey.of(setting))).assertHeightIsAtLeast(TARGET)
    }

    // --- An effect's settings, the second list --------------------------------------------------------------------------

    @Test
    fun choosingAnEffectOpensItsSettingsInTheListsPlace() = runComposeUiTest {
        setList()
        onNodeWithTag(AutomationTestTags.listSettings(0)).assertDoesNotExist()
        choose(AutomationTestTags.listEffect(0))
        // The first list has closed, as after any row, and nothing was chosen.
        assertEquals(listOf(DISMISSED), events)
        for (row in listOf(VOLUME, PAN, AUTOMATED, automated(0), AutomationTestTags.listEffect(0), AutomationTestTags.listEffect(1))) onNodeWithTag(row).assertDoesNotExist()
        // The reverb's four knobs, in its own order, each by its word alone.
        onNodeWithTag(AutomationTestTags.listSettings(0)).assertExists()
        val rows = ReverbSettings.Settings.map { AutomationTestTags.listSetting(0, SettingKey.of(it)) }
        for ((row, label) in rows.zip(listOf("Decay", "Pre-delay", "Damping", "Mix"))) onNodeWithTag(row).assertTextEquals(label).assertIsEnabled()
        assertInOrder(rows)
    }

    @Test
    fun anEqualiserListsItsTwelveSettingsBandByBand() = runComposeUiTest {
        setList()
        choose(AutomationTestTags.listEffect(1))
        val rows = EqSettings.Settings.map { band(1, it) }
        assertEquals(12, rows.size)
        val labels = (1..4).flatMap { band -> listOf("Band $band · Frequency", "Band $band · Gain", "Band $band · Width") }
        for ((row, label) in rows.zip(labels)) onNodeWithTag(row).assertTextEquals(label)
        onNodeWithTag(rows.first()).assertTextEquals("Band 1 · Frequency")
        onNodeWithTag(rows.last()).assertTextEquals("Band 4 · Width")
        assertInOrder(rows)
    }

    @Test
    fun oneEffectIsOpenAtATime() = runComposeUiTest {
        setList()
        choose(AutomationTestTags.listEffect(0))
        onNodeWithTag(mix(0)).assertExists()
        onNodeWithTag(band(1, EqSettings.frequency(0))).assertDoesNotExist()
        // A setting chosen there closes everything; the button opens the first list again, and another effect its own.
        choose(AutomationTestTags.listSetting(0, SettingKey.of(ReverbSettings.Decay)))
        onNodeWithTag(AutomationTestTags.listSettings(0)).assertDoesNotExist()
        openList()
        onNodeWithTag(VOLUME).assertExists()
        onNodeWithTag(mix(0)).assertDoesNotExist()
        choose(AutomationTestTags.listEffect(1))
        onNodeWithTag(AutomationTestTags.listSettings(1)).assertExists()
        onNodeWithTag(band(1, EqSettings.frequency(0))).assertExists()
        onNodeWithTag(AutomationTestTags.listSettings(0)).assertDoesNotExist()
        onNodeWithTag(mix(0)).assertDoesNotExist()
    }

    /**
     * The Phase 6 review's R11: an effect that leaves the rack while its settings are listed takes the list with it, and
     * the list does not open again by itself should the effect return, as it does after Undo.
     */
    @Test
    fun anEffectThatLeavesTheRackTakesItsOpenSettingsWithIt() = runComposeUiTest {
        setList()
        choose(AutomationTestTags.listEffect(0))
        onNodeWithTag(mix(0)).assertExists()
        // The reverb is removed: the two equalisers move up a place, as the mapper lists them then.
        list = full.copy(
            automated = persistentListOf(full.automated[1], full.automated[2]),
            effects = persistentListOf(full.effects[1].copy(index = 0), full.effects[2].copy(index = 1)),
        )
        waitForIdle()
        onNodeWithTag(mix(0)).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.listSettings(0)).assertDoesNotExist()
        onNodeWithTag(band(0, EqSettings.frequency(0))).assertDoesNotExist()
        // It returns: nothing opens.
        list = full
        waitForIdle()
        onNodeWithTag(AutomationTestTags.listSettings(0)).assertDoesNotExist()
        onNodeWithTag(mix(0)).assertDoesNotExist()
        onNodeWithTag(VOLUME).assertDoesNotExist()
        assertTrue(chosen.isEmpty(), "an effect that left chose a setting: $chosen")
        // The button opens the first list as ever, and the reverb its settings.
        openList()
        choose(AutomationTestTags.listEffect(0))
        onNodeWithTag(mix(0)).assertExists()
    }

    /** The menu holds one list at a time whoever opens it: the first list, opened over an effect's settings, takes their place. */
    @Test
    fun whenTheFirstListOpensAgainTheEffectsSettingsGiveWay() = runComposeUiTest {
        setList()
        choose(AutomationTestTags.listEffect(0))
        onNodeWithTag(mix(0)).assertExists()
        open = true
        waitForIdle()
        onNodeWithTag(VOLUME).assertExists()
        onNodeWithTag(mix(0)).assertDoesNotExist()
        // And they do not come back when the first list is left by a setting of its own.
        choose(PAN)
        onNodeWithTag(VOLUME).assertDoesNotExist()
        onNodeWithTag(mix(0)).assertDoesNotExist()
        assertEquals(listOf<AutomationTarget>(pan), chosen)
    }

    @Test
    fun aSettingWithACurveCarriesTheSameMarkUnderItsEffect() = runComposeUiTest {
        setList()
        choose(AutomationTestTags.listEffect(0))
        onNodeWithTag(mix(0)).assertTextEquals("Mix").assertContentDescriptionEquals("Mix, automated")
        assertEquals(Drawn.Dot, markOn(mix(0)), "the Mix under its reverb")
        val decay = AutomationTestTags.listSetting(0, SettingKey.of(ReverbSettings.Decay))
        onNodeWithTag(decay).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        assertEquals(Drawn.Nothing, markOn(decay), "the Decay, which has no curve")

        choose(decay)
        openList()
        choose(AutomationTestTags.listEffect(1))
        val frequency = band(1, EqSettings.frequency(2))
        onNodeWithTag(frequency).assertTextEquals("Band 3 · Frequency").assertContentDescriptionEquals("Band 3 · Frequency, automation off")
        onNodeWithTag(frequency).performScrollTo()
        assertEquals(Drawn.Ring, markOn(frequency), "the third band's frequency under its equaliser")
        onNodeWithTag(band(1, EqSettings.gain(2))).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
    }

    // --- The shown setting -----------------------------------------------------------------------------------------------

    @Test
    fun theShownSettingsRowIsSelectedWhereverItIsListed() = runComposeUiTest {
        setList(showing = volume)
        onNodeWithTag(VOLUME).assertIsSelected()
        onNodeWithTag("$VOLUME.check", useUnmergedTree = true).assertExists()
        onNodeWithTag(PAN).assertIsNotSelected()
        onNodeWithTag("$PAN.check", useUnmergedTree = true).assertDoesNotExist()
        for (place in 0..2) onNodeWithTag(automated(place)).assertIsNotSelected()

        // A knob that has a curve is listed twice: among the automated settings and under its effect.
        current = reverbMix
        waitForIdle()
        onNodeWithTag(VOLUME).assertIsNotSelected()
        onNodeWithTag(automated(0)).assertIsSelected()
        onNodeWithTag("${automated(0)}.check", useUnmergedTree = true).assertExists()
        onNodeWithTag(automated(1)).assertIsNotSelected()
        choose(AutomationTestTags.listEffect(0))
        onNodeWithTag(mix(0)).assertIsSelected()
        onNodeWithTag("${mix(0)}.check", useUnmergedTree = true).assertExists()
        for (setting in listOf(ReverbSettings.Decay, ReverbSettings.PreDelay, ReverbSettings.Damping)) {
            onNodeWithTag(AutomationTestTags.listSetting(0, SettingKey.of(setting))).assertIsNotSelected()
        }
    }

    // --- A row without effects -------------------------------------------------------------------------------------------

    @Test
    fun aTrackWithoutEffectsSaysSoInTheEffectsPlace() = runComposeUiTest {
        setList(bare)
        onNodeWithTag(NO_EFFECTS).assertTextEquals("No effects on this track").assertIsNotEnabled()
        onNodeWithTag(AutomationTestTags.listEffect(0)).assertDoesNotExist()
        assertInOrder(listOf(VOLUME, PAN, NO_EFFECTS))
    }

    @Test
    fun theMastersListLeadsWithTheMasterVolumeAndSaysTheMasterHasNoEffects() = runComposeUiTest {
        val masters = LaneListUi(fixed = persistentListOf(LaneEntryUi(target = AutomationTarget.MasterVolume, label = "Master volume", mark = AutomationMark.On)))
        setList(masters, showing = AutomationTarget.MasterVolume, ofMaster = true)
        onNodeWithTag(VOLUME).assertTextEquals("Master volume").assertContentDescriptionEquals("Master volume, automated").assertIsSelected()
        onNodeWithTag(PAN).assertDoesNotExist()
        onNodeWithTag(NO_EFFECTS).assertTextEquals("No effects on the master").assertIsNotEnabled()
    }

    /**
     * Spec FR-012: the list of the Master row's lane, as the mapper makes it for a master with a compressor and a
     * reverb. "Master volume" stands alone where a track's volume and pan do, then "Automated" with the master's
     * knobs that have a curve, each named with its effect, then the master rack's effects in the rack's order. The
     * compressor opens its six settings, and one of them is chosen as a knob of the master's rack.
     */
    @Test
    fun theMastersListHasTheMasterVolumeTheAutomatedSettingsAndTheMasterRacksEffects() = runComposeUiTest {
        val compressor = EffectId("compressor")
        val mastersReverb = EffectId("masters-reverb")
        fun mastersKnob(effect: EffectId, setting: EffectSetting): AutomationTarget = AutomationTarget.EffectKnob(RackTarget.Master, effect, SettingKey.of(setting))
        val threshold = mastersKnob(compressor, CompressorSettings.Threshold)
        val masters = LaneListUi(
            fixed = persistentListOf(LaneEntryUi(target = AutomationTarget.MasterVolume, label = "Master volume", mark = AutomationMark.Off)),
            automated = persistentListOf(LaneEntryUi(target = threshold, label = "Compressor · Threshold", mark = AutomationMark.On)),
            effects = persistentListOf(
                LaneEffectUi(
                    effect = compressor,
                    index = 0,
                    label = "Compressor",
                    entries = CompressorSettings.Settings.map { setting ->
                        val target = mastersKnob(compressor, setting)
                        LaneEntryUi(target = target, label = setting.name, mark = if (target == threshold) AutomationMark.On else AutomationMark.None)
                    }.toPersistentList(),
                ),
                LaneEffectUi(
                    effect = mastersReverb,
                    index = 1,
                    label = "Reverb",
                    entries = ReverbSettings.Settings.map { LaneEntryUi(target = mastersKnob(mastersReverb, it), label = it.name) }.toPersistentList(),
                ),
            ),
        )
        setList(masters, showing = AutomationTarget.MasterVolume, ofMaster = true)

        onNodeWithTag(VOLUME).assertTextEquals("Master volume").assertContentDescriptionEquals("Master volume, automation off").assertIsSelected()
        onNodeWithTag(PAN).assertDoesNotExist()
        onNodeWithTag(AUTOMATED).assertTextEquals("Automated")
        onNodeWithTag(automated(0)).assertTextEquals("Compressor · Threshold").assertContentDescriptionEquals("Compressor · Threshold, automated").assertIsNotSelected()
        onNodeWithTag(automated(1)).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.listEffect(0)).assertTextEquals("Compressor").assertIsEnabled()
        onNodeWithTag(AutomationTestTags.listEffect(1)).assertTextEquals("Reverb").assertIsEnabled()
        onNodeWithTag(AutomationTestTags.listEffect(2)).assertDoesNotExist()
        onNodeWithTag(NO_EFFECTS).assertDoesNotExist()
        // Top to bottom: the master volume, the heading and its setting, then the master's effects.
        assertInOrder(listOf(VOLUME, AUTOMATED, automated(0), AutomationTestTags.listEffect(0), AutomationTestTags.listEffect(1)))

        // The compressor's six knobs in its own order, each by its word alone, the one with a curve under its mark.
        choose(AutomationTestTags.listEffect(0))
        onNodeWithTag(VOLUME).assertDoesNotExist()
        onNodeWithTag(AutomationTestTags.listSettings(0)).assertExists()
        val rows = CompressorSettings.Settings.map { AutomationTestTags.listSetting(0, SettingKey.of(it)) }
        assertEquals(6, rows.size)
        for ((row, label) in rows.zip(listOf("Threshold", "Ratio", "Attack", "Release", "Knee", "Make-up"))) onNodeWithTag(row).assertTextEquals(label).assertIsEnabled()
        onNodeWithTag(rows.first()).assertContentDescriptionEquals("Threshold, automated")
        onNodeWithTag(rows.last()).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        assertInOrder(rows)

        choose(rows[1])
        assertEquals(listOf<AutomationTarget>(mastersKnob(compressor, CompressorSettings.Ratio)), chosen)
        onNodeWithTag(AutomationTestTags.listSettings(0)).assertDoesNotExist()
    }

    @Test
    fun theHeadingAndTheLineWithoutEffectsSelectNothing() = runComposeUiTest {
        setList(bare.copy(automated = persistentListOf(LaneEntryUi(target = reverbMix, label = "Reverb · Mix", mark = AutomationMark.Off))))
        for (row in listOf(AUTOMATED, NO_EFFECTS)) {
            onNodeWithTag(row).assertIsNotEnabled().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected)).performClick()
            waitForIdle()
            assertTrue(events.isEmpty() && chosen.isEmpty(), "$row reported: $events, $chosen")
            // The list is still open.
            onNodeWithTag(VOLUME).assertExists()
        }
    }

    // --- Choosing --------------------------------------------------------------------------------------------------------

    @Test
    fun aChosenSettingIsReportedWithItsTargetAfterTheListHasClosed() = runComposeUiTest {
        setList()
        choose(PAN)
        assertEquals(listOf(DISMISSED, CHOSEN), events)
        assertEquals(listOf<AutomationTarget>(pan), chosen)
        for (row in listOf(VOLUME, PAN, AutomationTestTags.listEffect(0))) onNodeWithTag(row).assertDoesNotExist()

        // One of the automated settings shows its own knob, not its place in the list.
        openList()
        choose(automated(1))
        assertEquals(listOf<AutomationTarget>(pan, eqFrequency), chosen)
        assertEquals(listOf(DISMISSED, CHOSEN, DISMISSED, CHOSEN), events)
    }

    @Test
    fun aSettingChosenUnderItsEffectIsReportedAndEveryListIsClosed() = runComposeUiTest {
        setList()
        choose(AutomationTestTags.listEffect(1))
        assertTrue(chosen.isEmpty(), "opening an effect chose a setting: $chosen")
        choose(band(1, EqSettings.frequency(2)))
        assertEquals(listOf<AutomationTarget>(eqFrequency), chosen)
        // The first list closed before anything was chosen.
        assertEquals(listOf(DISMISSED, CHOSEN), events)
        onNodeWithTag(AutomationTestTags.listSettings(1)).assertDoesNotExist()
        onNodeWithTag(band(1, EqSettings.frequency(2))).assertDoesNotExist()
        onNodeWithTag(VOLUME).assertDoesNotExist()

        // A second equaliser's knob is its own, though it reads as the first one's does.
        openList()
        choose(AutomationTestTags.listEffect(2))
        choose(band(2, EqSettings.gain(0)))
        assertEquals(listOf<AutomationTarget>(eqFrequency, secondEqGain), chosen)
    }

    // --- Identifiers (contracts/automation-ui.md §13) ----------------------------------------------------------------------

    @Test
    fun theRowsCarryTheContractsTags() = runComposeUiTest {
        assertEquals("automation.list", AutomationTestTags.LIST)
        assertEquals("automation.list.effect.0.settings", AutomationTestTags.listSettings(0))
        assertEquals("automation.list.effect.0.mix", mix(0))
        assertEquals("automation.list.effect.1.band3.frequency", band(1, EqSettings.frequency(2)))
        setList()
        onNodeWithTag("automation.list").assertExists()
        onNodeWithTag("automation.list.volume").assertExists()
        onNodeWithTag("automation.list.pan").assertExists()
        onNodeWithTag("automation.list.effect.0").assertExists()
        choose("automation.list.effect.0")
        onNodeWithTag("automation.list.effect.0.settings").assertExists()
        onNodeWithTag("automation.list.effect.0.mix").assertExists()
        choose("automation.list.effect.0.mix")
        openList()
        choose("automation.list.effect.1")
        onNodeWithTag("automation.list.effect.1.band3.frequency").assertExists()
        onNodeWithTag("automation.list.effect.1.band4.width").assertExists()
    }

    private companion object {
        const val BUTTON = "button"
        const val DISMISSED = "dismissed"
        const val CHOSEN = "chosen"

        val VOLUME = AutomationTestTags.listEntry("volume")
        val PAN = AutomationTestTags.listEntry("pan")
        val AUTOMATED = AutomationTestTags.listEntry("automated")
        val NO_EFFECTS = AutomationTestTags.listEntry("noEffects")

        /** The [place]-th of the settings under "Automated", from 0. */
        fun automated(place: Int): String = AutomationTestTags.listEntry("automated.$place")

        /** Where the button stands in the window, so that a list that hangs from it is told from one at the window's corner. */
        val BUTTON_START = 24.dp
        val BUTTON_TOP = 16.dp

        /** What the list's place may be off its button's by. */
        val ANCHOR_SLACK = 8.dp
        val TARGET = 44.dp

        /** The mark's 8 dp from 4 dp inside the row's start, read from a little inside its start up to its end, and its middle. */
        val MARK_FROM = 4.5.dp
        val MARK_END = 12.dp
        val MARK_MIDDLE = 8.dp

        /** By here a row's words have begun: what a failure's message looks at. */
        val WORDS_BEGUN = 24.dp

        /** Inside the row's trailing padding, where it shows its fill alone. */
        val FILL_FROM_END = 4.dp

        /** Two pixels of one fill agree to well within this distance in colour. */
        const val PIXEL_TOLERANCE = 0.1f
    }
}
