package audio.tembra.ui.effects

import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.ProjectId
import audio.tembra.core.project.TrackId
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The racks' view state for the open project (feature 013, spec FR-007, FR-017; contracts/effects-session.md "State
 * holders"; T079): a state per target with its scroll offset, cleared when another project opens, and the card
 * transitions of data-model.md §9 the store is updated with.
 */
class RackViewStoreTest {

    private val project = ProjectId("project-1")
    private val otherProject = ProjectId("project-2")
    private val guitar = RackTarget.Track(TrackId("track-1"))
    private val vocals = RackTarget.Track(TrackId("track-2"))
    private val distortion = EffectId("effect-1")
    private val equaliser = EffectId("effect-2")
    private val delay = EffectId("effect-3")

    private val store = RackViewStore()

    @Test
    fun aRackNeverShownHasEveryCardCollapsedNoBandAndNoScroll() {
        assertEquals(RackViewState(), store.state(project, guitar))
        assertEquals(persistentSetOf(), store.state(project, RackTarget.Master).openCards)
        assertEquals(persistentMapOf(), store.state(project, RackTarget.Master).selectedBands)
        assertEquals(0, store.state(project, RackTarget.Master).scroll)
    }

    @Test
    fun eachTargetKeepsItsOwnStateItsScrollOffsetIncluded() {
        store.state(project, guitar)
        store.update(guitar) { it.opened(distortion, singleOpen = false).copy(scroll = 320) }
        store.update(vocals) { it.withBand(equaliser, 2) }
        store.update(RackTarget.Master) { it.copy(scroll = 48) }

        assertEquals(persistentSetOf(distortion), store.state(project, guitar).openCards)
        assertEquals(320, store.state(project, guitar).scroll)
        assertEquals(persistentMapOf(equaliser to 2), store.state(project, vocals).selectedBands)
        assertEquals(0, store.state(project, vocals).scroll)
        assertEquals(48, store.state(project, RackTarget.Master).scroll)
        assertEquals(persistentSetOf(), store.state(project, RackTarget.Master).openCards)
    }

    @Test
    fun statesHoldsEveryChangedRackOfTheOpenProject() {
        store.state(project, guitar)
        assertEquals(persistentMapOf(), store.states.value)

        store.update(guitar) { it.copy(scroll = 12) }
        store.update(RackTarget.Master) { it.opened(delay, singleOpen = false) }

        assertEquals(setOf(guitar, RackTarget.Master), store.states.value.keys)
        assertEquals(store.state(project, guitar), store.states.value[guitar])
        assertEquals(store.state(project, RackTarget.Master), store.states.value[RackTarget.Master])
    }

    @Test
    fun anUpdateThatChangesNothingAddsNoEntry() {
        store.state(project, guitar)
        store.update(guitar) { it.copy(scroll = 12) }
        val before = store.states.value

        store.update(vocals) { it }
        store.update(vocals) { it.forgetting(distortion).keepingLatest() }
        store.update(guitar) { it.copy(scroll = 12) }

        assertEquals(setOf<RackTarget>(guitar), store.states.value.keys)
        assertEquals(before, store.states.value)
    }

    @Test
    fun askingAgainForTheOpenProjectKeepsItsStates() {
        store.state(project, guitar)
        store.update(guitar) { it.opened(distortion, singleOpen = false) }

        store.state(project, vocals)
        store.state(project, RackTarget.Master)

        assertEquals(project, store.projectId)
        assertEquals(persistentSetOf(distortion), store.state(project, guitar).openCards)
    }

    @Test
    fun anotherProjectOpeningClearsEveryState() {
        assertNull(store.projectId)
        store.state(project, guitar)
        store.update(guitar) { it.opened(distortion, singleOpen = false).withBand(equaliser, 1).copy(scroll = 200) }
        store.update(RackTarget.Master) { it.opened(delay, singleOpen = false) }

        assertEquals(RackViewState(), store.state(otherProject, RackTarget.Master))

        assertEquals(otherProject, store.projectId)
        assertEquals(persistentMapOf(), store.states.value)
        assertEquals(RackViewState(), store.state(otherProject, guitar))
        // Nothing is saved: the first project opened again starts collapsed (spec FR-007).
        assertEquals(RackViewState(), store.state(project, guitar))
    }

