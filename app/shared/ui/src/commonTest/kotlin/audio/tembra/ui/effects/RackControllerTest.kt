package audio.tembra.ui.effects

import androidx.compose.ui.unit.dp
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.automation
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.project.Project
import audio.tembra.core.project.effect
import kotlinx.coroutines.test.TestDispatcher
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DelaySettings
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.ReverbSettings
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.Beats
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.GainDb
import audio.tembra.core.project.MoveDirection
import audio.tembra.core.project.ProjectChange
import audio.tembra.core.project.SetAutomationOn
import audio.tembra.core.project.SetEffectSettings
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.SetRackOn
import audio.tembra.core.project.TrackField
import audio.tembra.core.project.rack
import audio.tembra.engine.perf.AudioHealth
import audio.tembra.ui.session.AutomationProjects
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The rack's state holder over the session and the fakes (feature 013, contracts/effects-session.md "State holders";
 * spec FR-011 to FR-015, FR-017, FR-026, FR-062; T079): the mapping to [RackUi] and every intent as exactly the
 * session calls of the contract. With it the watch slot of an open compressor and the held card (T097), remove with
 * its message, move, the rack's switch and reset (T114), and the presets (T136).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RackControllerTest {

    private val dispatcher = StandardTestDispatcher()
    private val bed = RackTestSession(dispatcher)
    private val session = bed.session
    private val engine = bed.engine
    private val drums = RackTarget.Track(bed.project.tracks[0].id)
    private val bass = RackTarget.Track(bed.project.tracks[1].id)
    private val store = RackViewStore()
    private val controller = RackController(session, store, bed.scope, drums)

    private val narrow = RackLayout.from(width = 360.dp, height = 800.dp)
    private val wide = RackLayout.from(width = 700.dp, height = 800.dp)

    @AfterTest
    fun tearDown() = bed.close()

    /**
     * The session's scope ends before `runTest` returns: a card a test leaves watched keeps the session reading (an
     * equaliser's spectrum is read thirty times a second for as long as it is watched), and `runTest` waits for
     * virtual time to run dry, which it then never does.
     */
    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        bed.open(this)
        try {
            block()
        } finally {
            bed.close()
        }
    }

    private fun rack(): RackUi = assertNotNull(controller.current, "the controller has a target")

    private fun card(index: Int): EffectUi = rack().effects[index]

    private fun chain(target: RackTarget = drums): List<Effect> = assertNotNull(session.state.value.project?.rack(target)).chain

    private fun drive(index: Int = 0): Float = (chain()[index].settings as DistortionSettings).drive

    private fun callsSince(mark: Int): List<String> = engine.calls.drop(mark)

    private fun types(): List<EffectType?> = chain().map { it.type }

    /** Every message the controller hands its host from here on, in order. */
    private fun TestScope.messages(): List<RackMessage> {
        val seen = mutableListOf<RackMessage>()
        backgroundScope.launch { controller.messages.collect { seen += it } }
        runCurrent()
        return seen
    }

    /** Adds an effect of [type] at the end of the drums' rack and returns its id. */
    private fun added(type: EffectType): EffectId {
        controller.add(type)
        return chain().last().id
    }

    // --- The mapping -------------------------------------------------------------------------------------------------

    @Test
    fun anEmptyRackOfATrackIsOnNamedAfterItsTrackAndReadyForAnEffect() = test {
        val ui = rack()
        assertEquals(drums, ui.target)
        assertEquals("Effects", ui.title)
        assertEquals("Drums", ui.owner)
        assertTrue(ui.on)
        assertEquals(emptyList(), ui.effects)
        assertTrue(ui.canAdd)
        assertFalse(ui.canUndo)
        assertFalse(ui.canRedo)
        assertEquals(bed.project.tempo, ui.tempo)
        assertEquals(bed.project.timeSignature, ui.signature)
    }

    @Test
    fun theMastersRackIsTitledMaster() = test {
        val master = RackController(session, store, bed.scope, RackTarget.Master)
        val ui = assertNotNull(master.current)
        assertEquals(RackTarget.Master, ui.target)
        assertEquals("Master", ui.title)
        assertEquals("Master", ui.owner)
    }

    @Test
    fun aControllerPointedAtNothingHasNoRack() = test {
        val unpointed = RackController(session, store, bed.scope)
        assertNull(unpointed.target)
        assertNull(unpointed.current)
        unpointed.add(EffectType.Delay)
        assertEquals(bed.project, session.state.value.project, "an intent without a target edits nothing")
    }

    @Test
    fun eachCardCarriesItsEffectItsPlaceItsNameAndItsCaption() = test {
        controller.add(EffectType.Distortion)
        controller.add(EffectType.ParametricEq)
        controller.add(EffectType.Compressor)
        val (first, second, third) = rack().effects

        assertEquals(chain()[0].id, first.id)
        assertEquals(0, first.index)
        assertEquals(EffectType.Distortion, first.type)
        assertEquals("Distortion", first.name)
        assertEquals("Default", first.caption)
        assertEquals("Default", first.preset)
        assertEquals(listOf("Default", "Warm Tube", "Tape Glue", "Crunch", "Hard Clip"), first.presets)
        assertTrue(first.on)
        assertTrue(first.sounds)
        assertEquals(DistortionSettings(), first.settings)
        assertTrue(first.isFirst)
        assertFalse(first.isLast)

        assertEquals(1, second.index)
        assertEquals("Parametric EQ", second.name)
        assertEquals(EqSettings.Default, second.settings)
        assertFalse(second.isFirst)
        assertFalse(second.isLast)

        assertEquals(2, third.index)
        assertEquals("Compressor", third.name)
        assertEquals(chain()[2].id, third.id)
        assertFalse(third.isFirst)
        assertTrue(third.isLast)
    }

    @Test
    fun theNamesOfTheFiveEffectsAreTheCopys() = test {
        EffectType.entries.forEach(controller::add)
        assertEquals(listOf("Distortion", "Parametric EQ", "Compressor", "Reverb", "Delay"), rack().effects.map { it.name })
        assertEquals(EffectType.entries, rack().effects.map { it.type })
    }

    @Test
    fun theCaptionReadsCustomOnceASettingLeavesItsPreset() = test {
        val id = added(EffectType.Distortion)
        controller.adjust(id, DistortionSettings(drive = 0.5f))
        assertEquals("Custom", card(0).caption)
        assertNull(card(0).preset)
        assertEquals(DistortionSettings(drive = 0.5f), card(0).settings)
    }

    @Test
    fun aCardSoundsWhileItsOwnSwitchAndTheRacksAreOn() = test {
        val id = added(EffectType.Reverb)
        controller.setOn(id, false)
        assertFalse(card(0).on)
        assertFalse(card(0).sounds)

        controller.setOn(id, true)
        session.edit(SetRackOn(drums, false))
        assertFalse(rack().on)
        assertTrue(card(0).on, "the rack's switch leaves the effect's own as it is")
        assertFalse(card(0).sounds)
    }

    @Test
    fun aRackOfEightTakesNoMore() = test {
        repeat(EffectRack.MAX - 1) { controller.add(EffectType.Delay) }
        assertTrue(rack().canAdd)
        controller.add(EffectType.Delay)
        assertFalse(rack().canAdd)

        controller.add(EffectType.Reverb)
        assertEquals(EffectRack.MAX, chain().size)
        assertEquals(EffectRack.MAX, rack().effects.size)
    }

    @Test
    fun anEffectOfAnUnknownTypeReadsUnavailableAndNeverSounds() = runTest(dispatcher) {
        val shimmer = Effect(EffectId("shimmer-1"), settings = UnknownEffectSettings("shimmer", JsonObject(mapOf("type" to JsonPrimitive("shimmer")))))
        val other = RackTestSession(dispatcher, bed.project.copy(masterEffects = EffectRack(chain = persistentListOf(shimmer))))
        try {
            other.open(this)
            val card = assertNotNull(RackController(other.session, RackViewStore(), other.scope, RackTarget.Master).current).effects.single()
            assertNull(card.type)
            assertEquals("Unavailable effect", card.name)
            assertEquals("", card.caption)
            assertNull(card.preset)
            assertEquals(emptyList(), card.presets)
            assertTrue(card.on)
            assertFalse(card.sounds, "the sound passes an effect this version does not know")
            assertNull(card.selectedBand)
        } finally {
            other.close()
        }
    }

    @Test
    fun theUiFlowEmitsTheRackAsItIsNow() = test {
        controller.add(EffectType.Delay)
        assertEquals(controller.current, controller.ui.first())
    }

    // --- Add, cards and bands ------------------------------------------------------------------------------------------

    @Test
    fun addAppendsTheEffectAtItsDefaultsSwitchedOnWithItsCardOpen() = test {
        val mark = engine.calls.size
        controller.add(EffectType.Compressor)

        val effect = chain().single()
        assertEquals(EffectType.Compressor, effect.type)
        assertTrue(effect.on)
        assertEquals(CompressorSettings(), effect.settings)
        assertEquals(listOf("createEffect(3)=1", "setRack(0,[1])"), callsSince(mark))
        assertTrue(card(0).open)
        assertTrue(session.state.value.canUndo)

        controller.add(EffectType.Delay)
        assertEquals(listOf(EffectType.Compressor, EffectType.Delay), chain().map { it.type })
        assertEquals(listOf(true, true), rack().effects.map { it.open }, "any number may be open until a host says otherwise")
    }

    @Test
    fun whereOneCardMayBeOpenAddingCollapsesTheOthers() = test {
        controller.layout(narrow)
        controller.add(EffectType.Distortion)
        controller.add(EffectType.Delay)
        assertEquals(listOf(false, true), rack().effects.map { it.open })
    }

    @Test
    fun theAddedCardIsTheOneToBringIntoViewUnderANewTokenEachTime() = test {
        controller.add(EffectType.Distortion)
        val first = card(0).reveal
        assertNotEquals(0, first)

        controller.add(EffectType.Delay)
        assertEquals(0, card(0).reveal, "only the latest added card asks")
        assertNotEquals(0, card(1).reveal)
        assertNotEquals(first, card(1).reveal)

        controller.hidden()
        assertEquals(0, card(1).reveal, "a host that left and returns is not scrolled again")
    }

    @Test
    fun aTapOnAHeaderOpensACollapsedCardAndCollapsesAnOpenOne() = test {
        val distortion = added(EffectType.Distortion)
        val delay = added(EffectType.Delay)

        controller.toggleCard(distortion)
        assertEquals(listOf(false, true), rack().effects.map { it.open })
        controller.toggleCard(distortion)
        assertEquals(listOf(true, true), rack().effects.map { it.open })

        controller.layout(narrow)
        controller.toggleCard(delay)
        assertEquals(listOf(false, true), rack().effects.map { it.open }, "where one may be open, opening one collapses the other")
        controller.toggleCard(delay)
        assertEquals(listOf(false, false), rack().effects.map { it.open })
    }

    @Test
    fun aLayoutThatAllowsOneOpenCardKeepsTheLatestOpenedAndAWiderOneReopensNothing() = test {
        val distortion = added(EffectType.Distortion)
        controller.add(EffectType.Reverb)
        controller.add(EffectType.Delay)
        controller.toggleCard(distortion)
        controller.toggleCard(distortion)

        controller.layout(narrow)
        assertEquals(listOf(true, false, false), rack().effects.map { it.open })

        controller.layout(wide)
        assertEquals(listOf(true, false, false), rack().effects.map { it.open })
    }

    @Test
    fun theCardsStateIsTheStoresSoAnotherHostOfTheSameRackSeesIt() = test {
        val delay = added(EffectType.Delay)
        val other = RackController(session, store, bed.scope, drums)
        assertTrue(assertNotNull(other.current).effects.single().open)
        other.toggleCard(delay)
        assertFalse(card(0).open)
    }

    @Test
    fun anEqualiserHasItsFirstBandSelectedUntilAnotherIsChosen() = test {
        val equaliser = added(EffectType.ParametricEq)
        val distortion = added(EffectType.Distortion)
        assertEquals(0, card(0).selectedBand)
        assertNull(card(1).selectedBand, "only an equaliser has bands")

        controller.selectBand(equaliser, 2)
        assertEquals(2, card(0).selectedBand)
        controller.toggleCard(equaliser)
        controller.toggleCard(equaliser)
        assertEquals(2, card(0).selectedBand, "kept while its card is collapsed")

        controller.selectBand(equaliser, EqSettings.BANDS)
        assertEquals(2, card(0).selectedBand, "a band the equaliser does not have is not selected")
        controller.selectBand(distortion, 1)
        assertNull(card(1).selectedBand)
    }

    // --- Switches and settings -----------------------------------------------------------------------------------------

    @Test
    fun setOnIsTheEffectsSwitchAndAStepOfItsOwn() = test {
        val id = added(EffectType.Compressor)
        val mark = engine.calls.size
        controller.setOn(id, false)
        assertFalse(chain().single().on)
        assertEquals(listOf("setEffectOn(1,false)"), callsSince(mark))

        controller.setOn(id, false)
        assertEquals(listOf("setEffectOn(1,false)"), callsSince(mark), "the switch already there is no edit")
        session.undo()
        assertTrue(chain().single().on)
        session.undo()
        assertEquals(emptyList(), chain())
    }

    @Test
    fun adjustIsTheCoalescingEditAndSettledEndsItsStep() = test {
        val id = added(EffectType.Distortion)
        val mark = engine.calls.size
        controller.adjust(id, DistortionSettings(drive = 0.5f))
        controller.adjust(id, DistortionSettings(drive = 0.5f))
        controller.adjust(id, DistortionSettings(drive = 0.75f))
        assertEquals(listOf("setEffectParam(1,1,0.5)", "setEffectParam(1,1,0.75)"), callsSince(mark), "one value per step that changes something")

        controller.settled()
        controller.adjust(id, DistortionSettings(drive = 0.25f))
        controller.settled()

        session.undo()
        assertEquals(0.75f, drive(), "the run before the release is one step")
        session.undo()
        assertEquals(DistortionSettings().drive, drive())
    }

    @Test
    fun chooseIsAStepOfItsOwnEachTime() = test {
        val id = added(EffectType.Distortion)
        controller.choose(id, DistortionSettings(character = DistortionCharacter.Tape))
        controller.choose(id, DistortionSettings(character = DistortionCharacter.Clip))
        controller.choose(id, DistortionSettings(character = DistortionCharacter.Clip))

        session.undo()
        assertEquals(DistortionSettings(character = DistortionCharacter.Tape), chain().single().settings)
        session.undo()
        assertEquals(DistortionSettings(), chain().single().settings)
        session.undo()
        assertEquals(emptyList(), chain(), "choosing what is already chosen made no step")
    }

    @Test
    fun aRunOfKeyOrWheelStepsIsOneUndoStepClosedHalfASecondAfterTheLast() = test {
        val id = added(EffectType.Distortion)
        controller.adjust(id, DistortionSettings(drive = 0.4f))
        controller.stepSettled()
        advanceTimeBy(300)
        controller.adjust(id, DistortionSettings(drive = 0.45f))
        controller.stepSettled()
        advanceTimeBy(499)
        runCurrent()
        controller.adjust(id, DistortionSettings(drive = 0.5f))
        controller.stepSettled()
        advanceTimeBy(500)
        runCurrent()

        controller.adjust(id, DistortionSettings(drive = 0.55f))
        controller.stepSettled()
        advanceTimeBy(500)
        runCurrent()

        session.undo()
        assertEquals(0.5f, drive(), "the second run is its own step")
        session.undo()
        assertEquals(DistortionSettings().drive, drive(), "the three steps less than half a second apart were one")
    }

    @Test
    fun aReleaseEndsARunOfStepsAtOnce() = test {
        val id = added(EffectType.Distortion)
        controller.adjust(id, DistortionSettings(drive = 0.4f))
        controller.stepSettled()
        controller.settled()
        controller.adjust(id, DistortionSettings(drive = 0.6f))
        advanceTimeBy(500)
        runCurrent()
        controller.adjust(id, DistortionSettings(drive = 0.7f))
        controller.settled()

        session.undo()
        assertEquals(0.4f, drive(), "the timer of the run that a release ended does not cut the drag after it in two")
    }

    // --- History -------------------------------------------------------------------------------------------------------

    @Test
    fun undoAndRedoWalkTheProjectsOneHistory() = test {
        controller.add(EffectType.Distortion)
        assertTrue(rack().canUndo)
        assertFalse(rack().canRedo)

        controller.undo()
        assertEquals(emptyList(), chain())
        assertFalse(rack().canUndo)
        assertTrue(rack().canRedo)

        controller.redo()
        assertEquals(EffectType.Distortion, chain().single().type)
        assertTrue(card(0).open, "a card that returns is as it was left")
    }

    @Test
    fun undoAndRedoAreRefusedWhileATakeRuns() = test {
        controller.add(EffectType.Distortion)
        controller.add(EffectType.Delay)
        controller.undo()
        assertTrue(rack().canUndo)
        assertTrue(rack().canRedo)

        bed.startTake(this)
        assertTrue(session.state.value.recording.takeRunning)
        assertFalse(rack().canUndo)
        assertFalse(rack().canRedo)
        controller.undo()
        assertEquals(1, chain().size)
        controller.redo()
        assertEquals(1, chain().size)
        bed.close()
    }

    // --- Readings and the held card (T097) ---------------------------------------------------------------------------

    @Test
    fun anOpenCompressorThatSoundsReadsTheSlotItsCardTook() = test {
        val compressor = added(EffectType.Compressor)
        assertEquals(EffectUi.NO_WATCH, card(0).watchSlot, "no slot until its card takes one")

        val mark = engine.calls.size
        controller.watch(compressor)
        assertEquals(0, card(0).watchSlot)
        assertEquals(listOf("watchEffect(0,1)"), callsSince(mark))

        controller.toggleCard(compressor)
        assertEquals(EffectUi.NO_WATCH, card(0).watchSlot, "a collapsed card reads nothing")
        controller.toggleCard(compressor)
        controller.setOn(compressor, false)
        assertEquals(EffectUi.NO_WATCH, card(0).watchSlot, "nor does one that does not sound")
        controller.setOn(compressor, true)
        assertEquals(0, card(0).watchSlot)

        controller.unwatch(compressor)
        assertEquals(EffectUi.NO_WATCH, card(0).watchSlot)
        assertEquals("watchEffect(0,0)", engine.calls.last(), "the engine's slot is emptied")
    }

    /**
     * The owner's session of 2026-11-24 (spec FR-073 to FR-076; T178): the equaliser's spectrum and the lit part of the
     * distortion's curve read the engine as the compressor's meter does, so an open card of any of the three that sounds
     * carries the slot it took, and gives it up as a compressor's does.
     */
    @Test
    fun anOpenEqualiserOrDistortionThatSoundsReadsTheSlotItsCardTook() = test {
        for (type in listOf(EffectType.ParametricEq, EffectType.Distortion)) {
            val id = added(type)
            val place = chain().lastIndex
            assertEquals(EffectUi.NO_WATCH, card(place).watchSlot, "$type: no slot until its card takes one")

            controller.watch(id)
            assertEquals(place, card(place).watchSlot, "$type")

            controller.toggleCard(id)
            assertEquals(EffectUi.NO_WATCH, card(place).watchSlot, "$type: a collapsed card reads nothing")
            controller.toggleCard(id)
            controller.setOn(id, false)
            assertEquals(EffectUi.NO_WATCH, card(place).watchSlot, "$type: nor does one that does not sound")
            controller.setOn(id, true)
            controller.setRackOn(false)
            assertEquals(EffectUi.NO_WATCH, card(place).watchSlot, "$type: nor one in a rack that is off")
            controller.setRackOn(true)
            assertEquals(place, card(place).watchSlot, "$type")
        }
    }

    /** The reverb's and the delay's pictures are of time: they show nothing of the sound that plays (spec FR-075). */
    @Test
    fun aReverbsOrADelaysCardHasNoSlot() = test {
        for (type in listOf(EffectType.Reverb, EffectType.Delay)) {
            val id = added(type)
            controller.watch(id)
            assertEquals(EffectUi.NO_WATCH, card(chain().lastIndex).watchSlot, "$type")
            controller.unwatch(id)
        }
    }

    @Test
    fun theEffectsWhoseCardsShowThePlayingSoundAreTheCompressorTheEqualiserAndTheDistortion() {
        assertEquals(
            setOf(EffectType.Compressor, EffectType.ParametricEq, EffectType.Distortion),
            EffectType.entries.filter { it.showsPlayingSound }.toSet(),
        )
    }

    @Test
    fun twoHoldersOfOneEffectShareItsSlotUntilTheLastLetsGo() = test {
        val compressor = added(EffectType.Compressor)
        controller.watch(compressor)
        controller.watch(compressor)
        val mark = engine.calls.size

        controller.unwatch(compressor)
        assertEquals(0, card(0).watchSlot)
        assertEquals(emptyList(), callsSince(mark))

        controller.unwatch(compressor)
        assertEquals(EffectUi.NO_WATCH, card(0).watchSlot)
        assertEquals(listOf("watchEffect(0,0)"), callsSince(mark))

        controller.unwatch(compressor)
        assertEquals(listOf("watchEffect(0,0)"), callsSince(mark), "letting go of nothing does nothing")
    }

    @Test
    fun aNinthWatchedEffectGetsNoSlot() = test {
        val eight = List(EffectRack.MAX) { added(EffectType.Compressor) }
        eight.forEach(controller::watch)
        assertEquals((0 until EffectRack.MAX).toList(), rack().effects.map { it.watchSlot })

        val other = RackController(session, store, bed.scope, bass)
        other.add(EffectType.Compressor)
        val ninth = chain(bass).single().id
        other.watch(ninth)
        assertEquals(EffectUi.NO_WATCH, assertNotNull(other.current).effects.single().watchSlot)
        other.unwatch(ninth)
        assertEquals((0 until EffectRack.MAX).toList(), rack().effects.map { it.watchSlot }, "the eight keep theirs")
    }

    @Test
    fun aHostThatLeavesGivesBackTheSlotsItStillHeld() = test {
        val compressor = added(EffectType.Compressor)
        controller.watch(compressor)
        controller.hidden()
        assertEquals("watchEffect(0,0)", engine.calls.last())
        assertEquals(EffectUi.NO_WATCH, card(0).watchSlot)

        val mark = engine.calls.size
        controller.unwatch(compressor)
        assertEquals(emptyList(), callsSince(mark), "the card's own release, arriving late, finds nothing to give back")
    }

    @Test
    fun aHeldControlMarksTheCardItChangesUntilItIsLetGo() = test {
        val distortion = added(EffectType.Distortion)
        controller.add(EffectType.Delay)

        controller.held(true)
        assertEquals(listOf(false, false), rack().effects.map { it.held }, "whose control it is shows with its first step")
        controller.adjust(distortion, DistortionSettings(drive = 0.5f))
        assertEquals(listOf(true, false), rack().effects.map { it.held })

        controller.settled()
        controller.held(false)
        assertEquals(listOf(false, false), rack().effects.map { it.held })

        controller.adjust(distortion, DistortionSettings(drive = 0.6f))
        assertEquals(listOf(false, false), rack().effects.map { it.held }, "a key or wheel step holds nothing")
    }

    @Test
    fun twoControlsHeldTogetherKeepTheirCardsMarkedUntilBothAreLetGo() = test {
        val distortion = added(EffectType.Distortion)
        val reverb = added(EffectType.Reverb)
        controller.held(true)
        controller.held(true)
        controller.adjust(distortion, DistortionSettings(drive = 0.5f))
        controller.adjust(reverb, ReverbSettings(mix = 0.5f))
        assertEquals(listOf(true, true), rack().effects.map { it.held })

        controller.held(false)
        assertEquals(listOf(true, true), rack().effects.map { it.held })
        controller.held(false)
        assertEquals(listOf(false, false), rack().effects.map { it.held })
    }

    @Test
    fun aPressEndsARunOfStepsSoTheDragIsAStepOfItsOwn() = test {
        val id = added(EffectType.Distortion)
        controller.adjust(id, DistortionSettings(drive = 0.4f))
        controller.stepSettled()
        controller.held(true)
        controller.adjust(id, DistortionSettings(drive = 0.6f))
        advanceTimeBy(500)
        runCurrent()
        controller.adjust(id, DistortionSettings(drive = 0.7f))
        controller.settled()
        controller.held(false)

        session.undo()
        assertEquals(0.4f, drive(), "the drag, whole")
        session.undo()
        assertEquals(DistortionSettings().drive, drive(), "the steps before the press")
    }

    @Test
    fun aStepWhileAControlIsHeldLeavesTheHeldControlsStepOpen() = test {
        val id = added(EffectType.Distortion)
        controller.held(true)
        controller.adjust(id, DistortionSettings(drive = 0.5f))
        controller.stepSettled()
        advanceTimeBy(500)
        runCurrent()
        controller.adjust(id, DistortionSettings(drive = 0.6f))
        controller.settled()
        controller.held(false)

        session.undo()
        assertEquals(DistortionSettings().drive, drive(), "one step from press to release")
    }

    // --- Remove, move, the rack's switch, reset (T114) ----------------------------------------------------------------

    @Test
    fun removeTakesTheEffectOutAtOnceAndItsMessageUndoes() = test {
        val seen = messages()
        val distortion = added(EffectType.Distortion)
        controller.add(EffectType.Delay)
        val mark = engine.calls.size

        controller.remove(distortion)
        runCurrent()
        assertEquals(listOf<EffectType?>(EffectType.Delay), types())
        assertEquals(listOf("setRack(0,[2])", "destroyEffect(1)"), callsSince(mark))
        val message = assertIs<RackMessage.Removed>(seen.single())
        assertEquals("Distortion", message.name)

        message.undo()
        runCurrent()
        assertEquals(listOf<EffectType?>(EffectType.Distortion, EffectType.Delay), types())
        assertTrue(card(0).open, "the card returns as it was")
        assertEquals(1, seen.size, "what the action brings back is on show: no second message")
    }

    /** Whether [message]'s moment has passed: its `passed` has returned. Read after the next `runCurrent`. */
    private fun TestScope.passing(message: RackMessage.Removed): () -> Boolean {
        var passed = false
        backgroundScope.launch {
            message.passed()
            passed = true
        }
        runCurrent()
        return { passed }
    }

    /**
     * Spec FR-012 (the review's 6-1): the message's Undo is the removal's and no other step's. A knob turned while the
     * message stands makes the turn the latest step: the message is withdrawn, and its action, used late, undoes nothing.
     */
    @Test
    fun theRemovalsMessagePassesWithTheNextEditAndItsUndoThenDoesNothing() = test {
        val seen = messages()
        val distortion = added(EffectType.Distortion)
        val delay = added(EffectType.Delay)
        controller.remove(distortion)
        runCurrent()
        val message = assertIs<RackMessage.Removed>(seen.single())
        val passed = passing(message)
        assertFalse(passed(), "the removal is the latest step")

        // What is stored with the project without being a step leaves the removal the latest step.
        session.setMetronome(!session.state.value.metronomeOn)
        runCurrent()
        assertFalse(passed(), "the metronome toggle is no step")

        val turned = DelaySettings(feedback = 0.7f)
        controller.adjust(delay, turned)
        controller.settled()
        runCurrent()
        assertTrue(passed(), "the knob's turn is the latest step now")

        message.undo()
        runCurrent()
        assertEquals(listOf<EffectType?>(EffectType.Delay), types(), "the late action brought the effect back")
        assertEquals(turned, chain().single().settings, "the late action undid the knob's turn")
        assertEquals(1, seen.size)
    }

    @Test
    fun theRemovalsMessagePassesWithAnUndoAndWithARedo() = test {
        val seen = messages()
        val distortion = added(EffectType.Distortion)
        controller.add(EffectType.Delay)
        controller.remove(distortion)
        runCurrent()
        val message = assertIs<RackMessage.Removed>(seen.single())
        val passed = passing(message)

        // The section's own Undo takes the removal back: the message has nothing left to offer.
        controller.undo()
        runCurrent()
        assertTrue(passed(), "an undo")
        assertEquals(listOf<EffectType?>(EffectType.Distortion, EffectType.Delay), types())
        message.undo()
        runCurrent()
        assertEquals(listOf<EffectType?>(EffectType.Distortion, EffectType.Delay), types(), "the late action undid the step before the removal")

        // Redone, the removal is the latest step again, and the message that has passed stays passed.
        controller.redo()
        runCurrent()
        assertEquals(listOf<EffectType?>(EffectType.Delay), types())
        message.undo()
        runCurrent()
        assertEquals(listOf<EffectType?>(EffectType.Delay), types(), "a message that had passed acted again")
    }

    @Test
    fun theRemovalsMessagePassesWithAStepMadeElsewhere() = test {
        val seen = messages()
        val distortion = added(EffectType.Distortion)
        controller.remove(distortion)
        runCurrent()
        val message = assertIs<RackMessage.Removed>(seen.single())
        val passed = passing(message)

        // The Timeline's fader, another rack: any step of the project's one history.
        session.edit(SetGain(bass.id, GainDb(-6f)))
        runCurrent()
        assertTrue(passed(), "a step of another screen")
        message.undo()
        runCurrent()
        assertEquals(GainDb(-6f), session.state.value.project?.tracks?.get(1)?.gainDb, "the late action undid the other screen's step")
        assertEquals(emptyList(), types())
    }

    @Test
    fun removingAnEffectTheRackDoesNotHoldSaysNothing() = test {
        val seen = messages()
        controller.add(EffectType.Delay)
        controller.remove(EffectId("gone"))
        runCurrent()
        assertEquals(1, chain().size)
        assertEquals(emptyList(), seen)
    }

    @Test
    fun moveSwapsTheEffectWithItsNeighbourAndStopsAtTheEnds() = test {
        controller.add(EffectType.Distortion)
        val delay = added(EffectType.Delay)
        val mark = engine.calls.size

        controller.move(delay, MoveDirection.Up)
        assertEquals(listOf<EffectType?>(EffectType.Delay, EffectType.Distortion), types())
        assertEquals(listOf("setRack(0,[2,1])"), callsSince(mark))
        assertEquals(listOf(delay, chain()[1].id), rack().effects.map { it.id })
        assertEquals(listOf(true, false), rack().effects.map { it.isFirst })

        controller.move(delay, MoveDirection.Up)
        assertEquals(listOf("setRack(0,[2,1])"), callsSince(mark), "the first card moves no further up")

        session.undo()
        assertEquals(listOf<EffectType?>(EffectType.Distortion, EffectType.Delay), types())
        session.undo()
        assertEquals(listOf<EffectType?>(EffectType.Distortion), types(), "the refused move left no step")
    }

    @Test
    fun theRacksSwitchTurnsTheWholeRackOffAndLeavesEachEffectsOwn() = test {
        controller.add(EffectType.Reverb)
        val delay = added(EffectType.Delay)
        controller.setOn(delay, false)
        val mark = engine.calls.size

        controller.setRackOn(false)
        assertFalse(rack().on)
        assertEquals(listOf(true, false), rack().effects.map { it.on })
        assertEquals(listOf(false, false), rack().effects.map { it.sounds })
        assertEquals(listOf("setRackOn(0,false)"), callsSince(mark))

        controller.setRackOn(false)
        assertEquals(listOf("setRackOn(0,false)"), callsSince(mark), "the switch already there is no edit")

        controller.setRackOn(true)
        assertTrue(rack().on)
        assertEquals(listOf(true, false), rack().effects.map { it.sounds }, "exactly the effects that were on")
    }

    @Test
    fun resetReturnsEverySettingToItsDefaultInOneStepAndKeepsTheSwitch() = test {
        val id = added(EffectType.Compressor)
        val squeezed = CompressorSettings(thresholdDb = -30f, ratio = 8f, makeupDb = 6f)
        controller.adjust(id, squeezed)
        controller.settled()
        controller.setOn(id, false)

        controller.reset(id)
        assertEquals(CompressorSettings(), chain().single().settings)
        assertFalse(chain().single().on)
        assertEquals("Default", card(0).caption)

        controller.reset(id)
        session.undo()
        assertEquals(squeezed, chain().single().settings, "resetting what is at its defaults made no step")
    }

    // --- Presets (T136) ------------------------------------------------------------------------------------------------

    @Test
    fun aPresetIsOneEditOfEverySettingThatKeepsTheSwitch() = test {
        val id = added(EffectType.Compressor)
        controller.setOn(id, false)
        val mark = engine.calls.size

        controller.preset(id, "Vocal Leveller")
        assertEquals(CompressorSettings(thresholdDb = -24f, ratio = 3f, attackMs = 5f, releaseMs = 120f, kneeDb = 8f, makeupDb = 5f), chain().single().settings)
        assertFalse(chain().single().on)
        assertEquals(listOf("setEffectParams(1,n=6)"), callsSince(mark))

        session.undo()
        assertEquals(CompressorSettings(), chain().single().settings)
        assertFalse(chain().single().on, "one step: the switch's own step is still there")
    }

    @Test
    fun theCaptionReadsThePresetCustomAfterAnAdjustmentAndThePresetAgainAfterUndoingIt() = test {
        val id = added(EffectType.Reverb)
        controller.preset(id, "Plate")
        assertEquals("Plate", card(0).caption)
        assertEquals("Plate", card(0).preset)

        controller.adjust(id, (chain().single().settings as ReverbSettings).copy(mix = 0.5f))
        controller.settled()
        assertEquals("Custom", card(0).caption)
        assertNull(card(0).preset)

        controller.undo()
        assertEquals("Plate", card(0).caption)
        assertEquals("Plate", card(0).preset)
    }

    @Test
    fun thePresetDefaultIsResetToDefault() = test {
        val byPreset = added(EffectType.Delay)
        val byReset = added(EffectType.Delay)
        controller.preset(byPreset, "Ping-Pong")
        controller.preset(byReset, "Ping-Pong")

        controller.preset(byPreset, "Default")
        controller.reset(byReset)
        assertEquals(chain()[1].settings, chain()[0].settings)
        assertEquals(DelaySettings(), chain()[0].settings)
        assertEquals(listOf("Default", "Default"), rack().effects.map { it.caption })
    }

    @Test
    fun aPresetTheTypeDoesNotHaveChangesNothing() = test {
        val id = added(EffectType.Delay)
        controller.preset(id, "Large Hall")
        assertEquals("Default", card(0).caption)
        session.undo()
        assertEquals(emptyList(), chain())
    }

    // --- The sixteen callbacks -----------------------------------------------------------------------------------------

    @Test
    fun theCallbacksAreTheIntents() = test {
        val seen = messages()
        val callbacks = controller.callbacks
        callbacks.onAdd(EffectType.Distortion)
        callbacks.onAdd(EffectType.ParametricEq)
        val (distortion, equaliser) = chain().map { it.id }

        callbacks.onMove(equaliser, MoveDirection.Up)
        assertEquals(listOf(equaliser, distortion), chain().map { it.id })
        callbacks.onEffectOn(distortion, false)
        assertFalse(chain()[1].on)
        callbacks.onRackOn(false)
        assertFalse(rack().on)

        callbacks.onHeld(true)
        callbacks.onAdjust(distortion, DistortionSettings(drive = 0.5f))
        assertTrue(card(1).held)
        callbacks.onSettled()
        callbacks.onHeld(false)
        callbacks.onAdjust(distortion, DistortionSettings(drive = 0.6f))
        callbacks.onStepSettled()
        advanceTimeBy(500)
        runCurrent()
        callbacks.onChoose(distortion, DistortionSettings(character = DistortionCharacter.Clip, drive = 0.6f))
        assertEquals(DistortionSettings(character = DistortionCharacter.Clip, drive = 0.6f), chain()[1].settings)
        callbacks.onUndo()
        callbacks.onUndo()
        assertEquals(0.5f, drive(index = 1), "the step and the drag were two steps")
        callbacks.onRedo()
        assertEquals(0.6f, drive(index = 1))

        callbacks.onPreset(distortion, "Crunch")
        assertEquals("Crunch", card(1).caption)
        callbacks.onReset(distortion)
        assertEquals("Default", card(1).caption)

        callbacks.onToggleCard(distortion)
        assertFalse(card(1).open)
        callbacks.onSelectBand(equaliser, 3)
        assertEquals(3, card(0).selectedBand)

        callbacks.onRemove(equaliser)
        runCurrent()
        assertEquals(listOf(distortion), chain().map { it.id })
        assertIs<RackMessage.Removed>(seen.single())
    }

    // --- A step that is not on show, and the overload notice (T117, T124) ----------------------------------------------

    @Test
    fun undoingAndRedoingAStepOfAnotherRackNamesIt() = test {
        val seen = messages()
        session.edit(AddEffect(bass, EffectType.Distortion))
        session.edit(SetEffectSettings(bass, chain(bass).single().id, DistortionSettings(drive = 0.8f)))
        val drive = ProjectChange.EffectSettingChanged(bass, EffectType.Distortion, "drive")

        controller.undo()
        runCurrent()
        assertEquals(listOf<RackMessage>(RackMessage.Undone(drive)), seen)
        assertEquals("Undone: Drive, Bass", EffectsCopy.message(seen.last(), session.state.value.project))

        controller.redo()
        runCurrent()
        assertEquals(listOf(RackMessage.Undone(drive), RackMessage.Redone(drive)), seen)
    }

    @Test
    fun aStepOfTheTimelineUndoneFromTheRackIsNamed() = test {
        val seen = messages()
        val drumsTrack = bed.project.tracks[0].id
        session.edit(SetGain(drumsTrack, GainDb(-6f)))
        session.closeEditGroup()
        session.edit(DeleteTrack(bed.project.tracks[3].id))

        controller.undo()
        controller.undo()
        runCurrent()
        assertEquals(
            listOf<RackMessage>(RackMessage.Undone(ProjectChange.TracksChanged), RackMessage.Undone(ProjectChange.TrackChanged(drumsTrack, TrackField.Gain))),
            seen,
        )
    }

    @Test
    fun aStepOfTheRackOnShowIsNotNamed() = test {
        val seen = messages()
        val id = added(EffectType.Distortion)
        controller.choose(id, DistortionSettings(character = DistortionCharacter.Tape))
        controller.setRackOn(false)
        repeat(3) { controller.undo() }
        repeat(3) { controller.redo() }
        runCurrent()
        assertEquals(emptyList(), seen)
        assertFalse(rack().on)
    }

    @Test
    fun withNothingToUndoOrRedoNothingIsSaid() = test {
        val seen = messages()
        controller.undo()
        controller.redo()
        runCurrent()
        assertEquals(emptyList(), seen)
    }

    /** Three under-runs between two readings of the engine's health while an effect sounds: the session's flag goes up. */
    private fun overload() {
        fun health(underRuns: Int) = AudioHealth(callbacks = 1, lastMicros = 0, maxMicros = 0, overBudget = 0, xruns = underRuns, realtime = true)
        session.audioHealthRead(health(0))
        session.audioHealthRead(health(3))
    }

    @Test
    fun theOverloadNoticeIsHandedOverOnceWhenTheFlagRisesAndShownOnce() = test {
        val seen = messages()
        controller.add(EffectType.Reverb)
        runCurrent()
        assertEquals(emptyList(), seen)

        overload()
        runCurrent()
        assertTrue(session.state.value.effectsOverloaded)
        assertEquals(listOf<RackMessage>(RackMessage.Overloaded), seen)

        controller.add(EffectType.Delay)
        runCurrent()
        assertEquals(1, seen.size, "while the flag stays up the notice is not handed over again")

        controller.overloadNoticeShown()
        runCurrent()
        assertFalse(session.state.value.effectsOverloaded)
        assertEquals(1L, session.overloadNotices)
        assertEquals(1, seen.size)
    }

    @Test
    fun aHostThatArrivesWhileTheFlagIsUpIsHandedTheNotice() = test {
        controller.add(EffectType.Reverb)
        overload()
        assertEquals(RackMessage.Overloaded, controller.messages.first())
    }

    @Test
    fun aMessageNobodyShowedIsDroppedWhenTheHostLeaves() = test {
        val id = added(EffectType.Distortion)
        controller.remove(id)
        controller.hidden()

        val seen = messages()
        assertEquals(emptyList(), seen)
    }

    // --- The screen's scroll offset (spec FR-007) ----------------------------------------------------------------------

    @Test
    fun theScrollOffsetIsKeptForEachRackInTheStore() = test {
        assertEquals(0, controller.scroll)
        controller.scrolled(320)
        assertEquals(320, controller.scroll)
        assertEquals(320, store.state(bed.project.id, drums).scroll)

        controller.point(bass)
        assertEquals(0, controller.scroll)
        controller.point(drums)
        assertEquals(320, controller.scroll)
        assertEquals(320, RackController(session, store, bed.scope, drums).scroll, "another host of the rack starts from it")
    }

    // --- Another target ------------------------------------------------------------------------------------------------

    @Test
    fun pointedAtAnotherTrackTheControllerShowsAndEditsThatRack() = test {
        controller.add(EffectType.Distortion)
        controller.point(bass)
        assertEquals(bass, controller.target)
        assertEquals(bass, rack().target)
        assertEquals("Bass", rack().owner)
        assertEquals(emptyList(), rack().effects)

        controller.add(EffectType.Reverb)
        assertEquals(listOf(EffectType.Reverb), chain(bass).map { it.type })
        assertEquals(listOf(EffectType.Distortion), chain(drums).map { it.type })
    }

    // --- The settings a hand's adjustment names (feature 015; contracts/document-and-session.md §5 rule 7; FR-041) ------

    /** The automated mix with curves on the second band's frequency and width as well, and a controller on the drums' rack. */
    private class Automated(dispatcher: TestDispatcher) {
        val frequency = AutomationTarget.EffectKnob(AutomationProjects.drumsRack, AutomationProjects.equaliser, SettingKey.of(EqSettings.frequency(BAND)))
        val width = AutomationTarget.EffectKnob(AutomationProjects.drumsRack, AutomationProjects.equaliser, SettingKey.of(EqSettings.width(BAND)))
        val bed = RackTestSession(
            dispatcher,
            with(AutomationProjects) { automated().with(frequency, 0.0 to 0.25f, 4.0 to 0.5f).with(width, 0.0 to 0.25f, 4.0 to 0.5f) },
        )
        val controller = RackController(bed.session, RackViewStore(), bed.scope, AutomationProjects.drumsRack)

        fun project(): Project = assertNotNull(bed.session.state.value.project)

        fun settings(id: EffectId): EffectSettings = assertNotNull(project().effect(AutomationProjects.drumsRack, id)).settings

        /** Whether [target] has its curve and follows it. */
        fun follows(target: AutomationTarget): Boolean = assertNotNull(project().automation(target), "$target lost its curve").on
    }

    private fun automated(block: suspend TestScope.(Automated) -> Unit) = runTest(dispatcher) {
        val mix = Automated(dispatcher)
        mix.bed.open(this)
        try {
            block(mix)
        } finally {
            mix.bed.close()
        }
    }

    @Test
    fun aKnobsAdjustmentNamesItsOwnSettingAndNoOther() = automated { mix ->
        val distortion = AutomationProjects.distortion
        assertTrue(mix.follows(AutomationProjects.drive), "the fixture's drive follows its curve")

        // Tone has no curve: turning it takes nothing from the drive's.
        mix.controller.adjust(distortion, DistortionSettings.Tone.withValue(mix.settings(distortion), 4_000f))
        mix.controller.settled()
        assertEquals(4_000f, (mix.settings(distortion) as DistortionSettings).toneHz)
        assertTrue(mix.follows(AutomationProjects.drive), "a turn of Tone took Drive from its curve")

        // The drive's own knob hands it over, value and switch in one step.
        mix.controller.adjust(distortion, DistortionSettings.Drive.withValue(mix.settings(distortion), 0.6f))
        mix.controller.settled()
        assertFalse(mix.follows(AutomationProjects.drive), "the drive's knob did not take the setting from its curve")
        assertEquals(0.6f, (mix.settings(distortion) as DistortionSettings).drive)
        mix.bed.session.undo()
        assertTrue(mix.follows(AutomationProjects.drive), "Undo did not give the drive back to its curve")
        assertEquals(DistortionSettings().drive, (mix.settings(distortion) as DistortionSettings).drive, "Undo left the knob's value")
    }

    @Test
    fun aPlotsHandleNamesThoseOfItsBandsFrequencyAndGainThatItsDragChanged() = automated { mix ->
        val equaliser = AutomationProjects.equaliser
        val gain = AutomationProjects.bandGain
        assertTrue(mix.follows(gain) && mix.follows(mix.frequency) && mix.follows(mix.width), "the fixture's three curves are on")

        // To the side: the frequency alone. The gain keeps its curve (FR-041).
        mix.controller.adjust(equaliser, EqSettings.frequency(BAND).withValue(mix.settings(equaliser), 900f))
        mix.controller.settled()
        assertFalse(mix.follows(mix.frequency), "a drag to the side did not take the frequency from its curve")
        assertTrue(mix.follows(gain), "a drag to the side took the gain from its curve")
        assertTrue(mix.follows(mix.width), "a drag of the handle took the width from its curve")

        // Upward: the gain.
        mix.controller.adjust(equaliser, EqSettings.gain(BAND).withValue(mix.settings(equaliser), 6f))
        mix.controller.settled()
        assertFalse(mix.follows(gain), "a drag upward did not take the gain from its curve")
        assertTrue(mix.follows(mix.width), "a drag of the handle took the width from its curve")
    }

    @Test
    fun aDragOfAHandleAcrossNamesBothAndTheWheelTheWidth() = automated { mix ->
        val equaliser = AutomationProjects.equaliser
        val both = EqSettings.gain(BAND).withValue(EqSettings.frequency(BAND).withValue(mix.settings(equaliser), 900f), 6f)
        mix.controller.adjust(equaliser, both)
        mix.controller.settled()
        assertFalse(mix.follows(mix.frequency) || mix.follows(AutomationProjects.bandGain), "a drag across left one of the two with its curve")
        assertTrue(mix.follows(mix.width), "a drag of the handle took the width from its curve")

        mix.controller.adjust(equaliser, EqSettings.width(BAND).withValue(mix.settings(equaliser), 2f))
        mix.controller.stepSettled()
        assertFalse(mix.follows(mix.width), "the wheel did not take the width from its curve")
    }

    @Test
    fun anAdjustmentToWhatTheEffectHoldsNamesNothingAndIsNoStep() = automated { mix ->
        val distortion = AutomationProjects.distortion
        mix.controller.adjust(distortion, mix.settings(distortion))
        mix.controller.settled()
        assertTrue(mix.follows(AutomationProjects.drive), "an adjustment that changed nothing switched a curve off")
        assertFalse(mix.bed.session.state.value.canUndo, "an adjustment that changed nothing is a step")
    }

    // --- What a card shows of a setting that follows a curve (feature 015; contracts/automation-ui.md §10; FR-040) ------

    @Test
    fun aCardShowsTheCurvesValueAtTheStoppedPlayheadBesideItsStoredSettings() = automated { mix ->
        val distortion = AutomationProjects.distortion
        fun card(): EffectUi = assertNotNull(mix.controller.current).effects.first { it.id == distortion }
        fun drive(): Float = DistortionSettings.Drive.valueIn(card().shown)
        val stored = mix.settings(distortion)

        // At the start the drive's curve stands at a fifth of its travel. What is stored stays the ground of every edit.
        assertSame(stored, card().settings)
        assertNear(DistortionSettings.Drive.valueOf(0.2f), drive(), "the drive on show at the start")
        assertEquals(
            DistortionSettings.Tone.valueIn(stored),
            DistortionSettings.Tone.valueIn(card().shown),
            "a setting without a curve shows another value than its stored one",
        )

        // The stopped playhead moved: the curve's value there, between its points and past the last.
        mix.bed.session.seek(Beats(2.0))
        runCurrent()
        assertNear(DistortionSettings.Drive.valueOf(0.5f), drive(), "the drive on show halfway up its rise")
        mix.bed.session.seek(Beats(12.0))
        runCurrent()
        assertNear(DistortionSettings.Drive.valueOf(0.8f), drive(), "the drive on show past its last point")
        assertSame(stored, card().settings, "a move of the playhead changed what is stored")
    }

    /**
     * While the project plays a knob draws each frame's value from the session's telemetry; what is composed, the
     * value a screen reader is given when it asks for it and the one a key steps from (spec FR-040), is the rack mapped
     * again where the listener is, ten times a second, as the mixer window's strips are. Nothing else tells the rack's
     * state so while the project plays: without its own beat a card said the value of the moment Play was pressed
     * (found on the walk of quickstart §8, where the Mix knob read "25 %" for a screen reader while it showed 78 %).
     */
    @Test
    fun aCardsValuesOnShowFollowTheListenerWhileTheProjectPlays() = automated { mix ->
        val distortion = AutomationProjects.distortion
        var latest: RackUi? = null
        val watching = backgroundScope.launch { mix.controller.ui.collect { latest = it } }
        fun drive(): Float = DistortionSettings.Drive.valueIn(assertNotNull(latest, "the rack's state was never given").effects.first { it.id == distortion }.shown)
        fun listenerAt(beats: Double) {
            mix.bed.engine.nextTransport.audiblePositionSeconds = beats * 60.0 / mix.project().tempo.bpm
        }
        runCurrent()
        assertNear(DistortionSettings.Drive.valueOf(0.2f), drive(), "stopped at the start")

        mix.bed.session.play()
        runCurrent()
        assertTrue(mix.bed.session.state.value.isPlaying)
        listenerAt(2.0)
        advanceTimeBy(RackController.POLL_MILLIS)
        runCurrent()
        assertNear(DistortionSettings.Drive.valueOf(0.5f), drive(), "a tenth of a second on, halfway up the rise")
        listenerAt(3.0)
        advanceTimeBy(RackController.POLL_MILLIS)
        runCurrent()
        assertNear(DistortionSettings.Drive.valueOf(0.65f), drive(), "and a tenth of a second later, three quarters up")

        mix.bed.session.pause()
        runCurrent()
        val reads = mix.bed.engine.readTransportCount
        advanceTimeBy(10 * RackController.POLL_MILLIS)
        runCurrent()
        assertEquals(reads, mix.bed.engine.readTransportCount, "nothing asks the engine for the place once the project has stopped")
        watching.cancel()
    }

    @Test
    fun aCardWhoseSettingsFollowNoCurveShowsItsStoredSettingsThemselves() = automated { mix ->
        val distortion = AutomationProjects.distortion
        fun card(): EffectUi = assertNotNull(mix.controller.current).effects.first { it.id == distortion }
        assertNotEquals(card().settings, card().shown, "the fixture's drive follows its curve")

        // Switched off, the curve is kept and says nothing: the card shows what is stored, the same object.
        mix.bed.session.edit(SetAutomationOn(AutomationProjects.drive, on = false, at = Beats(2.0)))
        runCurrent()
        assertFalse(mix.follows(AutomationProjects.drive))
        assertSame(card().settings, card().shown)
        assertNear(DistortionSettings.Drive.valueOf(0.5f), DistortionSettings.Drive.valueIn(card().settings), "the drive the switch left stored")

        // The bass's delay has no curve at all.
        mix.controller.point(AutomationProjects.bassRack)
        val delay = assertNotNull(mix.controller.current).effects.single()
        assertSame(delay.settings, delay.shown)
    }

    @Test
    fun aTurnOfAnotherKnobLeavesAFollowingSettingOnShowAtItsCurvesValue() = automated { mix ->
        val distortion = AutomationProjects.distortion
        fun card(): EffectUi = assertNotNull(mix.controller.current).effects.first { it.id == distortion }
        // A hand that changes Tone names Tone alone: the drive on show is still its curve's, not what is stored.
        mix.bed.session.seek(Beats(4.0))
        runCurrent()
        mix.controller.adjust(distortion, DistortionSettings.Tone.withValue(mix.settings(distortion), 4_000f))
        mix.controller.settled()
        assertEquals(4_000f, DistortionSettings.Tone.valueIn(card().shown), "the hand's value is not on show")
        assertNear(DistortionSettings.Drive.valueOf(0.8f), DistortionSettings.Drive.valueIn(card().shown), "the drive on show beside a turn of Tone")
        assertEquals(DistortionSettings().drive, DistortionSettings.Drive.valueIn(card().settings), "the drive's stored value changed with a turn of Tone")
    }

    private fun assertNear(expected: Float, actual: Float, what: String) {
        assertTrue(abs(expected - actual) <= NEAR, "$what: $actual is not $expected")
    }

    private companion object {
        /** The equaliser's band the fixture's gain curve is on, from 0. */
        const val BAND = 1

        /** How far a value read off a curve may stand from the one the test works out: the arithmetic's own rounding. */
        const val NEAR = 1e-4f
    }
}
