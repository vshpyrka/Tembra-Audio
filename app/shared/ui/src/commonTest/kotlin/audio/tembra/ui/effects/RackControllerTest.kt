package audio.tembra.ui.effects

import androidx.compose.ui.unit.dp
import audio.tembra.core.effects.CompressorSettings
import audio.tembra.core.effects.DistortionCharacter
import audio.tembra.core.effects.DistortionSettings
import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.effects.UnknownEffectSettings
import audio.tembra.core.project.SetRackOn
import audio.tembra.core.project.rack
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The rack's state holder over the session and the fakes (feature 013, contracts/effects-session.md "State holders";
 * spec FR-011 to FR-015, FR-017, FR-026, FR-062; T079): the mapping to [RackUi] and every intent as exactly the
 * session calls of the contract.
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

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        bed.open(this)
        block()
    }

    private fun rack(): RackUi = assertNotNull(controller.current, "the controller has a target")

    private fun card(index: Int): EffectUi = rack().effects[index]

    private fun chain(target: RackTarget = drums): List<Effect> = assertNotNull(session.state.value.project?.rack(target)).chain

    private fun drive(index: Int = 0): Float = (chain()[index].settings as DistortionSettings).drive

    private fun callsSince(mark: Int): List<String> = engine.calls.drop(mark)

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
        assertEquals("Drums", ui.targetName)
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
        assertEquals("Master", ui.targetName)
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

    // --- Another target ------------------------------------------------------------------------------------------------

    @Test
    fun pointedAtAnotherTrackTheControllerShowsAndEditsThatRack() = test {
        controller.add(EffectType.Distortion)
        controller.point(bass)
        assertEquals(bass, controller.target)
        assertEquals(bass, rack().target)
        assertEquals("Bass", rack().targetName)
        assertEquals(emptyList(), rack().effects)

        controller.add(EffectType.Reverb)
        assertEquals(listOf(EffectType.Reverb), chain(bass).map { it.type })
        assertEquals(listOf(EffectType.Distortion), chain(drums).map { it.type })
    }
}
