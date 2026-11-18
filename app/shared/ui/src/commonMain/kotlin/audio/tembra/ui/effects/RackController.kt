package audio.tembra.ui.effects

import audio.tembra.core.effects.Effect
import audio.tembra.core.effects.EffectId
import audio.tembra.core.effects.EffectPresets
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.effects.EffectSettings
import audio.tembra.core.effects.EffectType
import audio.tembra.core.effects.EqSettings
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.AdjustEffect
import audio.tembra.core.project.SetEffectOn
import audio.tembra.core.project.SetEffectSettings
import audio.tembra.core.project.rack
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.session.SessionState
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * One rack's state holder (feature 013, research R2; contracts/effects-session.md "State holders"): the mapping from
 * the open project, the rack's view state and the session's state to [RackUi], and every intent of the rack as a plain
 * function. A plain class, built by the ViewModel of the screen that shows the rack with that ViewModel's [scope], so
 * the track settings (the screen and the inline row) and the master's screen share one implementation and each keeps
 * one ViewModel. [point] moves it to another rack, as the track settings do when they open another track.
 *
 * What a card remembers beside the document (open or collapsed, the selected band) lives in the [store], which
 * outlives this controller, its ViewModel and the row that shows it (spec FR-006, FR-007). The controller does not know
 * its host's layout: the host says through [layout] whether one card or any number may be open.
 *
 * `kotlin-concurrency-and-flow`: [ui] is cold and collected by the ViewModel's own state, so nothing is launched by the
 * constructor; [current] is the same value read now. The one launch is `closeStepRun` in [stepSettled], owned by
 * [scope], restarted by each step and ended by [settled], [point] and [hidden]. Main thread only, like the session.
 */
