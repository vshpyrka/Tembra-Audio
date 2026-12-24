package audio.tembra.ui.automation

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationPoint
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.EffectAutomation
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.TrackAutomation
import audio.tembra.core.automation.automated
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.plain
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqBand
import audio.tembra.core.effects.EqBandType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.Beats
import audio.tembra.core.project.EditResult
import audio.tembra.core.project.MoveDirection
import audio.tembra.core.project.MoveEffect
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.ProjectEditor
import audio.tembra.core.project.RemoveEffect
import audio.tembra.core.project.SetEffectSettings
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.effect
import audio.tembra.ui.session.AutomationProjects
import audio.tembra.ui.session.AutomationProjects.curve
import audio.tembra.ui.session.AutomationProjects.with
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The list of a lane's settings as it is mapped from a project (feature 015, T086; contracts/automation-ui.md §6;
 * data-model.md §4.2; spec FR-002, FR-003, FR-012, FR-050): "Volume" and "Pan" with their marks, the automated
 * settings named with their effects, the rack's effects in the rack's order with their knobs, and what is not listed.
 * And of the lane that carries the list: the setting it shows when its effect goes and comes back, and the line of a
 * setting its effect is not using.
 *
 * The mix is [AutomationProjects.automated] with an equaliser, a reverb and a second equaliser on the keys, whose
 * volume, the reverb's mix and the first equaliser's third frequency follow a curve, and whose pan and the second
 * equaliser's first gain have one that is off.
 */
class LaneListMappingTest {

    private val drums = AutomationProjects.drumsRack
    private val bass = AutomationProjects.bassRack
    private val keys = RackTarget.Track(AutomationProjects.keys)

    private val eq1 = EffectId("eq-1")
    private val reverb = EffectId("reverb-1")
    private val eq2 = EffectId("eq-2")

    private val keysVolume = AutomationTarget.TrackVolume(AutomationProjects.keys)
    private val keysPan = AutomationTarget.TrackPan(AutomationProjects.keys)
    private val reverbMix = AutomationTarget.EffectKnob(keys, reverb, SettingKey("mix"))
    private val bandThreeFrequency = AutomationTarget.EffectKnob(keys, eq1, SettingKey("frequency", band = 2))
    private val secondEqBandOneGain = AutomationTarget.EffectKnob(keys, eq2, SettingKey("gain", band = 0))

    private val project: Project = AutomationProjects.automated()
        .edited(AddEffect(keys, EffectType.ParametricEq, eq1))
        .edited(AddEffect(keys, EffectType.Reverb, reverb))
        .edited(AddEffect(keys, EffectType.ParametricEq, eq2))
        .with(keysVolume, 0.0 to 0.5f, 4.0 to 0.75f)
        .with(keysPan, 0.0 to 0.5f, 4.0 to 0.25f, on = false)
        // Made in another order than they are listed in.
        .with(secondEqBandOneGain, 0.0 to 0.5f, 4.0 to 0.75f, on = false)
        .with(reverbMix, 0.0 to 0.2f, 8.0 to 0.6f)
        .with(bandThreeFrequency, 0.0 to 0.3f, 8.0 to 0.7f)

    private fun Project.edited(edit: ProjectEdit): Project = assertIs<EditResult.Applied>(ProjectEditor.apply(this, edit)).project

    /** This project with the keys' rack as [change] leaves it: for what no edit makes, an effect this version cannot read and the objects it keeps. */
    private fun Project.withKeysChain(change: (PersistentList<Effect>) -> PersistentList<Effect>): Project {
        val index = tracks.indexOfFirst { it.id == AutomationProjects.keys }
        val track = tracks[index]
        return copy(tracks = tracks.replacingAt(index, track.copy(effects = track.effects.copy(chain = change(track.effects.chain)))))
    }

