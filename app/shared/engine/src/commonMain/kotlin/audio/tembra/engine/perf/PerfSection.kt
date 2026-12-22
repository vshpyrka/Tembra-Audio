package audio.tembra.engine.perf

/**
 * The named sections a round can measure on both platforms (contracts/tracing-facade.md). Entries carry only their
 * [PerfFamily]; the signpost names live in `perf-catalogue.txt` and reach the code through the generated
 * `signpostName()` (real strings in measurement builds, `""` otherwise). The TIMELINE, TRANSPORT and ENGINE_PRIME
 * entries are feature 009's (contracts/perf-instrumentation.md); TRANSPORT_MASTER_POPUP came with its design iteration D1.
 * The arm, record, count-in, take-frame, monitor and alignment entries are feature 010's (timeline recording).
 * SHELL_WINDOW_RELAYOUT, SHELL_SHORTCUT_NAVIGATE and TIMELINE_CONTEXT_MENU are feature 011's (large screens and desktop).
 * The rack, effect-add, curve, knob, card-move, setting-apply and rack-process entries are feature 013's (track and master effects).
 */
enum class PerfSection(val family: PerfFamily) {
    TUNER_LOAD(PerfFamily.TUNER),
    TUNER_FRAME(PerfFamily.TUNER),
    TUNER_MODE_SWITCH(PerfFamily.TUNER),
    METRONOME_LOAD(PerfFamily.METRONOME),
    METRONOME_TICK(PerfFamily.METRONOME),
    METRONOME_TEMPO_CHANGE(PerfFamily.METRONOME),
    TIMELINE_SCROLL(PerfFamily.TIMELINE),
    TIMELINE_ZOOM(PerfFamily.TIMELINE),
    ENGINE_LOAD_CLIP(PerfFamily.ENGINE),
    ENGINE_GRAPH_SWAP(PerfFamily.ENGINE),
    TIMELINE_PROJECT_OPEN(PerfFamily.TIMELINE),
    TIMELINE_WAVEFORM(PerfFamily.TIMELINE),
    TIMELINE_PLAYHEAD_FRAME(PerfFamily.TIMELINE),
    TIMELINE_CLIP_SPLIT(PerfFamily.TIMELINE),
    TIMELINE_PROJECT_SAVE(PerfFamily.TIMELINE),
    TIMELINE_LIBRARY_OPEN(PerfFamily.TIMELINE),
    TRANSPORT_PLAY(PerfFamily.TRANSPORT),
    TRANSPORT_SEEK(PerfFamily.TRANSPORT),
    ENGINE_PRIME(PerfFamily.ENGINE),
    TRANSPORT_MASTER_POPUP(PerfFamily.TRANSPORT),
    // Feature 010 (timeline recording, contracts/perf-instrumentation.md).
    TIMELINE_ARM(PerfFamily.TIMELINE),
    TRANSPORT_RECORD_START(PerfFamily.TRANSPORT),
    TRANSPORT_COUNT_IN(PerfFamily.TRANSPORT),
    TIMELINE_TAKE_FRAME(PerfFamily.TIMELINE),
    TRANSPORT_RECORD_STOP(PerfFamily.TRANSPORT),
    TIMELINE_MONITOR_TOGGLE(PerfFamily.TIMELINE),
    ENGINE_TAKE_ALIGNMENT(PerfFamily.ENGINE),
    // Feature 011 (large screens and desktop, contracts/perf-instrumentation.md).
    SHELL_WINDOW_RELAYOUT(PerfFamily.SHELL),
    SHELL_SHORTCUT_NAVIGATE(PerfFamily.SHELL),
    TIMELINE_CONTEXT_MENU(PerfFamily.TIMELINE),
    // Feature 012 (the mixer, contracts/perf-instrumentation.md): the sheet's open and close, its per-frame meter read,
    // the fader, knob and master gestures (animation sections), the engine's pan apply.
    TIMELINE_MIXER_OPEN(PerfFamily.TIMELINE),
    TIMELINE_MIXER_CLOSE(PerfFamily.TIMELINE),
    TIMELINE_MIXER_FRAME(PerfFamily.TIMELINE),
    TIMELINE_FADER_DRAG(PerfFamily.TIMELINE),
    TIMELINE_PAN_TURN(PerfFamily.TIMELINE),
    TRANSPORT_MASTER_DRAG(PerfFamily.TRANSPORT),
    ENGINE_PAN_APPLY(PerfFamily.ENGINE),
    // Feature 013 (track and master effects, contracts/perf-instrumentation.md): a rack's first frame on a track and on
    // the master, an added card's first draw, the handle, knob and glide animations, a card's move, the engine's setting
    // apply, and the rack's process time, which only the host timing test emits (the callback never traces).
    TIMELINE_RACK_OPEN(PerfFamily.TIMELINE),
    TIMELINE_MASTER_RACK_OPEN(PerfFamily.TIMELINE),
    TIMELINE_EFFECT_ADD(PerfFamily.TIMELINE),
    TIMELINE_CURVE_DRAG(PerfFamily.TIMELINE),
    TIMELINE_KNOB_DRAG(PerfFamily.TIMELINE),
    TIMELINE_CURVE_GLIDE(PerfFamily.TIMELINE),
    TIMELINE_CARD_MOVE(PerfFamily.TIMELINE),
    ENGINE_SETTING_APPLY(PerfFamily.ENGINE),
    ENGINE_RACK_PROCESS(PerfFamily.ENGINE),
    // Feature 009, iteration D2 (clips follow the tempo): a clip source positioned in time-stretched audio.
    ENGINE_STRETCH(PerfFamily.ENGINE),
    // Feature 014 (the drum sequencer, contracts/perf-instrumentation.md): Pads' open, a step's tap and paint (the
    // handler and the field's next draw), the marks per frame while the project plays, the change of form, the kit
    // change, a pattern clip's draw on Timeline, the two intervals that end at a block (a pad's press to its sound, an
    // edit to its table's acknowledgement) and the pattern's render time, which only the host timing test emits.
    PADS_OPEN(PerfFamily.PADS),
    PADS_STEP_TOGGLE(PerfFamily.PADS),
    PADS_STEP_PAINT(PerfFamily.PADS),
    PADS_STEP_FRAME(PerfFamily.PADS),
    PADS_FORM_CHANGE(PerfFamily.PADS),
    PADS_KIT_CHANGE(PerfFamily.PADS),
    TIMELINE_PATTERN_CLIP_DRAW(PerfFamily.TIMELINE),
    ENGINE_PAD_TO_SOUND(PerfFamily.ENGINE),
    ENGINE_EDIT_TO_SOUND(PerfFamily.ENGINE),
    ENGINE_PATTERN_RENDER(PerfFamily.ENGINE),
}