class RackController(
    private val session: ProjectSession,
    private val store: RackViewStore,
    private val scope: CoroutineScope,
    target: RackTarget? = null,
) {
    private val marks = MutableStateFlow(Marks(target))
    private var stepRun: Job? = null

    /** Whose rack this is; null until the track settings name a track. */
    val target: RackTarget? get() = marks.value.target

    /**
     * The rack as its section renders it, following the project, the store and this controller's own marks; null while
     * there is no [target]. Cold: each collector gets the rack as it is now, then every change, equal racks in a row
     * once. The store's states only wake it: the view state is read through the store, which is what clears it when
     * another project has opened.
     */
    val ui: Flow<RackUi?> = combine(session.state, store.states, marks) { state, _, marks -> map(state, marks) }.distinctUntilChanged()

    /** [ui] now: the first value of a ViewModel's state, and what a test reads. */
    val current: RackUi? get() = map(session.state.value, marks.value)

    // --- The host ----------------------------------------------------------------------------------------------------

    /**
     * Shows and edits the rack of [target] from now on (null: none). A run of key or wheel steps on the rack that is
     * left ends with it, and so does its request to bring a card into view.
     */
    fun point(target: RackTarget?) {
        if (target == this.target) return
        settled()
        marks.update { it.copy(target = target, revealed = null) }
        if (marks.value.singleOpen) keepLatestOpen()
    }

    /**
     * The host's layout, told when the host first knows it and whenever it changes (contracts/effects-ui.md "Layout
     * rules"). Where it allows one open card, only the latest opened stays open, now and through every later [add] and
     * [toggleCard]; a layout that allows any number reopens nothing.
     */
    fun layout(layout: RackLayout) {
        marks.update { it.copy(singleOpen = layout.singleOpen) }
        if (layout.singleOpen) keepLatestOpen()
    }

    /**
     * The host left the screen: a run of key or wheel steps ends now, and the request to bring a card into view ends
     * with the host that was asked, so the rack is shown where it was left when a host returns (spec FR-007).
     */
    fun hidden() {
        settled()
        marks.update { it.copy(revealed = null) }
    }

    // --- Intents -----------------------------------------------------------------------------------------------------

    /**
     * "Add effect" (spec FR-011): an effect of [type] at the end of the rack, on, at its defaults; its card opens,
     * collapsing the others where one may be open, and asks to be brought into view ([EffectUi.reveal]). A full rack
     * takes none.
     */
    fun add(type: EffectType) {
        val target = target ?: return
        if (rack() == null) return
        PerfTrace.section(PerfSection.TIMELINE_EFFECT_ADD) {
            val edit = AddEffect(target, type)
            if (session.edit(edit) == null) {
                val singleOpen = marks.value.singleOpen
                changeView { it.opened(edit.id, singleOpen) }
                marks.update { it.copy(revealed = edit.id, reveal = it.reveal + 1) }
            }
        }
    }

    /** A card's switch (spec FR-013): a step of its own; the switch it already has is no edit. */
    fun setOn(id: EffectId, on: Boolean) {
        val target = target ?: return
        val effect = effect(id) ?: return
        if (effect.on != on) session.edit(SetEffectOn(target, id, on))
    }

    /**
     * One step of a continuous gesture on a knob or a handle (spec FR-014): the steps of one effect up to [settled], or
     * to half a second after the last [stepSettled], are one undo step. Settings the effect already holds are no edit.
     */
    fun adjust(id: EffectId, settings: EffectSettings) {
        val target = target ?: return
        if (differs(id, settings)) session.edit(AdjustEffect(target, id, settings))
    }

    /** A choice that is an undo step by itself (spec FR-014): a chip, a band's switch. What is already chosen is no edit. */
    fun choose(id: EffectId, settings: EffectSettings) {
        val target = target ?: return
        if (differs(id, settings)) session.edit(SetEffectSettings(target, id, settings))
    }

    /** A drag released or a double tap done: the undo step of [adjust] ends now. */
    fun settled() {
        stepRun?.cancel()
        stepRun = null
        session.closeEditGroup()
    }

    /**
     * A key or wheel step done: the undo step ends [STEP_RUN_MILLIS] after the last one, so a run of steps is one step
     * (spec FR-014). Each call starts the wait again.
     */
    fun stepSettled() {
        stepRun?.cancel()
        stepRun = scope.launch(CoroutineName("closeStepRun")) {
            delay(STEP_RUN_MILLIS)
            session.closeEditGroup()
        }
    }

    /** A tap on a card's header (spec FR-017): an open card collapses, a collapsed one opens, alone where one may be open. */
    fun toggleCard(id: EffectId) {
        if (effect(id) == null) return
        val singleOpen = marks.value.singleOpen
        changeView { it.toggled(id, singleOpen) }
    }

    /** The band, from 0, an equaliser's chips and knobs act on (spec FR-026); ignored for a band it does not have. */
    fun selectBand(id: EffectId, band: Int) {
        val bands = (effect(id)?.settings as? EqSettings)?.bands ?: return
        if (band in bands.indices) changeView { it.withBand(id, band) }
    }

    /** One step back in the project's one history (spec FR-015); refused while a take runs, as on the Timeline. */
    fun undo() {
        if (takeRunning()) return
        session.undo()
    }

    /** One step forward again; refused while a take runs. */
    fun redo() {
        if (takeRunning()) return
        session.redo()
    }

    // --- Mapping -----------------------------------------------------------------------------------------------------

    private fun map(state: SessionState, marks: Marks): RackUi? {
        val target = marks.target ?: return null
        val project = state.project
        val historyOpen = !state.recording.takeRunning
        val empty = RackUi(
            target = target,
            title = when (target) {
                is RackTarget.Track -> EffectsCopy.effects
                RackTarget.Master -> EffectsCopy.master
            },
            canUndo = state.canUndo && historyOpen,
            canRedo = state.canRedo && historyOpen,
            targetName = EffectsCopy.name(target, project),
        )
        if (project == null) return empty
        val rack = project.rack(target) ?: return empty
        val view = store.state(project.id, target)
        return empty.copy(
            on = rack.on,
            effects = rack.chain.mapIndexed { index, effect -> card(effect, index, rack, view, marks) }.toImmutableList(),
            canAdd = rack.chain.size < EffectRack.MAX,
            tempo = project.tempo,
            signature = project.timeSignature,
        )
    }

    private fun card(effect: Effect, index: Int, rack: EffectRack, view: RackViewState, marks: Marks): EffectUi {
        val type = effect.type
        val preset = EffectPresets.nameOf(effect.settings)
        return EffectUi(
            id = effect.id,
            index = index,
            type = type,
            name = EffectsCopy.name(type),
            caption = if (type == null) "" else preset ?: EffectsCopy.presetCustom,
            on = effect.on,
            // As `EffectRack.sounding` counts: an effect of an unknown type never changes the sound (spec FR-038).
            sounds = rack.on && effect.on && type != null,
            open = effect.id in view.openCards,
            settings = effect.settings,
            selectedBand = selectedBand(effect, view),
            isFirst = index == 0,
            isLast = index == rack.chain.lastIndex,
            presets = type?.let(presetNames::getValue) ?: persistentListOf(),
            preset = preset,
            reveal = if (marks.revealed == effect.id) marks.reveal else 0,
        )
    }

    /**
     * The band an equaliser's chips and knobs act on: the one chosen, else the first, so that they always have a band
     * to act on (spec FR-026 lets one band be selected; a new equaliser starts with band 1). Null for any other effect.
     */
    private fun selectedBand(effect: Effect, view: RackViewState): Int? {
        val bands = (effect.settings as? EqSettings)?.bands ?: return null
        if (bands.isEmpty()) return null
        return view.selectedBands[effect.id]?.takeIf { it in bands.indices } ?: 0
    }

    // --- Helpers -----------------------------------------------------------------------------------------------------

    private fun rack(): EffectRack? = target?.let { session.state.value.project?.rack(it) }

    private fun effect(id: EffectId): Effect? = rack()?.chain?.firstOrNull { it.id == id }

    /** True when the rack holds the effect [id] and [settings] are not the ones it has. */
    private fun differs(id: EffectId, settings: EffectSettings): Boolean = effect(id)?.let { it.settings != settings } ?: false

    private fun takeRunning(): Boolean = session.state.value.recording.takeRunning

    /** Replaces this rack's view state in the store with [transform] of it; nothing without a target or a project. */
    private fun changeView(transform: (RackViewState) -> RackViewState) {
        val target = target ?: return
        val project = session.state.value.project ?: return
        // Asked for first, so that the store holds this project's racks and no other's before it is written.
        store.state(project.id, target)
        store.update(target, transform)
    }

    /**
     * For a layout that allows one open card: the latest opened of the cards the rack still holds stays open. A card
     * left open by an effect that is gone is forgotten first, or it could be the one kept.
     */
    private fun keepLatestOpen() {
        val present = rack()?.chain?.mapTo(HashSet()) { it.id } ?: return
        changeView { state -> state.openCards.filterNot { it in present }.fold(state) { kept, gone -> kept.forgetting(gone) }.keepingLatest() }
    }

    /**
     * What the controller itself remembers: whose rack it shows, whether its host allows one open card, and the card
     * "Add effect" last added with the token of that request ([EffectUi.reveal]).
     */
    private data class Marks(
        val target: RackTarget?,
        val singleOpen: Boolean = false,
        val revealed: EffectId? = null,
        val reveal: Int = 0,
    )

    private companion object {
        /** How long after the last key or wheel step a run of them ends (spec FR-014). */
        const val STEP_RUN_MILLIS = 500L

        /** Each type's preset names in the menu's order, "Default" first (spec FR-061): built once, shared by every card. */
        val presetNames: Map<EffectType, ImmutableList<String>> =
            EffectType.entries.associateWith { type -> EffectPresets.of(type).map { it.name }.toImmutableList() }
    }
}
