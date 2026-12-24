package audio.tembra.ui.effects

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.SettingKey
import audio.tembra.core.automation.automation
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
import audio.tembra.core.project.Beats
import audio.tembra.core.project.MoveDirection
import audio.tembra.core.project.MoveEffect
import audio.tembra.core.project.PlaybackState
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectChange
import audio.tembra.core.project.RemoveEffect
import audio.tembra.core.project.SetEffectOn
import audio.tembra.core.project.SetEffectSettings
import audio.tembra.core.project.SetRackOn
import audio.tembra.core.project.rack
import audio.tembra.engine.perf.PerfSection
import audio.tembra.engine.perf.PerfTrace
import audio.tembra.ui.automation.AutomationUiMapper
import audio.tembra.ui.automation.AutomationViewState
import audio.tembra.ui.automation.AutomationViewStore
import audio.tembra.ui.automation.ControlAutomationUi
import audio.tembra.ui.session.ProjectSession
import audio.tembra.ui.session.SessionState
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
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
 * constructor; [current] is the same value read now. [messages] is one-shot and for one collector. The one launch is
 * `closeStepRun` in [stepSettled], owned by [scope], restarted by each step and ended by [settled], [point] and
 * [hidden]. Main thread only, like the session.
 */
class RackController(
    private val session: ProjectSession,
    private val store: RackViewStore,
    private val scope: CoroutineScope,
    target: RackTarget? = null,
    /**
     * The open project's automation view (feature 015): with it every knob of a card carries what its mark and its menu
     * need ([EffectUi.automation]); a host that offers no automation gives none, and its cards name none.
     */
    private val automation: AutomationViewStore? = null,
) {
    private val marks = MutableStateFlow(Marks(target))
    private val sent = Channel<RackMessage>(Channel.BUFFERED)
    private var stepRun: Job? = null

    /** Whose rack this is; null until the track settings name a track. */
    val target: RackTarget? get() = marks.value.target

    /**
     * One-shot messages for the snackbar of the screen in front (research R22), to its one collector. The rack's own
     * (a removal with its undo, an undone or redone step that is not on show) come through a buffered channel: each is
     * handed over once, and one sent while nobody collects waits for the host, until the host leaves ([hidden]).
     * [RackMessage.Overloaded] follows the session's flag instead, because whichever screen is in front shows it: a
     * collector is handed it when the flag goes up, or at once when it arrives while the flag is up, and says it was
     * shown through [overloadNoticeShown].
     */
    val messages: Flow<RackMessage> = merge(
        sent.receiveAsFlow(),
        session.state.map { it.effectsOverloaded }.distinctUntilChanged().filter { it }.map { RackMessage.Overloaded },
    )

    /** The nineteen intents as the section, its cards and their controls take them: built once, the same object for the controller's life. */
    val callbacks: RackCallbacks = RackCallbacks(
        onAdd = ::add,
        onRemove = ::remove,
        onMove = ::move,
        onEffectOn = ::setOn,
        onRackOn = ::setRackOn,
        onAdjust = ::adjust,
        onHandle = ::handle,
        onReturn = ::returned,
        onChoose = ::choose,
        onHome = ::home,
        onSettled = ::settled,
        onStepSettled = ::stepSettled,
        onPreset = ::preset,
        onReset = ::reset,
        onToggleCard = ::toggleCard,
        onSelectBand = ::selectBand,
        onUndo = ::undo,
        onRedo = ::redo,
        onHeld = ::held,
    )

    /**
     * One beat of this flow maps the rack again (feature 015, spec FR-040; contracts/automation-ui.md §10): once
     * whenever the rack starts or stops following a playing project, and every [POLL_MILLIS] while it does, which is
     * when a value that follows a curve moves and nothing else tells the rack so. The knobs and the plots draw each
     * frame's value from the session's telemetry; this is the rate of what is composed: the value a screen reader is
     * given when it asks and the one a key steps from. A rack none of whose settings has a curve, and none of whose
     * settings a pass writes, is not mapped again. `kotlin-concurrency-and-flow`: a cold flow inside [ui]'s own
     * pipeline, as the mixer window's is, so it runs for as long as the rack is collected, and the loop of one playing
     * is cancelled by the stop that follows it; nothing is launched for it.
     */
    private val whileFollowing: Flow<Unit> = channelFlow {
        combine(session.state, marks) { state, marks -> state.isPlaying && follows(state, marks.target) }
            .distinctUntilChanged()
            .collectLatest { moving ->
                send(Unit)
                while (moving) {
                    delay(POLL_MILLIS)
                    send(Unit)
                }
            }
    }

    /**
     * The rack as its section renders it, following the project, the store and this controller's own marks; null while
     * there is no [target]. Cold: each collector gets the rack as it is now, then every change, equal racks in a row
     * once. The store's states only wake it: the view state is read through the store, which is what clears it when
     * another project has opened. [whileFollowing] only wakes it too: the mapping asks the session for the place.
     */
    val ui: Flow<RackUi?> = when (automation) {
        null -> combine(session.state, store.states, marks, whileFollowing) { state, _, marks, _ -> map(state, marks) }
        // The automation's states only wake it, as the rack's do: the view state is read through its store.
        else -> combine(session.state, store.states, marks, automation.states, whileFollowing) { state, _, marks, _, _ -> map(state, marks) }
    }.distinctUntilChanged()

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
     * The host left the screen: a run of key or wheel steps ends now; nothing is held any more; the request to bring a
     * card into view ends with the host that was asked, so the rack is shown where it was left when a host returns
     * (spec FR-007); a reading slot a card did not give back is given back for it; and a message nobody showed is
     * dropped, because its moment has passed.
     */
    fun hidden() {
        settled()
        val watches = marks.value.watches
        marks.update { it.copy(revealed = null, holds = 0, heldCards = persistentSetOf(), watches = persistentMapOf()) }
        for (watch in watches.values) repeat(watch.holders) { session.unwatchEffect(watch.slot) }
        do {
            val dropped = sent.tryReceive()
        } while (dropped.isSuccess)
    }

    /**
     * How far the rack's screen was last scrolled, in pixels (spec FR-007): where a screen shown again without a door
     * starts. Read when the screen composes, never observed, so a scroll recomposes nothing.
     */
    val scroll: Int
        get() {
            val target = target ?: return 0
            val project = session.state.value.project ?: return 0
            return store.state(project.id, target).scroll
        }

    /** The rack's screen came to rest [offset] pixels down: kept in the store for the rack, beyond this host. */
    fun scrolled(offset: Int) = changeView { it.copy(scroll = offset) }

    /**
     * The card of [id] shows the sound playing through its effect from now on (a compressor's reduction meter, marker
     * and input level, an equaliser's spectrum, the lit part of a distortion's curve; spec FR-030, FR-073 to FR-075):
     * it takes one of the engine's eight slots through the session, and [EffectUi.watchSlot] carries it while the card
     * is open, its effect sounds and is one of those three. Called by the host's wiring when the card comes to show
     * the sound ([WatchPlayingSound]) and paired with one [unwatch] when it no longer does; a ninth watched effect gets
     * no slot and its card shows nothing live.
     */
    fun watch(id: EffectId) {
        val slot = session.watchEffect(id)
        marks.update { marks ->
            val holders = marks.watches[id]?.holders ?: 0
            marks.copy(watches = marks.watches.putting(id, Watch(slot, holders + 1)))
        }
    }

    /** One [watch] of [id] ended; the last one gives the slot back. Without a [watch] before it, nothing happens. */
    fun unwatch(id: EffectId) {
        val watch = marks.value.watches[id] ?: return
        session.unwatchEffect(watch.slot)
        marks.update { marks ->
            val left = watch.holders - 1
            marks.copy(watches = if (left > 0) marks.watches.putting(id, watch.copy(holders = left)) else marks.watches.removing(id))
        }
    }

    /**
     * A knob or a handle was pressed ([held] true) or let go (false). From the first press to the last release every
     * card a control changes is marked ([EffectUi.held]), so its plot follows without a glide. The first press also
     * ends a run of key or wheel steps, so the drag it begins is an undo step of its own (spec FR-014); a second
     * control pressed while one is held joins that one's step, as the session's contract says.
     */
    fun held(held: Boolean) {
        if (held) {
            if (marks.value.holds == 0) settled()
            marks.update { it.copy(holds = it.holds + 1) }
        } else {
            marks.update {
                val holds = (it.holds - 1).coerceAtLeast(0)
                it.copy(holds = holds, heldCards = if (holds == 0) persistentSetOf() else it.heldCards)
            }
        }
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

    /**
     * "Remove" in a card's menu (spec FR-012): at once, without a question, answered by [RackMessage.Removed] whose
     * action is [undo] for as long as the removal is the latest step of the project's history. Another step, an edit,
     * an undo or a redo from any screen, ends the offer: the message's `passed` returns, and its action does nothing
     * from then on, where it would have taken that other step back and left the effect removed. The card's view state
     * stays in the store, so an effect that returns is shown as it was left.
     */
    fun remove(id: EffectId) {
        val target = target ?: return
        val effect = effect(id) ?: return
        if (session.edit(RemoveEffect(target, id)) != null) return
        val step = session.state.value.historyStep
        val projectId = session.state.value.project?.id
        // The same count in the same project: no step since the removal. Another project starts its count again.
        fun latest(state: SessionState) = state.historyStep == step && state.project?.id == projectId
        sent.trySend(
            RackMessage.Removed(
                name = EffectsCopy.name(effect.type),
                passed = { session.state.first { !latest(it) } },
                undo = { if (latest(session.state.value)) undo() },
            ),
        )
    }

    /** "Move up" and "Move down" (spec FR-012): the effect changes places with its neighbour; nothing at the rack's ends. */
    fun move(id: EffectId, direction: MoveDirection) {
        val target = target ?: return
        if (effect(id) == null) return
        PerfTrace.section(PerfSection.TIMELINE_CARD_MOVE) { session.edit(MoveEffect(target, id, direction)) }
    }

    /** A card's switch (spec FR-013): a step of its own; the switch it already has is no edit. */
    fun setOn(id: EffectId, on: Boolean) {
        val target = target ?: return
        val effect = effect(id) ?: return
        if (effect.on != on) session.edit(SetEffectOn(target, id, on))
    }

    /** The rack's switch (spec FR-013): the whole rack off or on, every effect's own switch left as it is. */
    fun setRackOn(on: Boolean) {
        val target = target ?: return
        val rack = rack() ?: return
        if (rack.on != on) session.edit(SetRackOn(target, on))
    }

    /**
     * One step of a continuous gesture on a knob (spec FR-014): the steps of one effect up to [settled], or to half a
     * second after the last [stepSettled], are one undo step. Settings the effect already holds are no edit. While a
     * control is held ([held]) the card is marked as the one it changes.
     *
     * The edit names the settings the hand changed (feature 015, spec FR-041; contracts/document-and-session.md §5
     * rule 7), so that each one's curve hands the setting over and no other does: see [touched]. A knob that the hand
     * returned to the value its setting holds already, from where its curve held it, says so by itself: [returned]. A
     * plot's handle names what its gesture moved: [handle].
     */
    fun adjust(id: EffectId, settings: EffectSettings) {
        val target = target ?: return
        val state = session.state.value
        val project = state.project ?: return
        val effect = effect(id) ?: return
        if (effect.settings == settings) return
        val atRest = if (state.isPlaying) null else shown(state, project, target, effect)
        marks.update { if (it.holds > 0) it.copy(heldCards = it.heldCards.adding(id)) else it }
        session.edit(AdjustEffect(target, id, settings, touched(effect, atRest, settings)))
    }

    /**
     * One step of a continuous gesture on a plot's handle (spec FR-014), as [adjust], with the settings the hand moved
     * from where they were seen named by the plot ([moved]; feature 015, spec FR-041;
     * contracts/document-and-session.md §5 rule 7). A handle is taken with both its settings as their curves show
     * them, so the settings alone do not say which the hand changed: a node dragged to the side carries the gain its
     * curve says and names the frequency, at rest and while the project plays alike, and the gain keeps its automation.
     * A setting the hand moved onto the value the effect holds already is named too and is so handed over, in an edit
     * that changes no stored value. Settings the effect holds that name nothing a curve or a pass has are no edit.
     */
    fun handle(id: EffectId, settings: EffectSettings, moved: PersistentSet<SettingKey>) {
        val target = target ?: return
        val state = session.state.value
        val project = state.project ?: return
        val effect = effect(id) ?: return
        if (effect.settings == settings && moved.none { curveOn(project, target, id, it) || written(state, target, id, it) }) return
        marks.update { if (it.holds > 0) it.copy(heldCards = it.heldCards.adding(id)) else it }
        session.edit(AdjustEffect(target, id, settings, moved))
    }

    /**
     * A knob reported the value its setting [key] of the effect [id] holds already (feature 015, spec FR-041;
     * contracts/document-and-session.md §5 rule 7): a double tap or Home on a knob whose stored value is its default
     * while its curve says another. The hand moved the knob all the same, so the setting is handed over, in an edit that
     * changes no stored value and joins the gesture's undo step as [adjust]'s do. Nothing for a setting whose curve in
     * the document is not on, which would be an empty step of the history, and nothing at rest for a knob that shows
     * the stored value already: a touch that changes nothing switches nothing off (rule 6). While the project plays a
     * knob draws each frame's value, which the composed one only comes near, so the report is the hand's; and every
     * report of a knob whose moves a pass writes is a sample of the pass (spec FR-032), with a curve or without one.
     */
    fun returned(id: EffectId, key: SettingKey) {
        val target = target ?: return
        val state = session.state.value
        val project = state.project ?: return
        val effect = effect(id) ?: return
        val type = effect.type ?: return
        if (!curveOn(project, target, id, key) && !written(state, target, id, key)) return
        if (!state.isPlaying) {
            val setting = EffectSettings.settingsOf(type).firstOrNull { SettingKey.of(it) == key } ?: return
            if (setting.valueIn(shown(state, project, target, effect)) == setting.valueIn(effect.settings)) return
        }
        marks.update { if (it.holds > 0) it.copy(heldCards = it.heldCards.adding(id)) else it }
        session.edit(AdjustEffect(target, id, effect.settings, persistentSetOf(key)))
    }

    /**
     * The settings of [effect] that a knob's [next] changes by hand: those whose value in [next] is neither the stored
     * one nor the one at rest on show ([atRest]). A knob builds its settings from the effect's own and puts its one
     * value in them, so the one that differs is the one it turned; turned onto the value on show at rest, it has
     * changed nothing and names nothing (rule 6). A plot's handle, which is taken with its settings as they are seen,
     * names what it moved by itself ([handle]).
     *
     * [atRest] is null while the project plays. A knob then draws each frame's value, which the composed settings
     * only come near, and a move may be a sample of a pass that is being recorded (spec FR-032), whatever the curve
     * under the hand says at that place: every value that is not the stored one is the hand's.
     */
    private fun touched(effect: Effect, atRest: EffectSettings?, next: EffectSettings): PersistentSet<SettingKey> {
        val type = effect.type ?: return persistentSetOf()
        var named = persistentSetOf<SettingKey>()
        for (setting in EffectSettings.settingsOf(type)) {
            val value = setting.valueIn(next)
            if (value == setting.valueIn(effect.settings)) continue
            if (atRest == null || value != setting.valueIn(atRest)) named = named.adding(SettingKey.of(setting))
        }
        return named
    }

    /** A choice that is an undo step by itself (spec FR-014): a chip, a band's switch. What is already chosen is no edit. */
    fun choose(id: EffectId, settings: EffectSettings) {
        val target = target ?: return
        if (differs(id, settings)) session.edit(SetEffectSettings(target, id, settings))
    }

    /**
     * A plot handle's double tap or Home (spec FR-020): [settings], the effect's own with what the handle sets back at
     * its default, as one undo step, and [moved], the settings the handle took from where they were seen (feature 015,
     * spec FR-041; contracts/document-and-session.md §5 rule 7). A handle that followed its curve is so handed over
     * also where the stored value was the default already; without that, settings the effect holds are no edit.
     */
    fun home(id: EffectId, settings: EffectSettings, moved: PersistentSet<SettingKey>) {
        val target = target ?: return
        val project = session.state.value.project ?: return
        val handsOver = moved.any { curveOn(project, target, id, it) }
        if (differs(id, settings) || handsOver) session.edit(SetEffectSettings(target, id, settings, moved))
    }

    /**
     * A preset chosen by its [name] in the card's menu (spec FR-061, FR-062): every setting of the effect in one step,
     * its switch as it is. A name the effect's type does not have changes nothing. The preset carries no curve and
     * changes none; the settings it moves are handed over ([replace]).
     */
    fun preset(id: EffectId, name: String) {
        val type = effect(id)?.type ?: return
        val preset = EffectPresets.of(type).firstOrNull { it.name == name } ?: return
        replace(id, preset.settings)
    }

    /** "Reset to default" (spec FR-012): every setting of the effect at once, which is its preset "Default". */
    fun reset(id: EffectId) {
        val type = effect(id)?.type ?: return
        replace(id, EffectSettings.defaultOf(type))
    }

    /**
     * Every setting of the effect [id] at once, as a preset and "Reset to default" give them: one undo step, which
     * names every setting whose value on show differs from the new one (feature 015, spec FR-041, FR-061;
     * contracts/document-and-session.md §5 rule 7), so that a setting the step leaves where it stands keeps its
     * automation, and one it moves from what its curve says is handed over even where the stored value was the new one
     * already. Settings that are held and shown already are no edit.
     */
    private fun replace(id: EffectId, settings: EffectSettings) {
        val target = target ?: return
        val state = session.state.value
        val project = state.project ?: return
        val effect = effect(id) ?: return
        val type = effect.type ?: return
        val shown = shown(state, project, target, effect)
        var moved = persistentSetOf<SettingKey>()
        var handsOver = false
        for (setting in EffectSettings.settingsOf(type)) {
            if (setting.valueIn(settings) == setting.valueIn(shown)) continue
            val key = SettingKey.of(setting)
            moved = moved.adding(key)
            if (curveOn(project, target, id, key)) handsOver = true
        }
        if (effect.settings != settings || handsOver) session.edit(SetEffectSettings(target, id, settings, moved))
    }

    /** A drag released or a double tap done: the undo step of [adjust] ends now. */
    fun settled() {
        stepRun?.cancel()
        stepRun = null
        session.closeEditGroup()
    }

    /**
     * A key or wheel step done: the undo step ends [STEP_RUN_MILLIS] after the last one, so a run of steps is one step
     * (spec FR-014). Each call starts the wait again. A wait that ends while a control is held leaves the step to that
     * control's release.
     */
    fun stepSettled() {
        stepRun?.cancel()
        stepRun = scope.launch(CoroutineName("closeStepRun")) {
            delay(STEP_RUN_MILLIS)
            if (marks.value.holds == 0) session.closeEditGroup()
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

    /**
     * One step back in the project's one history (spec FR-015); refused while a take runs, as on the Timeline. A step
     * that was not this rack's (another rack's, a clip's, a track's, the project's) is not on show here, so a message
     * names it ([RackMessage.Undone]).
     */
    fun undo() {
        if (takeRunning()) return
        val change = session.undo() ?: return
        if (!onShow(change)) sent.trySend(RackMessage.Undone(change))
    }

    /** One step forward again; refused while a take runs. A step that was not this rack's is named ([RackMessage.Redone]). */
    fun redo() {
        if (takeRunning()) return
        val change = session.redo() ?: return
        if (!onShow(change)) sent.trySend(RackMessage.Redone(change))
    }

    /**
     * The host showed the overload notice ([RackMessage.Overloaded]): the session's flag goes down, so no other screen
     * shows it again for this project (spec FR-056).
     */
    fun overloadNoticeShown() = session.overloadNoticeShown()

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
            owner = EffectsCopy.name(target, project),
            canUndo = state.canUndo && historyOpen,
            canRedo = state.canRedo && historyOpen,
        )
        if (project == null) return empty
        val rack = project.rack(target) ?: return empty
        val view = store.state(project.id, target)
        val armed = automation?.state(project)
        // The place is asked for only where a setting of the rack may follow a curve: the cards of any other rack show what is stored.
        val place = if (follows(state, target)) placeOnShow(state) else null
        return empty.copy(
            on = rack.on,
            effects = rack.chain.mapIndexed { index, effect ->
                val followed = place?.let { AutomationUiMapper.shown(project, target, effect, it, state.passCurves) }?.takeIf { it !== effect.settings }
                card(effect, index, rack, view, marks, knobs(project, armed, target, effect, state.passCurves), followed)
            }.toImmutableList(),
            canAdd = rack.chain.size < EffectRack.MAX,
            tempo = project.tempo,
            signature = project.timeSignature,
        )
    }

    private fun card(
        effect: Effect,
        index: Int,
        rack: EffectRack,
        view: RackViewState,
        marks: Marks,
        knobs: ImmutableMap<SettingKey, ControlAutomationUi>,
        followed: EffectSettings?,
    ): EffectUi {
        val type = effect.type
        val preset = EffectPresets.nameOf(effect.settings)
        val open = effect.id in view.openCards
        // As `EffectRack.sounding` counts: an effect of an unknown type never changes the sound (spec FR-038).
        val sounds = rack.on && effect.on && type != null
        // As `EffectUi.showsPlayingSound` says of the card being built: only such a card carries the slot it took.
        val reads = open && sounds && type.showsPlayingSound
        return EffectUi(
            id = effect.id,
            index = index,
            type = type,
            name = EffectsCopy.name(type),
            caption = if (type == null) "" else preset ?: EffectsCopy.presetCustom,
            on = effect.on,
            sounds = sounds,
            open = open,
            settings = effect.settings,
            followed = followed,
            selectedBand = selectedBand(effect, view),
            watchSlot = if (reads) marks.watches[effect.id]?.slot ?: EffectUi.NO_WATCH else EffectUi.NO_WATCH,
            isFirst = index == 0,
            isLast = index == rack.chain.lastIndex,
            presets = type?.let(presetNames::getValue) ?: persistentListOf(),
            preset = preset,
            reveal = if (marks.revealed == effect.id) marks.reveal else 0,
            held = effect.id in marks.heldCards,
            automation = knobs,
        )
    }

    /** Whether a setting of [target]'s rack may follow a curve: one of them has a curve, or a pass is writing. */
    private fun follows(state: SessionState, target: RackTarget?): Boolean {
        val rack = target?.let { state.project?.rack(it) } ?: return false
        return state.passCurves.isNotEmpty() || rack.chain.any { it.automation.curves.isNotEmpty() }
    }

    /**
     * The place the values on show are taken at (feature 015, research R24): the stopped playhead; while the project
     * plays, where the listener is when the rack is mapped, ten times a second ([whileFollowing]), which serves a
     * screen reader, the knobs themselves drawing the value of each frame from the session's telemetry.
     */
    private fun placeOnShow(state: SessionState): Beats = when (val playback = state.playback) {
        is PlaybackState.Stopped -> playback.positionBeats
        is PlaybackState.Starting -> playback.positionBeats
        PlaybackState.Playing, PlaybackState.Pausing -> session.audiblePosition()
    }

    /**
     * [effect]'s settings on show now, as its card is given them ([map]): the stored ones with the value at
     * [placeOnShow] of every setting that follows a curve, and the stored ones themselves, the same object, when none
     * does. What a hand's edit is held against to know which settings it moved (contracts/document-and-session.md §5
     * rule 7). The place is asked for only where a setting of the effect may follow a curve.
     */
    private fun shown(state: SessionState, project: Project, target: RackTarget, effect: Effect): EffectSettings {
        if (state.passCurves.isEmpty() && effect.automation.curves.isEmpty()) return effect.settings
        return AutomationUiMapper.shown(project, target, effect, placeOnShow(state), state.passCurves)
    }

    /** Whether the knob [key] of the effect [id] has a curve in the document that is on: what an edit that names it switches off. */
    private fun curveOn(project: Project, target: RackTarget, id: EffectId, key: SettingKey): Boolean =
        project.automation(AutomationTarget.EffectKnob(target, id, key))?.on == true

    /**
     * Whether a pass writes the moves of the knob [key] of the effect [id] now (feature 015, spec FR-032): it is armed
     * and the project plays without a take. Every report of such a knob is a sample, also one of the value its setting
     * holds, as the mixer's strips have it for an armed fader.
     */
    private fun written(state: SessionState, target: RackTarget, id: EffectId, key: SettingKey): Boolean =
        state.isPlaying && !state.recording.takeRunning && automation?.isArmed(AutomationTarget.EffectKnob(target, id, key)) == true

    /**
     * What each knob of [effect] needs for its mark and its menu (feature 015): one entry for each continuous setting
     * of its type; none where the host offers no automation ([view] is null) and for an effect of an unknown type.
     * [pass] holds the working curves of the settings the pass that is being recorded has written.
     */
    private fun knobs(
        project: Project,
        view: AutomationViewState?,
        rack: RackTarget,
        effect: Effect,
        pass: Map<AutomationTarget, AutomationCurve>,
    ): ImmutableMap<SettingKey, ControlAutomationUi> {
        val type = effect.type
        if (view == null || type == null) return persistentMapOf()
        val knobs = persistentMapOf<SettingKey, ControlAutomationUi>().builder()
        for (setting in EffectSettings.settingsOf(type)) {
            val key = SettingKey.of(setting)
            knobs[key] = AutomationUiMapper.control(project, view, AutomationTarget.EffectKnob(rack, effect.id, key), pass)
        }
        return knobs.build()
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

    /** True when [change] is a step of this rack, which its section shows as it happens; every other step is elsewhere. */
    private fun onShow(change: ProjectChange): Boolean = when (change) {
        is ProjectChange.EffectAdded -> change.target == target
        is ProjectChange.EffectRemoved -> change.target == target
        is ProjectChange.EffectMoved -> change.target == target
        is ProjectChange.EffectSwitched -> change.target == target
        is ProjectChange.RackSwitched -> change.target == target
        is ProjectChange.EffectSettingChanged -> change.target == target
        ProjectChange.ClipsChanged, ProjectChange.TracksChanged, is ProjectChange.TrackChanged, is ProjectChange.ProjectFieldChanged -> false
        // Feature 014: a pattern and a drum track's settings are the sequencer's, never a rack's.
        is ProjectChange.PatternChanged, is ProjectChange.DrumSettingChanged -> false
        // Feature 015: a curve is drawn in its lane on the Timeline; a rack shows its knobs' marks only, so the step is named.
        is ProjectChange.AutomationChanged -> false
    }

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
     * What the controller itself remembers: whose rack it shows, whether its host allows one open card, the card "Add
     * effect" last added with the token of that request ([EffectUi.reveal]), how many controls are held and the cards
     * they have changed since the first was pressed, and the reading slot of each effect a card watches.
     */
    private data class Marks(
        val target: RackTarget?,
        val singleOpen: Boolean = false,
        val revealed: EffectId? = null,
        val reveal: Int = 0,
        val holds: Int = 0,
        val heldCards: PersistentSet<EffectId> = persistentSetOf(),
        val watches: PersistentMap<EffectId, Watch> = persistentMapOf(),
    )

    /** An effect's slot of the engine's readings (−1 when the eight were taken) and how many cards of this host hold it. */
    private data class Watch(val slot: Int, val holders: Int)

    companion object {
        /** How often a rack whose settings follow a curve is mapped again while the project plays (feature 015, spec FR-040). */
        const val POLL_MILLIS = 100L

        /** How long after the last key or wheel step a run of them ends (spec FR-014). */
        private const val STEP_RUN_MILLIS = 500L

        /** Each type's preset names in the menu's order, "Default" first (spec FR-061): built once, shared by every card. */
        private val presetNames: Map<EffectType, ImmutableList<String>> =
            EffectType.entries.associateWith { type -> EffectPresets.of(type).map { it.name }.toImmutableList() }
    }
}