    /** The lane of [owner]'s row as the mapper gives it for [view] at the start of the project. */
    private fun lane(project: Project, owner: RackTarget, view: AutomationViewState): LaneUi =
        assertNotNull(AutomationUiMapper.lane(project, view, owner, Beats.Zero, locked = false))

    /** The lane of [owner]'s row, open on [target]. */
    private fun laneOn(project: Project, owner: RackTarget, target: AutomationTarget): LaneUi =
        lane(project, owner, AutomationViewState().opened(owner).showing(owner, target))

    private fun LaneEffectUi.marked(): List<Pair<String, AutomationMark>> = entries.filter { it.mark != AutomationMark.None }.map { it.label to it.mark }

    // --- The order of the list (spec FR-012) -------------------------------------------------------------------------------

    @Test
    fun volumeAndPanComeFirstWithTheirMarks() {
        val list = AutomationUiMapper.list(project, keys)
        assertEquals(
            persistentListOf(LaneEntryUi(keysVolume, "Volume", AutomationMark.On), LaneEntryUi(keysPan, "Pan", AutomationMark.Off)),
            list.fixed,
        )

        // A row whose pan has no curve; a row with none at all.
        assertEquals(
            persistentListOf(LaneEntryUi(AutomationProjects.bassVolume, "Volume", AutomationMark.Off), LaneEntryUi(AutomationTarget.TrackPan(AutomationProjects.bass), "Pan")),
            AutomationUiMapper.list(project, bass).fixed,
        )
        assertEquals(listOf(AutomationMark.None, AutomationMark.None), AutomationUiMapper.list(AutomationProjects.mix(), keys).fixed.map { it.mark })
    }

    @Test
    fun theMasterListsItsVolumeAlone() {
        val list = AutomationUiMapper.list(project, RackTarget.Master)
        assertEquals(persistentListOf(LaneEntryUi(AutomationTarget.MasterVolume, "Master volume", AutomationMark.On)), list.fixed)
        assertTrue(list.automated.isEmpty())
        assertEquals(listOf("Reverb"), list.effects.map { it.label })
        assertEquals(listOf("Decay", "Pre-delay", "Damping", "Mix"), list.effects.single().entries.map { it.label })

        // The master's effects are listed and marked as a track's are.
        val swept = AutomationUiMapper.list(project.with(AutomationProjects.reverbMix, 0.0 to 0.2f, 8.0 to 0.6f), RackTarget.Master)
        assertEquals(persistentListOf(LaneEntryUi(AutomationProjects.reverbMix, "Reverb · Mix", AutomationMark.On)), swept.automated)
        assertEquals(listOf("Mix" to AutomationMark.On), swept.effects.single().marked())

        assertEquals(AutomationMark.None, AutomationUiMapper.list(AutomationProjects.mix(), RackTarget.Master).fixed.single().mark)
    }

    @Test
    fun theAutomatedSettingsFollowNamedWithTheirEffectInTheRacksOrder() {
        val list = AutomationUiMapper.list(project, keys)
        assertEquals(
            persistentListOf(
                LaneEntryUi(bandThreeFrequency, "Parametric EQ · Band 3 · Frequency", AutomationMark.On),
                LaneEntryUi(reverbMix, "Reverb · Mix", AutomationMark.On),
                LaneEntryUi(secondEqBandOneGain, "Parametric EQ 2 · Band 1 · Gain", AutomationMark.Off),
            ),
            list.automated,
        )

        // Inside one effect they stand in the order of its settings, whichever curve was made first.
        val firstWidth = AutomationTarget.EffectKnob(keys, eq1, SettingKey("width", band = 0))
        val firstFrequency = AutomationTarget.EffectKnob(keys, eq1, SettingKey("frequency", band = 0))
        val more = project.with(firstWidth, 0.0 to 0.4f, 4.0 to 0.6f).with(firstFrequency, 0.0 to 0.4f, 4.0 to 0.6f)
        assertEquals(
            listOf(
                "Parametric EQ · Band 1 · Frequency", "Parametric EQ · Band 1 · Width", "Parametric EQ · Band 3 · Frequency",
                "Reverb · Mix", "Parametric EQ 2 · Band 1 · Gain",
            ),
            AutomationUiMapper.list(more, keys).automated.map { it.label },
        )
    }

