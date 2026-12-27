package audio.tembra.ui.automation

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.automated
import audio.tembra.core.automation.automatedTargets
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.plain
import audio.tembra.core.automation.scale
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddTrack
import audio.tembra.core.project.Beats
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.MoveDirection
import audio.tembra.core.project.Pan
import audio.tembra.core.project.Percent
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.Project
import audio.tembra.core.project.rack
import audio.tembra.data.metronome.FakeMetronomePreferences
import audio.tembra.data.timeline.FakeTimelinePreferences
import audio.tembra.ui.effects.MasterEffectsViewModel
import audio.tembra.ui.effects.RackCallbacks
import audio.tembra.ui.effects.RackTestSession
import audio.tembra.ui.effects.RackUi
import audio.tembra.ui.effects.RackViewStore
import audio.tembra.ui.mixer.MixerWindowViewModel
import audio.tembra.ui.mixer.StripUi
import audio.tembra.ui.pads.PadsViewStore
import audio.tembra.ui.platform.FakeAudioFilePicker
import audio.tembra.ui.platform.FakeWindowCapabilities
import audio.tembra.ui.platform.FakeWindowControls
import audio.tembra.ui.session.AutomationProjects
import audio.tembra.ui.timeline.TimelineViewModel
import audio.tembra.ui.tracksettings.TrackSettingsViewModel
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * SC-010 (feature 015): the marks on the controls, the counts in the two menu entries, the dot, the list and the lanes
 * never disagree with the project in 200 randomised edits. One session and the application's one automation store,
 * and on them the state holders of every screen that shows automation: the Timeline (the headers, the lanes, the
 * mixer sheet's strips, the master strip, its bar and the Master row), the mixer's own window, the track settings and
 * the master effects screen. The edits are automation's own (points added, moved and removed on a track's volume and
 * pan, on the master volume and on the knobs of the tracks' and the master's effects; the switch; "Clear automation";
 * "Record moves"), made through the commands of a screen drawn at random, mixed with what changes the settings there
 * are (effects added, removed and moved, tracks added and deleted), with undo and redo, and with what the store alone
 * holds (lanes opened and closed, the master's among them, and a setting chosen in a lane's list). After each one
 * every screen's state is compared with the project and the store. Seeded, so a failure names a step that fails again.
 *
 * What is expected is read from the document, not through `AutomationUiMapper`: a setting's curve is
 * `Project.automation`, a row's settings are its own and its rack's knobs in `EffectSettings.settingsOf`'s order, and
 * a value on show is the curve's own `valueAt` the place the stopped session stands at, which the walk moves about
 * the first four bars. The project is never played, so no pass writes.
 *
 * What the walk reached is held too (Phase 9 review R4): a curve on each of the five kinds of setting, every mark,
 * a track's lane and the master's, a value on show that was a curve's and not the stored one; and after the walk
 * every track is deleted and the steps go on in a project without tracks, which the Master row is offered in.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AutomationAgreementTest {

    private val dispatcher = StandardTestDispatcher()
    private val bed = RackTestSession(dispatcher, AutomationProjects.mix())
    private val session = bed.session

    /** The application's one automation store (research R22): the session's recorder and every state holder read this one. */
    private val store = bed.automation
    private val racks = RackViewStore()

    /** The Timeline: its headers, its lanes with the Master row, the mixer sheet's strips, the master strip and its bar. */
    private lateinit var timeline: TimelineViewModel

    /** The mixer's own window, over the same session. */
    private lateinit var window: MixerWindowViewModel

    /** The track settings screen, pointed at each track in turn. */
    private lateinit var settings: TrackSettingsViewModel
    private lateinit var master: MasterEffectsViewModel

    /** Every mark a control was expected to carry, and so carried, at some step: what says the walk met all three. */
    private val marksOnShow = mutableSetOf<AutomationMark>()

    /** The kinds of setting that had a curve at some step: what says the walk drew on every kind there is. */
    private val kindsDrawn = mutableSetOf<Kind>()

    /** How many values on show were a curve's and other than the stored one: what says a place away from a curve's start was looked at. */
    private var curveValuesOnShow = 0

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        timeline = TimelineViewModel(session, FakeAudioFilePicker(), FakeMetronomePreferences(), FakeTimelinePreferences(), FakeWindowControls(), FakeWindowCapabilities(), racks, PadsViewStore(), store)
        window = MixerWindowViewModel(session, FakeWindowCapabilities(multipleWindows = true), store)
        settings = TrackSettingsViewModel(session, racks, FakeMetronomePreferences(), PadsViewStore(), store)
        master = MasterEffectsViewModel(session, racks, FakeMetronomePreferences(), store)
    }

    @AfterTest
    fun tearDown() {
        bed.close()
        Dispatchers.resetMain()
    }

    private fun project(): Project = assertNotNull(session.state.value.project)

    @Test
    fun twoHundredRandomEditsNeverLeaveAMarkACountAListOrALaneAtOddsWithTheProject() = runTest(dispatcher) {
        bed.open(this)
        val random = Random(SEED)
        val steps = walk(random)
        var mostCurves = 0
        var trackLaneSeen = false
        var masterLaneSeen = false
        var masterCurveSeen = false

        steps.forEachIndexed { number, step ->
            make(step, random)
            assertEveryScreenAgrees("after step ${number + 1} of $STEPS ($step, seed $SEED)")

            val project = project()
            val shown = timeline.uiState.value
            mostCurves = maxOf(mostCurves, project.automatedTargets.size)
            trackLaneSeen = trackLaneSeen || shown.tracks.any { it.lane != null }
            masterLaneSeen = masterLaneSeen || shown.masterLane != null
            masterCurveSeen = masterCurveSeen || shown.masterAutomationCount > 0
        }

        assertEquals(Step.entries.toSet(), steps.toSet(), "every kind of step was made")
        assertTrue(mostCurves >= 3, "curves were drawn: the project held $mostCurves at most")
        assertEquals(AutomationMark.entries.toSet(), marksOnShow, "every mark was on a control")
        assertEquals(Kind.entries.toSet(), kindsDrawn, "a curve was drawn on every kind of setting")
        assertTrue(curveValuesOnShow > 0, "no control ever showed a curve's value that was not its stored one")
        assertTrue(trackLaneSeen, "a track's lane was open")
        assertTrue(masterLaneSeen, "the master's lane was open")
        assertTrue(masterCurveSeen, "a setting of the master had a curve")

        // A project without tracks (spec FR-006): every track goes, one by one, and the steps go on with what is left,
        // which is the master's. No track is added, so the project stays without one.
        while (project().tracks.isNotEmpty()) {
            val track = project().tracks.last()
            session.edit(DeleteTrack(track.id))
            assertEveryScreenAgrees("after ${track.name} was deleted at the walk's end (seed $SEED)")
        }
        // "Master automation" is offered there: the row opens, where the walk has not left it open.
        if (RackTarget.Master !in store.state(project()).lanes) timeline.automation.onShowMaster()
        assertEveryScreenAgrees("with the Master row asked for in the project without tracks (seed $SEED)")
        assertNotNull(timeline.uiState.value.masterLane, "the Master row did not open in a project without tracks")
        // An undo would bring a track back: the steps that follow are edits and the store's own.
        walk(random).filter { it != Step.AddTrack && it != Step.Undo && it != Step.Redo }.take(STEPS_WITHOUT_TRACKS).forEachIndexed { number, step ->
            make(step, random)
            assertEveryScreenAgrees("after step ${number + 1} of $STEPS_WITHOUT_TRACKS without tracks ($step, seed $SEED)")
            assertTrue(project().tracks.isEmpty(), "a step without tracks made one ($step)")
        }
    }

    /** Every screen's state against the project and the store as they stand, and what the walk has reached noted. */
    private fun TestScope.assertEveryScreenAgrees(context: String) {
        runCurrent()
        val project = project()
        // The store as a reader of the open project is given it: without what the project no longer has.
        val view = store.state(project)
        assertTheTimelineAgrees(project, view, context)
        assertTheMixerWindowAgrees(project, view, context)
        assertTheTrackSettingsAgree(project, view, context)
        assertTheMasterEffectsAgree(project, view, context)
        assertTheMasterVolumeOnShowIsOne(project, context)
        for (target in project.automatedTargets) kindsDrawn += kindOf(target)
    }

    // --- The steps ---------------------------------------------------------------------------------------------------

    private enum class Step {
        AddPoint, MovePoint, RemovePoint, Switch, Clear, Arm,
        OpenLane, CloseLane, ShowMaster, ChooseSetting, Seek,
        AddEffect, RemoveEffect, MoveEffect, AddTrack, DeleteTrack, Undo, Redo,
    }

    /** The kinds of setting a curve can be drawn on: a track's two own, the master's own, and a knob of either's rack. */
    private enum class Kind { TrackVolume, TrackPan, MasterVolume, TrackKnob, MasterKnob }

    private fun kindOf(target: AutomationTarget): Kind = when (target) {
        is AutomationTarget.TrackVolume -> Kind.TrackVolume
        is AutomationTarget.TrackPan -> Kind.TrackPan
        AutomationTarget.MasterVolume -> Kind.MasterVolume
        is AutomationTarget.EffectKnob -> when (target.rack) {
            is RackTarget.Track -> Kind.TrackKnob
            RackTarget.Master -> Kind.MasterKnob
        }
    }

    /**
     * The walk: each kind of step as often as [WEIGHTED] says, in an order drawn from [random]. Every kind is made
     * whatever the seed, since the kinds are dealt and not drawn.
     */
    private fun walk(random: Random): List<Step> = List(STEPS) { WEIGHTED[it % WEIGHTED.size] }.shuffled(random)

    /** The row a step is made on: the master one time in three, so that it is walked as often as any track. */
    private fun owner(project: Project, random: Random): RackTarget =
        if (project.tracks.isEmpty() || random.nextInt(3) == 0) RackTarget.Master else RackTarget.Track(project.tracks.random(random).id)

    /** Every setting of [owner]'s row that can follow a curve: its own, then its rack's knobs, effect by effect. */
    private fun settingsOf(project: Project, owner: RackTarget): List<AutomationTarget> {
        val own: List<AutomationTarget> = when (owner) {
            is RackTarget.Track -> listOf(AutomationTarget.TrackVolume(owner.id), AutomationTarget.TrackPan(owner.id))
            RackTarget.Master -> listOf(AutomationTarget.MasterVolume)
        }
        return own + knobsOf(project, owner)
    }

    /** The knobs of [owner]'s rack, in the rack's order and each effect's in its settings' order; an effect of an unknown type has none. */
    private fun knobsOf(project: Project, owner: RackTarget): List<AutomationTarget.EffectKnob> =
        project.rack(owner)?.chain.orEmpty().flatMap { effect ->
            effect.type?.let { type -> EffectSettings.settingsOf(type).map { AutomationTarget.EffectKnob(owner, effect.id, SettingKey.of(it)) } }.orEmpty()
        }

    /** A setting of [owner]'s row: the row's own half of the time, so that the volumes are drawn as often as all the knobs together. */
    private fun setting(project: Project, owner: RackTarget, random: Random): AutomationTarget {
        val all = settingsOf(project, owner)
        return if (random.nextBoolean()) all.filter { it !is AutomationTarget.EffectKnob }.random(random) else all.random(random)
    }

    /** The intents of the rack of [owner]: the track settings screen's for a track, the master effects screen's for the master. */
    private fun rack(owner: RackTarget): RackCallbacks = when (owner) {
        is RackTarget.Track -> settings.also { it.open(owner.id) }.rackCallbacks
        RackTarget.Master -> master.rackCallbacks
    }

    private fun make(step: Step, random: Random) {
        val project = project()
        val owner = owner(project, random)
        // Automation's commands as one of the four screens was handed them: they are the same commands over one store.
        val commands = listOf(timeline.automation, window.automation, settings.automation, master.automation).random(random)
        val any = setting(project, owner, random)
        // A setting that has a curve: of the row when it has one, else of the project.
        val drawn = project.automated(owner).randomOrNull(random) ?: project.automatedTargets.randomOrNull(random)
        val effect = project.rack(owner)?.chain?.randomOrNull(random)
        when (step) {
            Step.AddPoint -> commands.onAddPoint(any, Beats(random.nextInt(PLACES) * PLACE_BEATS))
            Step.MovePoint -> drawn?.let { move(commands, it, project, random) }
            Step.RemovePoint -> drawn?.let { commands.onDeletePoint(it, random.nextInt(pointsOf(project, it))) }
            Step.Switch -> drawn?.let { commands.onSetOn(it, project.automation(it)?.on != true) }
            Step.Clear -> drawn?.let(commands.onClear)
            Step.Arm -> commands.onArm(any, random.nextBoolean())
            Step.OpenLane -> commands.onOpenLane(owner)
            // A lane that is open, when one is.
            Step.CloseLane -> commands.onCloseLane(store.state(project).lanes.randomOrNull(random) ?: owner)
            Step.ShowMaster -> commands.onShowMaster()
            Step.ChooseSetting -> commands.onChooseSetting(owner, any)
            // The stopped playhead moved to one of the places points are added at: the values on show are taken there.
            Step.Seek -> session.seek(Beats(random.nextInt(PLACES) * PLACE_BEATS))
            Step.AddEffect -> rack(owner).onAdd(EffectType.entries.random(random))
            Step.RemoveEffect -> effect?.let { rack(owner).onRemove(it.id) }
            Step.MoveEffect -> effect?.let { rack(owner).onMove(it.id, MoveDirection.entries.random(random)) }
            Step.AddTrack -> session.edit(AddTrack())
            // The last track stays, so that there is always a track's row to compare.
            Step.DeleteTrack -> if (project.tracks.size > 1) session.edit(DeleteTrack(project.tracks.random(random).id))
            Step.Undo -> if (random.nextBoolean()) timeline.undo() else rack(owner).onUndo()
            Step.Redo -> if (random.nextBoolean()) timeline.redo() else rack(owner).onRedo()
        }
    }

    private fun pointsOf(project: Project, target: AutomationTarget): Int = assertNotNull(project.automation(target), "$target has no curve").points.size

    /**
     * One point of [target]'s curve dragged to another value, as its lane drags it: in the open lane of the setting's
     * row, on the setting, of the point it has selected, and released.
     */
    private fun move(commands: AutomationCallbacks, target: AutomationTarget, project: Project, random: Random) {
        val points = assertNotNull(project.automation(target), "$target has no curve").points
        val scale = assertNotNull(project.scale(target), "$target names no setting")
        val index = random.nextInt(points.size)
        commands.onOpenLane(target.owner)
        commands.onChooseSetting(target.owner, target)
        commands.onSelect(target, index, 1)
        commands.onMovePoints(target, index, listOf(points[index].copy(value = scale.valueAt(random.nextFloat()))))
        commands.onSettle()
    }

    // --- What the project holds ----------------------------------------------------------------------------------------

    private fun markOf(curve: AutomationCurve?): AutomationMark = when (curve?.on) {
        null -> AutomationMark.None
        true -> AutomationMark.On
        false -> AutomationMark.Off
    }

    /**
     * What the control of [target] is to be given: its mark and its menu's state from the document, "Record moves" from
     * the store. Every call is held against a control on show, so the mark is noted as one that was on show.
     */
    private fun control(project: Project, view: AutomationViewState, target: AutomationTarget): ControlAutomationUi {
        val curve = project.automation(target)
        val mark = markOf(curve)
        marksOnShow += mark
        return ControlAutomationUi(target = target, mark = mark, armed = target in view.armed, hasCurve = curve != null, on = curve?.on == true)
    }

    /** The place the stopped session stands at: where every value on show is taken. */
    private fun place(): Beats = assertIs<PlaybackState.Stopped>(session.state.value.playback, "the walk never plays").positionBeats

    /**
     * The value the control of [target] is to show, in the setting's own unit, from the document and the core alone:
     * its curve's at [place] while it follows one, else the stored one. Every call is held against a control on show,
     * so a curve's value that is not the stored one is noted as one that was on show.
     */
    private fun valueOnShow(project: Project, target: AutomationTarget): Float {
        val plain = assertNotNull(project.plain(target), "$target names no setting")
        val curve = project.automation(target)?.takeIf { it.on } ?: return plain
        val value = curve.valueAt(place(), assertNotNull(project.scale(target), "$target names no setting"))
        if (value != plain) curveValuesOnShow++
        return value
    }

    /** How many settings of [owner]'s row have a curve. */
    private fun curvesOf(project: Project, owner: RackTarget): Int = settingsOf(project, owner).count { project.automation(it) != null }

    private fun nameOf(project: Project, owner: RackTarget): String = when (owner) {
        is RackTarget.Track -> project.tracks.first { it.id == owner.id }.name
        RackTarget.Master -> "Master"
    }

    /**
     * The list of [owner]'s row (spec FR-012): "Volume" and "Pan", or "Master volume" alone; the knobs that have a
     * curve, named with their effects, in the order the document reports them; then the rack's effects, each with its
     * knobs. Every entry carries the mark of its setting.
     */
    private fun settingList(project: Project, owner: RackTarget): LaneListUi {
        fun entry(target: AutomationTarget, label: String) = LaneEntryUi(target, label, markOf(project.automation(target)))
        val fixed = when (owner) {
            is RackTarget.Track -> listOf(entry(AutomationTarget.TrackVolume(owner.id), "Volume"), entry(AutomationTarget.TrackPan(owner.id), "Pan"))
            RackTarget.Master -> listOf(entry(AutomationTarget.MasterVolume, "Master volume"))
        }
        val automated = project.automated(owner).filterIsInstance<AutomationTarget.EffectKnob>().map { entry(it, AutomationCopy.listed(it, project)) }
        val effects = project.rack(owner)?.chain.orEmpty().mapIndexedNotNull { index, effect ->
            effect.type?.let { type ->
                val knobs = EffectSettings.settingsOf(type).map { AutomationTarget.EffectKnob(owner, effect.id, SettingKey.of(it)) }
                LaneEffectUi(effect.id, index, AutomationCopy.effect(owner, effect.id, project), knobs.map { entry(it, AutomationCopy.title(it, project)) }.toPersistentList())
            }
        }
        return LaneListUi(fixed = fixed.toPersistentList(), automated = automated.toPersistentList(), effects = effects.toPersistentList())
    }

    // --- The comparisons ---------------------------------------------------------------------------------------------

    /**
     * The Timeline: every header's gain and every strip of the mixer sheet with their marks, each track's count with
     * the words of its menu's entry and the dot on the button that opens the menu, each open lane, and for the master
     * its strip, the bar's volume, the overflow's entry and the Master row.
     */
    private fun TestScope.assertTheTimelineAgrees(project: Project, view: AutomationViewState, context: String) {
        runCurrent()
        val state = timeline.uiState.value
        assertEquals(project.tracks.map { it.id }, state.tracks.map { it.id }, context)
        assertEquals(project.tracks.map { it.id }, state.mixer.strips.map { it.id }, context)
        for ((index, track) in project.tracks.withIndex()) {
            val owner = RackTarget.Track(track.id)
            val header = state.tracks[index]
            val where = "${track.name}, $context"
            assertEquals(control(project, view, AutomationTarget.TrackVolume(track.id)), header.volume, "the header's gain of $where")
            assertAgrees(state.mixer.strips[index], project, view, "the sheet's strip of $where")

            val curves = curvesOf(project, owner)
            val open = owner in view.lanes
            assertEquals(curves, header.automationCount, "the count of $where")
            val entry = when {
                open -> "Hide automation"
                curves > 0 -> "Automation · $curves"
                else -> "Automation"
            }
            assertEquals(entry, AutomationCopy.trackMenuEntry(open = header.lane != null, curves = header.automationCount), "the menu's entry of $where")
            assertEquals(curves > 0 && !open, header.automationCount > 0 && header.lane == null, "the dot on the menu's button of $where")
            assertAgrees(header.lane, owner, project, view, "the lane of $where")
        }

        val volume = control(project, view, AutomationTarget.MasterVolume)
        assertEquals(volume, state.mixer.master.volume, "the sheet's master strip, $context")
        assertEquals(volume, state.transport.master, "the Timeline's bar, $context")
        val masterCurves = curvesOf(project, RackTarget.Master)
        assertEquals(masterCurves, state.masterAutomationCount, "the master's count, $context")
        val masterEntry = when {
            RackTarget.Master in view.lanes -> "Hide master automation"
            masterCurves > 0 -> "Master automation · $masterCurves"
            else -> "Master automation"
        }
        assertEquals(masterEntry, AutomationCopy.overflowEntry(open = state.masterLane != null, curves = state.masterAutomationCount), "the overflow's entry, $context")
        assertAgrees(state.masterLane, RackTarget.Master, project, view, "the Master row's lane, $context")
    }

    /** The mixer's own window: every strip's fader and pan knob and the master's fader. */
    private fun TestScope.assertTheMixerWindowAgrees(project: Project, view: AutomationViewState, context: String) {
        runCurrent()
        val state = window.uiState.value
        assertEquals(project.tracks.map { it.id }, state.strips.map { it.id }, context)
        for ((index, track) in project.tracks.withIndex()) assertAgrees(state.strips[index], project, view, "the window's strip of ${track.name}, $context")
        assertEquals(control(project, view, AutomationTarget.MasterVolume), state.master.volume, "the window's master strip, $context")
    }

    /** The track settings of every track in turn: the two sliders, each card's knobs and the screen's bar. */
    private fun TestScope.assertTheTrackSettingsAgree(project: Project, view: AutomationViewState, context: String) {
        for (track in project.tracks) {
            settings.open(track.id)
            runCurrent()
            val state = settings.uiState.value
            val where = "the settings of ${track.name}, $context"
            assertEquals(track.id, state.trackId, where)
            assertEquals(control(project, view, AutomationTarget.TrackVolume(track.id)), state.volume, "the gain slider in $where")
            assertEquals(control(project, view, AutomationTarget.TrackPan(track.id)), state.panAutomation, "the pan slider in $where")
            assertKnobsAgree(assertNotNull(state.rack, where), RackTarget.Track(track.id), project, view, where)
            assertEquals(control(project, view, AutomationTarget.MasterVolume), state.transport.master, "the bar of $where")
            assertEquals(view.request != null, state.showRequested, where)
        }
    }

    /** The master effects screen: each card's knobs and the screen's bar. */
    private fun TestScope.assertTheMasterEffectsAgree(project: Project, view: AutomationViewState, context: String) {
        runCurrent()
        val state = master.uiState.value
        val where = "the master effects screen, $context"
        assertKnobsAgree(state.rack, RackTarget.Master, project, view, where)
        assertEquals(control(project, view, AutomationTarget.MasterVolume), state.transport.master, "the bar of $where")
        assertEquals(view.request != null, state.showRequested, where)
        assertFalse(state.automationLocked, "no take runs: $where")
    }

    /**
     * The master volume on show is one number on the sheet's strip, on the window's strip and on the three bars, and
     * the stored one while the volume follows no curve: the fader and the bars' sliders are controls of one setting.
     */
    private fun TestScope.assertTheMasterVolumeOnShowIsOne(project: Project, context: String) {
        runCurrent()
        val shown = timeline.uiState.value.mixer.master.percent
        assertEquals(shown, timeline.uiState.value.transport.masterVolume, "the Timeline's bar beside the master strip, $context")
        assertEquals(shown, window.uiState.value.master.percent, "the window's master strip beside the sheet's, $context")
        // The track settings are a track's: without tracks there is no such screen to compare.
        if (project.tracks.isNotEmpty()) assertEquals(shown, settings.uiState.value.transport.masterVolume, "the track settings' bar beside the master strip, $context")
        assertEquals(shown, master.uiState.value.transport.masterVolume, "the master effects screen's bar beside the master strip, $context")
        assertEquals(Percent.clamped(valueOnShow(project, AutomationTarget.MasterVolume).roundToInt()).value, shown, "the master volume at ${place()}, $context")
    }

    /** [strip] carries what its track's fader and pan knob are to be given, and the values they are to show at the session's place. */
    private fun assertAgrees(strip: StripUi, project: Project, view: AutomationViewState, where: String) {
        val volume = AutomationTarget.TrackVolume(strip.id)
        val pan = AutomationTarget.TrackPan(strip.id)
        assertEquals(control(project, view, volume), strip.volume, "the fader on $where")
        assertEquals(control(project, view, pan), strip.panAutomation, "the pan knob on $where")
        assertEquals(GainDb.clamped(valueOnShow(project, volume)), strip.gainDb, "the fader's value at ${place()} on $where")
        assertEquals(Pan(valueOnShow(project, pan).roundToInt()), strip.pan, "the pan knob's value at ${place()} on $where")
    }

    /** Every card of [rack], the rack of [owner], carries for each knob of its effect what the knob is to be given, and nothing else. */
    private fun assertKnobsAgree(rack: RackUi, owner: RackTarget, project: Project, view: AutomationViewState, where: String) {
        val chain = assertNotNull(project.rack(owner), where).chain
        assertEquals(chain.map { it.id }, rack.effects.map { it.id }, where)
        val knobs = knobsOf(project, owner).groupBy { it.effect }
        for ((index, effect) in chain.withIndex()) {
            val expected = knobs[effect.id].orEmpty().associate { it.key to control(project, view, it) }
            assertEquals(expected, rack.effects[index].automation.toMap(), "the knobs of card ${index + 1} in $where")
        }
    }

    /**
     * [lane] is the lane of [owner]'s row as the store and the project have it: none while the row's lane is closed,
     * else the setting the store remembers for the row with its curve, its switch, its stored value and its scale,
     * what is armed and selected there, and the list of the row's settings.
     */
    private fun assertAgrees(lane: LaneUi?, owner: RackTarget, project: Project, view: AutomationViewState, where: String) {
        if (owner !in view.lanes) {
            assertNull(lane, "a closed lane is on show: $where")
            return
        }
        val shown = assertNotNull(lane, "an open lane is not on show: $where")
        val target = view.settingOf(owner)
        val curve = project.automation(target)
        assertEquals(owner, shown.owner, where)
        assertEquals(target, shown.target, "the setting of $where")
        assertEquals(nameOf(project, owner), shown.ownerName, "the row's name on $where")
        assertEquals(AutomationCopy.listed(target, project), shown.title, "the setting's name on $where")
        assertEquals(curve, shown.curve, "the curve of $where")
        assertEquals(curve?.on == true, shown.on, "the switch of $where")
        assertEquals(project.plain(target), shown.plain, "the stored value of $where")
        assertEquals(project.scale(target), shown.scale, "the scale of $where")
        assertEquals(target in view.armed, shown.armed, "\"Record moves\" on $where")
        assertEquals(view.selection?.takeIf { it.target == target }, shown.selection, "the selection of $where")
        assertFalse(shown.written, "no pass writes: $where")
        assertFalse(shown.locked, "no take runs: $where")
        assertEquals(settingList(project, owner), shown.settings, "the list of $where")
    }

    private companion object {
        const val STEPS = 200

        /** The steps made after the walk in the project without tracks. */
        const val STEPS_WITHOUT_TRACKS = 30
        const val SEED = 20261227

        /** A point is added at one of this many places, half a beat apart, over the first four bars. */
        const val PLACES = 33
        const val PLACE_BEATS = 0.5

        /**
         * Each kind of step as often as it is made in a round of forty-three: points are added more often than they go,
         * so curves grow, and what only the store holds, and the playhead's place, is mixed among the edits.
         */
        val WEIGHTED: List<Step> = buildList {
            repeat(8) { add(Step.AddPoint) }
            repeat(4) { add(Step.MovePoint) }
            repeat(2) { add(Step.RemovePoint) }
            repeat(3) { add(Step.Switch) }
            add(Step.Clear)
            repeat(2) { add(Step.Arm) }
            repeat(3) { add(Step.Seek) }
            repeat(3) { add(Step.OpenLane) }
            repeat(2) { add(Step.CloseLane) }
            repeat(2) { add(Step.ShowMaster) }
            repeat(3) { add(Step.ChooseSetting) }
            repeat(2) { add(Step.AddEffect) }
            add(Step.RemoveEffect)
            add(Step.MoveEffect)
            add(Step.AddTrack)
            add(Step.DeleteTrack)
            repeat(3) { add(Step.Undo) }
            add(Step.Redo)
        }
    }
}