    @Test
    fun anAddedCardOpensBesideTheOpenOnes() {
        store.state(project, guitar)
        store.update(guitar) { it.opened(distortion, singleOpen = false) }

        store.update(guitar) { it.opened(equaliser, singleOpen = false) }

        assertEquals(persistentSetOf(distortion, equaliser), store.state(project, guitar).openCards)
    }

    @Test
    fun whereOneCardMayBeOpenOpeningOneCollapsesTheOtherAndTheLatestOpenedStays() {
        store.state(project, guitar)
        store.update(guitar) { it.opened(distortion, singleOpen = true) }
        assertEquals(persistentSetOf(distortion), store.state(project, guitar).openCards)

        store.update(guitar) { it.opened(equaliser, singleOpen = true) }
        assertEquals(persistentSetOf(equaliser), store.state(project, guitar).openCards)

        store.update(guitar) { it.toggled(delay, singleOpen = true) }
        assertEquals(persistentSetOf(delay), store.state(project, guitar).openCards)
    }

    @Test
    fun aTapOnTheHeaderOpensACollapsedCardAndCollapsesAnOpenOne() {
        val open = RackViewState().toggled(distortion, singleOpen = false).toggled(equaliser, singleOpen = false)
        assertEquals(persistentSetOf(distortion, equaliser), open.openCards)

        assertEquals(persistentSetOf(equaliser), open.toggled(distortion, singleOpen = false).openCards)
        assertEquals(persistentSetOf(), RackViewState().toggled(delay, singleOpen = true).toggled(delay, singleOpen = true).openCards)
    }

    @Test
    fun aLayoutThatAllowsOneCardKeepsTheLatestOpened() {
        val three = RackViewState()
            .opened(distortion, singleOpen = false)
            .opened(equaliser, singleOpen = false)
            .opened(delay, singleOpen = false)

        assertEquals(persistentSetOf(delay), three.keepingLatest().openCards)
        // The latest opened that is still open: the delay was collapsed again, the equaliser was opened before it.
        assertEquals(persistentSetOf(equaliser), three.toggled(delay, singleOpen = false).keepingLatest().openCards)
        // Opening an open card again makes it the latest.
        assertEquals(persistentSetOf(distortion), three.opened(distortion, singleOpen = false).keepingLatest().openCards)
    }

    @Test
    fun keepingTheLatestLeavesOneOrNoOpenCardAsItIs() {
        val one = RackViewState().opened(equaliser, singleOpen = false).withBand(equaliser, 3).copy(scroll = 64)

        assertEquals(one, one.keepingLatest())
        assertEquals(RackViewState(scroll = 64), RackViewState(scroll = 64).keepingLatest())
    }

    @Test
    fun aStateWhoseOrderOfOpeningIsUnknownStillKeepsOneCard() {
        val unordered = RackViewState(openCards = persistentSetOf(distortion, equaliser, delay))

        val kept = unordered.keepingLatest()

        assertEquals(1, kept.openCards.size)
        assertTrue(unordered.openCards.containsAll(kept.openCards))
        // From there the transitions know the order again.
        assertEquals(persistentSetOf(distortion), kept.opened(distortion, singleOpen = false).keepingLatest().openCards)
    }

    @Test
    fun aSelectedBandIsKeptForEachEqualiser() {
        val state = RackViewState().withBand(equaliser, 2).withBand(delay, 0).withBand(equaliser, 3)

        assertEquals(persistentMapOf(equaliser to 3, delay to 0), state.selectedBands)
        assertNull(state.selectedBands[distortion])
        // Collapsing the card keeps its band (spec FR-007).
        val reopened = state.opened(equaliser, singleOpen = true).toggled(equaliser, singleOpen = true).opened(equaliser, singleOpen = true)
        assertEquals(3, reopened.selectedBands[equaliser])
    }

    @Test
    fun anEffectThatLeftTheRackIsForgotten() {
        val state = RackViewState()
            .opened(distortion, singleOpen = false)
            .opened(equaliser, singleOpen = false)
            .withBand(equaliser, 1)
            .withBand(delay, 2)
            .copy(scroll = 90)

        val without = state.forgetting(equaliser)

        assertEquals(persistentSetOf(distortion), without.openCards)
        assertEquals(persistentMapOf(delay to 2), without.selectedBands)
        assertEquals(90, without.scroll)
        // Its place in the order of opening is forgotten with it.
        assertEquals(persistentSetOf(distortion), without.keepingLatest().openCards)
        assertTrue(state.forgetting(delay).openCards.containsAll(listOf(distortion, equaliser)))
    }
}