    /** Spec SC-010: the list, the row's count and the document name the same settings in the same order. */
    @Test
    fun theListNamesTheSettingsTheProjectHoldsCurvesFor() {
        for (owner in listOf(drums, bass, keys, RackTarget.Master)) {
            val list = AutomationUiMapper.list(project, owner)
            val marked = list.fixed.filter { it.mark != AutomationMark.None }.map { it.target } + list.automated.map { it.target }
            assertEquals(project.automated(owner), marked, "$owner")
            assertEquals(AutomationUiMapper.count(project, owner), marked.size, "$owner")
            // Volume, pan and the master volume are never listed a second time.
            assertTrue(list.automated.all { it.target is AutomationTarget.EffectKnob }, "$owner")
        }
    }

    @Test
    fun theRacksEffectsFollowInTheRacksOrderEachWithItsKnobs() {
        val list = AutomationUiMapper.list(project, keys)
        assertEquals(listOf(eq1, reverb, eq2), list.effects.map { it.effect })
        assertEquals(listOf("Parametric EQ", "Reverb", "Parametric EQ 2"), list.effects.map { it.label }, "two of one type are told apart by a number")
        assertEquals(listOf(0, 1, 2), list.effects.map { it.index })
        assertEquals(listOf("Decay", "Pre-delay", "Damping", "Mix"), list.effects[1].entries.map { it.label })

        // The drums' rack, from the mix itself.
        val drumsList = AutomationUiMapper.list(project, drums)
        assertEquals(listOf("Distortion", "Parametric EQ"), drumsList.effects.map { it.label })
        assertEquals(listOf("Drive", "Tone", "Mix", "Output"), drumsList.effects[0].entries.map { it.label })
    }

    @Test
    fun anEqualiserListsItsTwelveKnobsBandByBand() {
        val equaliser = AutomationUiMapper.list(project, keys).effects.first()
        assertEquals(
            listOf(
                "Band 1 · Frequency", "Band 1 · Gain", "Band 1 · Width", "Band 2 · Frequency", "Band 2 · Gain", "Band 2 · Width",
                "Band 3 · Frequency", "Band 3 · Gain", "Band 3 · Width", "Band 4 · Frequency", "Band 4 · Gain", "Band 4 · Width",
            ),
            equaliser.entries.map { it.label },
        )
        // Each entry is the knob of this equaliser that `EffectSettings.settingsOf` has at its place.
        val knobs: List<AutomationTarget> = EffectSettings.settingsOf(EffectType.ParametricEq).map { AutomationTarget.EffectKnob(keys, eq1, SettingKey.of(it)) }
        assertEquals(knobs, equaliser.entries.map { it.target })
    }

    @Test
    fun aSettingWithACurveCarriesTheSameMarkUnderItsEffect() {
        val list = AutomationUiMapper.list(project, keys)
        assertEquals(listOf("Band 3 · Frequency" to AutomationMark.On), list.effects[0].marked())
        assertEquals(listOf("Mix" to AutomationMark.On), list.effects[1].marked())
        assertEquals(listOf("Band 1 · Gain" to AutomationMark.Off), list.effects[2].marked(), "a curve that is off is marked as one that is there and does not play")

        // Wherever a setting is listed its mark is the one its control carries.
        val under = list.effects.flatMap { it.entries }
        for (entry in list.fixed + list.automated + under) assertEquals(AutomationUiMapper.mark(project, entry.target), entry.mark, entry.label)
        for (entry in list.automated) assertEquals(entry.mark, under.single { it.target == entry.target }.mark, entry.label)
    }

    @Test
    fun aTrackWithoutEffectsListsItsVolumeAndItsPanAlone() {
        val list = AutomationUiMapper.list(AutomationProjects.automated(), keys)
        assertEquals(listOf("Volume", "Pan"), list.fixed.map { it.label })
        assertTrue(list.automated.isEmpty())
        assertTrue(list.effects.isEmpty(), "the list says so in the effects' place")

        assertEquals(LaneListUi.Empty, AutomationUiMapper.list(project, RackTarget.Track(TrackId("gone"))), "a row the project does not hold has no list")
    }

    // --- What is not listed (spec FR-003, FR-012) --------------------------------------------------------------------------

    @Test
    fun anEffectOfAnUnknownTypeAndAKeptCurveAreNotListed() {
        val kept = persistentListOf(JsonObject(mapOf("setting" to JsonPrimitive("shimmer"))))
        val curve = AutomationCurve(on = true, points = persistentListOf(AutomationPoint(Beats(0.0), 0.5f)))
        val shimmer = Effect(
            EffectId("shimmer-1"),
            settings = UnknownEffectSettings("shimmer", JsonObject(mapOf("type" to JsonPrimitive("shimmer")))),
            automation = EffectAutomation(curves = persistentMapOf(SettingKey("mix") to curve), kept = kept),
        )
        // The unknown effect leads the rack, the reverb keeps an object beside its curve, and so does the track itself.
        val held = project
            .withKeysChain { chain -> chain.map { if (it.id == reverb) it.copy(automation = it.automation.copy(kept = kept)) else it }.toPersistentList().addingAt(0, shimmer) }
            .let { changed ->
                val index = changed.tracks.indexOfFirst { it.id == AutomationProjects.keys }
                val track = changed.tracks[index]
                changed.copy(tracks = changed.tracks.replacingAt(index, track.copy(automation = (track.automation ?: TrackAutomation()).copy(kept = kept))))
            }
        val before = AutomationUiMapper.list(project, keys)

        val list = AutomationUiMapper.list(held, keys)

        assertEquals(listOf(eq1, reverb, eq2), list.effects.map { it.effect }, "the unknown effect is not listed")
        assertEquals(listOf("Parametric EQ", "Reverb", "Parametric EQ 2"), list.effects.map { it.label })
        assertEquals(listOf(1, 2, 3), list.effects.map { it.index }, "each effect keeps its place in the rack")
        assertEquals(before.fixed, list.fixed)
        assertEquals(before.automated, list.automated, "nothing of the unknown effect, and no kept object, is among the automated")
        assertEquals(before.effects.map { it.entries }, list.effects.map { it.entries })

        // A rack that holds nothing else lists no effect.
        val alone = AutomationProjects.mix().withKeysChain { persistentListOf(shimmer) }
        assertTrue(AutomationUiMapper.list(alone, keys).effects.isEmpty())
        assertTrue(AutomationUiMapper.list(alone, keys).automated.isEmpty())
    }

    @Test
    fun noSwitchAndNoChoiceIsListed() {
        val all = EffectType.entries.foldIndexed(AutomationProjects.mix()) { index, mix, type -> mix.edited(AddEffect(keys, type, EffectId("effect-$index"))) }

        val list = AutomationUiMapper.list(all, keys)

        assertEquals(listOf("Volume", "Pan"), list.fixed.map { it.label }, "no mute and no solo")
        assertEquals(listOf("Distortion", "Parametric EQ", "Compressor", "Reverb", "Delay"), list.effects.map { it.label })
        // The knobs of FR-002 by their keys in the document, an equaliser's three for each of its bands.
        assertEquals(
            listOf(
                listOf("drive", "tone", "mix", "output"),
                listOf("frequency", "gain", "width"),
                listOf("threshold", "ratio", "attack", "release", "knee", "makeup"),
                listOf("decay", "preDelay", "damping", "mix"),
                listOf("timeMs", "feedback", "damping", "mix"),
            ),
            list.effects.map { effect -> effect.entries.map { assertIs<AutomationTarget.EffectKnob>(it.target).key.name }.distinct() },
        )
        assertEquals(listOf(4, 12, 6, 4, 4), list.effects.map { it.entries.size })
        assertEquals(listOf("Drive", "Tone", "Mix", "Output"), list.effects[0].entries.map { it.label })
        assertEquals(listOf("Threshold", "Ratio", "Attack", "Release", "Knee", "Make-up"), list.effects[2].entries.map { it.label })
        assertEquals(listOf("Time", "Feedback", "Damping", "Mix"), list.effects[4].entries.map { it.label })

        // FR-003: a distortion's character, a band's switch, type and slope, a delay's "Sync", note value and "Ping-pong".
        val listed = list.effects.flatMap { effect -> effect.entries.map { assertIs<AutomationTarget.EffectKnob>(it.target).key.name } }.toSet()
        for (key in listOf("character", "on", "type", "slope", "sync", "note", "pingPong")) assertFalse(key in listed, key)
    }

    // --- A curve and its effect -------------------------------------------------------------------------------------------

    @Test
    fun aCurveBelongsToTheEqualiserItWasMadeOnAfterTheTwoChangePlaces() {
        // The second equaliser moves to the head of the rack: it is the first of its type now, and the other the second.
        val moved = project.edited(MoveEffect(keys, eq2, MoveDirection.Up)).edited(MoveEffect(keys, eq2, MoveDirection.Up))

        val list = AutomationUiMapper.list(moved, keys)

        assertEquals(listOf(eq2, eq1, reverb), list.effects.map { it.effect })
        assertEquals(listOf("Parametric EQ", "Parametric EQ 2", "Reverb"), list.effects.map { it.label })
        assertEquals(
            persistentListOf(
                LaneEntryUi(secondEqBandOneGain, "Parametric EQ · Band 1 · Gain", AutomationMark.Off),
                LaneEntryUi(bandThreeFrequency, "Parametric EQ 2 · Band 3 · Frequency", AutomationMark.On),
                LaneEntryUi(reverbMix, "Reverb · Mix", AutomationMark.On),
            ),
            list.automated,
        )
        assertEquals(listOf("Band 1 · Gain" to AutomationMark.Off), list.effects[0].marked(), "the curve went with its equaliser")
        assertEquals(listOf("Band 3 · Frequency" to AutomationMark.On), list.effects[1].marked())

        // A lane that showed the gain shows it still, under the name its equaliser has now.
        val lane = laneOn(moved, keys, secondEqBandOneGain)
        assertEquals(secondEqBandOneGain, lane.target)
        assertEquals("Parametric EQ · Band 1 · Gain", lane.title)
        assertEquals(project.automation(secondEqBandOneGain), lane.curve)
    }

    @Test
    fun aLaneCarriesTheListOfItsRowWhicheverSettingItShows() {
        for (target in listOf(keysVolume, keysPan, reverbMix, secondEqBandOneGain)) {
            assertEquals(AutomationUiMapper.list(project, keys), laneOn(project, keys, target).settings, "$target")
        }
        assertEquals(AutomationUiMapper.list(project, RackTarget.Master), laneOn(project, RackTarget.Master, AutomationTarget.MasterVolume).settings)
    }

    /** A setting the pass that is being recorded has written is marked by its working curve, as its control and its lane are. */
    @Test
    fun aSettingThePassHasWrittenIsMarkedInTheListByItsWorkingCurve() {
        val tone = AutomationProjects.tone
        val working = project.curve(tone, 0.0 to 0.3f, 2.0 to 0.6f)
        val view = AutomationViewState().opened(drums)

        val during = assertNotNull(AutomationUiMapper.lane(project, view, drums, Beats.Zero, locked = false, pass = mapOf(tone to working))).settings

        assertEquals(listOf("Drive" to AutomationMark.On, "Tone" to AutomationMark.On), during.effects[0].marked())
        assertEquals(listOf("Distortion · Drive", "Distortion · Tone", "Parametric EQ · Band 2 · Gain"), during.automated.map { it.label })
        assertEquals(during, AutomationUiMapper.list(project, drums, mapOf(tone to working)))

        // Without the pass the document has no curve for the tone.
        val after = assertNotNull(AutomationUiMapper.lane(project, view, drums, Beats.Zero, locked = false)).settings
        assertEquals(listOf("Drive" to AutomationMark.On), after.effects[0].marked())
    }

    /**
     * The store drops the setting a lane showed when it reads a project that no longer has it
     * (`AutomationViewState.reconciled`), so the lane is on the row's volume from then on. Undo hands the project back
     * with the effect and its curves; the lane stays on the volume, and the setting is in the list to be chosen again.
     */
    @Test
    fun aLaneWhoseEffectIsRemovedShowsTheVolumeAndUndoBringsTheEffectAndItsCurvesBack() {
        val store = AutomationViewStore()
        store.state(project)
        store.update { it.opened(keys).showing(keys, reverbMix) }
        assertEquals(reverbMix, lane(project, keys, store.state(project)).target)

        val without = project.edited(RemoveEffect(keys, reverb))
        // The mapper alone, given what the store held before it read the project: the volume, not a lane of nothing.
        assertEquals(keysVolume, lane(without, keys, store.states.value).target)
        val fallen = lane(without, keys, store.state(without))
        assertEquals(keysVolume, fallen.target)
        assertEquals("Volume", fallen.title)
        assertEquals(without.automation(keysVolume), fallen.curve)
        assertEquals(listOf("Parametric EQ", "Parametric EQ 2"), fallen.settings.effects.map { it.label })
        assertEquals(listOf(bandThreeFrequency, secondEqBandOneGain), fallen.settings.automated.map { it.target }, "the reverb's curve left with it")

        // The removal is undone: the history hands back the project as it was.
        val back = lane(project, keys, store.state(project))
        assertEquals(keysVolume, back.target, "the lane does not jump back: the setting was forgotten when it named nothing")
        assertEquals(AutomationUiMapper.list(project, keys), back.settings)
        assertEquals(LaneEntryUi(reverbMix, "Reverb · Mix", AutomationMark.On), back.settings.automated[1], "the effect is back in the list with its curve")

        // Chosen again, it is shown again with the curve it had.
        store.update { it.showing(keys, reverbMix) }
        val again = lane(project, keys, store.state(project))
        assertEquals(reverbMix, again.target)
        assertEquals(project.automation(reverbMix), again.curve)
        assertTrue(again.playing)
    }

    // --- A setting its effect is not using (spec FR-050) --------------------------------------------------------------------

    @Test
    fun aBandsGainIsNotInUseWhileTheBandIsACutAndTheLaneSaysWhy() {
        val gain = AutomationProjects.bandGain
        val used = laneOn(project, drums, gain)
        assertFalse(used.unused)
        assertNull(used.unusedReason)
        assertTrue(used.playing)

        val equaliser = assertIs<EqSettings>(assertNotNull(project.effect(drums, AutomationProjects.equaliser)).settings)
        for (type in listOf(EqBandType.LowCut, EqBandType.HighCut)) {
            val cut = project.edited(SetEffectSettings(drums, AutomationProjects.equaliser, equaliser.withBand(1) { it.copy(type = type) }))

            val lane = laneOn(cut, drums, gain)

            assertTrue(lane.unused, "$type")
            assertEquals("Not in use: this band is a cut", lane.unusedReason, "$type")
            assertEquals(project.automation(gain), lane.curve, "the curve is kept as it is")
            assertTrue(lane.on, "and stays switched on")
            assertFalse(lane.playing, "it is drawn as one that does not play")
            assertEquals(cut.plain(gain), lane.value, "and the setting rests at its stored value")
            // It is listed and marked as before: the curve is there.
            assertEquals(listOf("Parametric EQ · Band 2 · Gain" to AutomationMark.On), lane.settings.automated.filter { it.target == gain }.map { it.label to it.mark })

            // The cut's own frequency and the gain of a band beside it are in use.
            for (other in listOf(SettingKey("frequency", band = 1), SettingKey("gain", band = 2))) {
                val beside = laneOn(cut, drums, AutomationTarget.EffectKnob(drums, AutomationProjects.equaliser, other))
                assertFalse(beside.unused, "$type $other")
                assertNull(beside.unusedReason, "$type $other")
            }
        }
    }

    @Test
    fun aDelaysFreeTimeIsNotInUseWhileSyncIsOnAndTheLaneSaysWhy() {
        val time = AutomationProjects.delayTime
        val free = project.with(time, 0.0 to 0.2f, 4.0 to 0.6f)
        val used = laneOn(free, bass, time)
        assertFalse(used.unused)
        assertNull(used.unusedReason)
        assertTrue(used.playing)

        val delay = assertIs<DelaySettings>(assertNotNull(free.effect(bass, AutomationProjects.delay)).settings)
        val inTime = free.edited(SetEffectSettings(bass, AutomationProjects.delay, delay.copy(sync = true)))

        val lane = laneOn(inTime, bass, time)

        assertTrue(lane.unused)
        assertEquals("Not in use: the delay follows the tempo", lane.unusedReason)
        assertEquals(free.automation(time), lane.curve)
        assertFalse(lane.playing)
        assertEquals(inTime.plain(time), lane.value)

        val feedback = laneOn(inTime, bass, AutomationTarget.EffectKnob(bass, AutomationProjects.delay, SettingKey("feedback")))
        assertFalse(feedback.unused)
        assertNull(feedback.unusedReason)
    }

    @Test
    fun aSettingOfTheRowItselfIsAlwaysInUse() {
        for ((owner, target) in listOf(keys to keysVolume, keys to keysPan, RackTarget.Master to AutomationTarget.MasterVolume)) {
            val lane = laneOn(project, owner, target)
            assertFalse(lane.unused, "$target")
            assertNull(lane.unusedReason, "$target")
        }
    }

    /**
     * The lane's line and the grey curve are told by two answers, `AutomationCopy.unusedReason` and
     * `AutomationUiMapper.used`, which both read `EffectSetting.usedBy`: for every knob of every effect, in every state
     * that leaves one unused, a setting has a reason exactly when it is not in use.
     */
    @Test
    fun aSettingHasAReasonExactlyWhenItsEffectIsNotUsingIt() {
        val effect = EffectId("effect")
        val states: List<EffectSettings> = EffectType.entries.map { EffectSettings.defaultOf(it) } +
            EqBandType.entries.map { type -> EqSettings(List(EqSettings.BANDS) { EqBand(type = type, frequencyHz = 1000f) }.toPersistentList()) } +
            listOf(DelaySettings(sync = true), DelaySettings(sync = false))
        var unused = 0
        for (settings in states) {
            val type = assertNotNull(settings.type)
            val held = AutomationProjects.mix().withKeysChain { persistentListOf(Effect(effect, settings = settings)) }
            for (setting in EffectSettings.settingsOf(type)) {
                val target = AutomationTarget.EffectKnob(keys, effect, SettingKey.of(setting))
                val used = setting.usedBy(settings)
                assertEquals(used, AutomationUiMapper.used(held, target), "$settings $setting")
                assertEquals(used, AutomationCopy.unusedReason(target, held) == null, "$settings $setting")
                if (!used) unused++
            }
        }
        // Four gains under each of the two cuts, and the time of the two delays that are in time, a new delay among them.
        assertEquals(2 * EqSettings.BANDS + 2, unused)
    }
}
