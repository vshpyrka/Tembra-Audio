// The transport renderer (feature 009; contracts/engine-c-abi-v6.md "Renderer rules"; research R2-R4, R6, R7): the
// callback that plays the arrangement. Host commands arrive through triple-buffered snapshots and atomic words;
// every block loads them, applies a pending seek and play/pause, splits itself at the clip boundaries the tempo map
// places inside it, pops each active clip's frames from its source fifo through its track strip into the master bus,
// adds the anchored metronome voice after the bus, advances the clock and publishes the TransportRecord seqlock.
// No allocation, lock, I/O or tracing here (the file is in TEMBRA_RT_SOURCES); every loop is bounded by the block
// size and the arrangement's fixed capacities. Since feature 010 (contracts/engine-c-abi-v7.md "Renderer rules") the
// block also carries the input the device read in the same callback: the renderer measures it for the meter, runs
// the count-in pre-roll (the clock before the start, no clip, the click forced on), begins a take sample-accurately
// at the start, mutes the armed track's clips under the take, mixes the monitor strip after the clips and pushes the
// kept frames into the capture source's fifo. Since feature 013 (contracts/engine-c-abi-v9.md "Renderer rules") the
// block also runs the effects: one rack per track before its strip and the master's between the sum and the master
// gain, over an EffectPool the host fills. Once per render block it takes the newest rack table, the changed settings
// and the tempo; a track whose rack is not in the sound takes the path of revision 8 untouched; a track rings out after
// its clip until its rack is idle; the monitored input joins the armed track before its rack; while stopped only the
// racks working on the input run; a block that holds a value that is not a number leaves as silence. Since feature 014
// (contracts/engine-c-abi-v12.md "Renderer rules" 1 to 12) the block also plays the drums: it takes the newest drum
// table once the arrangement it belongs to is the one it renders, starts the pad taps at its first frame, and gives a
// drum track the sum of its voices as a mono source where another track has a clip; the hits of a playing pattern are
// found per segment from their beats. A project without a drum track takes none of these branches: it renders bit for
// bit as revision 11 did (drums_renderer_test).
#ifndef TEMBRA_TRANSPORT_TRANSPORT_RENDERER_H
#define TEMBRA_TRANSPORT_TRANSPORT_RENDERER_H

#include <array>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <memory>
#include <vector>

#include "automation/automation_host.h"
#include "automation/automation_table.h"
#include "automation/span.h"
#include "automation/strip_automation.h"
#include "capture/capture_source.h"
#include "drums/drum_kits.h"
#include "drums/drum_scheduler.h"
#include "drums/drum_table.h"
#include "drums/drum_triggers.h"
#include "drums/drum_voices.h"
#include "effects/effect_pool.h"
#include "effects/effect_rack.h"
#include "effects/rack_table.h"
#include "metronome/metronome_renderer.h"
#include "metronome/triple_buffer.h"
#include "mixer/master_bus.h"
#include "mixer/mix_meter.h"
#include "mixer/mix_params.h"
#include "mixer/mix_record.h"
#include "mixer/monitor_strip.h"
#include "mixer/track_strip.h"
#include "timeline/arrangement_snapshot.h"
#include "transport/repeat_heads.h"
#include "transport/repeat_rule.h"
#include "transport/repeat_span.h"
#include "transport/tempo_map.h"
#include "transport/transport_clock.h"
#include "transport/transport_record.h"
#include "tuner/seqlock.h"

namespace tembra {

/**
 * The input block of one callback (feature 010, research R2, R3): what the device read right before it pulls the
 * output. [interleaved] is null when no input is open; [frames] may differ from the output block only on a device
 * mismatch (the renderer uses the smaller count). The generations tell the callback that the platform reopened a
 * stream on its own (an output reopen clears monitoring, an input reopen ends a take with INPUT_LOST).
 */
struct InputBlock {
    const float* interleaved = nullptr;
    uint32_t channels = 0;
    uint32_t frames = 0;
    uint32_t shortFrames = 0;
    uint32_t inputGeneration = 0;
    uint32_t outputGeneration = 0;
};

/**
 * Host API (one host thread at a time, serialised by EngineCore's command mutex): the setters publish and never
 * block; play/pause are one command word (the last wins inside a block, like the metronome's); seek returns the
 * request's sequence so the host can tell when the callback has applied it. Priming is never done here: the host
 * primes synchronously while readersActive() is false, and otherwise the callback parks a source it cannot read and
 * the DiskStreamer serves the request (see ClipSource). Pause renders a 5 ms release tail without moving the clock.
 */
class TransportRenderer {
public:
    static constexpr size_t kMaxBlockFrames = 4096;
    static constexpr double kPauseReleaseSeconds = 0.005;

    explicit TransportRenderer(uint32_t rate);

    TransportRenderer(const TransportRenderer&) = delete;
    TransportRenderer& operator=(const TransportRenderer&) = delete;

    // --- Host -----------------------------------------------------------------------------------------------------

    /** Publishes [snapshot] as the next arrangement; the renderer numbers its arrangements for the drum table (rule 1 of revision 12). */
    void setArrangement(const ArrangementSnapshot& snapshot);
    /** The revision-6 table seeds the lock-free parameters (gain and audibility; every pan is kept): feature 012, R4. */
    void setTracks(const TrackTable& tracks) { mixParams_.seed(tracks); }
    void setTempo(const TempoMap& tempo) { tempoSlots_.write(tempo); }
    void setMaster(float gain) { masterTarget_.store(gain, std::memory_order_release); }

    // --- The mixer (feature 012, contracts/engine-c-abi-v8.md): lock-free from any host thread -----------------------

    /** Per-track gain, pan and audibility plus the metering switch; the callback applies a change at its next block. */
    MixParams& mixParams() { return mixParams_; }
    const MixParams& mixParams() const { return mixParams_; }

    /** Clears strip [index]'s clip latch (0..63) or the master's (TEMBRA_MIXER_MASTER_INDEX) at the next publish. */
    void requestClipReset(uint32_t index) { meter_.requestReset(index); }

    // --- The effects (feature 013, contracts/engine-c-abi-v9.md) ------------------------------------------------------

    /**
     * The pool whose racks this renderer runs: 65 racks bound to it, holding nothing. Host thread, before the callback
     * can see the renderer (or while no callback can run). Null, the default, is a renderer without effects: every
     * track takes revision 8's path and no block is checked.
     */
    void setEffects(fx::EffectPool* pool);

    // --- Automation (feature 015, contracts/engine-c-abi-v13.md) -------------------------------------------------------

    /**
     * The host whose tables this renderer takes. Host thread, before the callback can see the renderer (or while no
     * callback can run). Null, the default, is a renderer without automation: every setting is its plain parameter.
     */
    void setAutomation(automation::AutomationHost* host) { automation_ = host; }
    /** The arrangements published so far: what an automation table is stamped with (rule 1). Any host thread. */
    const std::atomic<uint32_t>& arrangementSerial() const { return arrangementSerial_; }
    /** Sudden changes of sounding settings first written more than 48 frames after their place (health counter automation_late). */
    uint32_t automationLate() const { return automationLate_.load(std::memory_order_relaxed); }
    /** The most entries in a table the callback applied since the session started (health counter automation_curves_max). */
    uint32_t automationCurvesMax() const { return automationCurvesMax_.load(std::memory_order_relaxed); }
#ifdef TEMBRA_BUILD_TESTS
    /** Test seam, while no callback runs: the follower of track [target]'s strip, or the master's at TEMBRA_MIXER_MASTER_INDEX. */
    const automation::StripAutomation& followerForTest(uint32_t target) const { return target < TEMBRA_MAX_TRACKS ? followers_[target] : masterFollower_; }
    /** Test seams, while no callback runs: the gain the strip of [track] holds on one side after the last block, and the master's. */
    float stripGainForTest(uint32_t track, bool right = false) const { return right ? strips_[track].currentRightGain() : strips_[track].currentGain(); }
    float masterGainForTest() const { return bus_.currentMaster(); }
    /**
     * Rule 13's seam, while no callback runs: the follower of [target] is held back for the next [frames] samples of
     * its steps (StripAutomation::holdBackForTest), so that a sudden change on the way is written that much late.
     */
    void holdFollowerBackForTest(uint32_t target, uint32_t frames) { (target < TEMBRA_MAX_TRACKS ? followers_[target] : masterFollower_).holdBackForTest(frames); }
#endif

    /** The click voice the transport drives (research R4); set before the callback can see this renderer. */
    void setMetronome(MetronomeRenderer* metronome) { metronome_.store(metronome, std::memory_order_release); }
    void setMetronomeEnabled(bool enabled) { metronomeEnabled_.store(enabled, std::memory_order_release); }

    // --- The drums (feature 014, contracts/engine-c-abi-v12.md) ---------------------------------------------------------

    /**
     * The kit sounds at this renderer's rate (DrumKits::setFor): good for the engine's life, read by the callback slot
     * by slot. Null, the default, is a renderer without sounds: every hit is counted late.
     */
    void setDrumKits(const DrumSampleSet* set) { drumSet_.store(set, std::memory_order_release); }

    /**
     * Publishes [table], which the caller validated (validateDrumTable), or with null a table without drums. It
     * belongs to the arrangement published last, or with [withNextArrangement] to the one the next setArrangement()
     * publishes: the callback applies it in the block in which it renders that arrangement, never earlier (rule 1).
     * One copy of the table; no allocation. Host thread, serialised with setArrangement().
     */
    void setDrums(const tembra_drum_table* table, bool withNextArrangement);

    /**
     * A pad tap for [track]'s [sound] at [level] (1..3): the voice starts at the first frame of the next block,
     * playing or stopped (rule 9). False when 64 taps already wait: the tap is dropped. Any host thread.
     */
    bool triggerDrum(uint32_t track, uint32_t sound, uint32_t level);

    /** The drum state the callback published last (a seqlock copy): the applied table's version, the taps served and the repeat. */
    tembra_drum_state drumState() const { return drumState_.load(); }

    // --- The repeat (feature 014, contracts/engine-c-abi-v12.md "Renderer rules" 13 to 17) ----------------------------

    /**
     * Publishes [rule], which the caller validated (validateRepeatRule), or with null no rule. While the transport
     * plays and the current rule is armed for the span at the playhead the callback holds the new one as pending
     * (rule 16: in place, or with [atSpanEnd] by a jump to its clip's start at the armed rule's next span end);
     * otherwise it is the rule at once. Host thread, serialised with every other setter.
     */
    void setRepeat(const tembra_repeat_rule* rule, bool atSpanEnd);

    /** The rule published last, none before any: what tembra_transport_play arms. Host thread. */
    const RepeatRule& hostRepeat() const { return hostRepeat_; }

    /** The channels to the builder of the repeat's heads (DiskStreamer::setRepeatExchange). */
    RepeatExchange& repeatExchange() { return repeatExchange_; }

    void play() { command_.store(kPlay, std::memory_order_release); }
    void pause() { command_.store(kPause, std::memory_order_release); }
    uint64_t seek(int64_t frame) { return clock_.requestSeek(frame); }

    /**
     * Drops every voice, command, the position and the session's health counters, and resets and empties every rack
     * (the next block takes the pool's table again). Host thread, only while no callback can run (the stream is closed,
     * or the transport is being opened).
     */
    void silence();

    // --- Capture (feature 010) ----------------------------------------------------------------------------------------

    /** The armed input, prepared by the host; null disarms (a running take was ended by the host before). */
    void setCapture(CaptureSource* source) { capture_.store(source, std::memory_order_release); }

    /** The armed track whose clips fall silent under a take and which the monitored input joins before its rack; -1 none. */
    void setArmedTrack(int32_t index) { armedTrack_.store(index, std::memory_order_release); }

    /** Monitoring on or off (a 5 ms fade); the callback clears it itself after an output reopen. */
    void setMonitor(bool enabled) { monitorRequested_.store(enabled ? 1u : 0u, std::memory_order_release); }

    /** What the callback applied last: false after a reopen cleared it. */
    bool monitoring() const { return monitoring_.load(std::memory_order_acquire); }

    /**
     * Starts a take. Stopped with [preRollFrames] > 0: the clock moves to [startFrame] - preRollFrames, the pre-roll
     * runs and capture begins at [startFrame]. Stopped without a pre-roll, or playing: capture begins at the next block
     * (the host primed [startFrame] as it does for play). The host called CaptureSource::beginTake() before.
     */
    void requestRecordStart(int64_t startFrame, int64_t preRollFrames);

    /** Pre-roll only: pauses and restores the position (the host deletes the file). */
    void requestRecordCancel() { recordCommand_.store(kRecordCancel, std::memory_order_seq_cst); }

    /** Ends capture at the next block boundary; playback continues. */
    void requestRecordStop() { recordCommand_.store(kRecordStop, std::memory_order_seq_cst); }

    /** True while the callback is inside render(): the host waits on it before it drains the fifo or frees the source. */
    bool rendering() const { return rendering_.load(std::memory_order_seq_cst); }

    // --- Telemetry (any thread) ----------------------------------------------------------------------------------

    TransportRecord record() const { return record_.load(); }
    uint64_t blocksRendered() const { return blocks_.load(std::memory_order_acquire); }
    bool playing() const { return playing_.load(std::memory_order_acquire); }
    /** True while the callback may pop a clip source (playing, or rendering the release tail of a pause). */
    bool readersActive() const { return readersActive_.load(std::memory_order_acquire); }
    const std::atomic<bool>& readersActiveFlag() const { return readersActive_; }
    bool commandPending() const { return command_.load(std::memory_order_acquire) != kNone; }
    uint64_t pendingSeekSequence() const { return clock_.pendingSeekSequence(); }
    uint64_t appliedSeekSequence() const { return clock_.appliedSeekSequence(); }
    uint32_t starvation() const { return starvation_.load(std::memory_order_relaxed); }
    uint32_t clipsActive() const { return clipsActive_.load(std::memory_order_relaxed); }
    uint32_t sampleRate() const { return rate_; }
    /** The meter record of the last block published while metering was on, or the zeroed one published when it turned off. */
    MixRecord mixRecord() const { return mixRecord_.load(); }
    /** Blocks in which the master clamp engaged since the session started (health counter master_clips; counted whether or not metering is on). */
    uint32_t masterClips() const { return masterClips_.load(std::memory_order_relaxed); }
    /** The meter's measurement calls so far (the test that metering off measures nothing). */
    uint64_t meterMeasureCalls() const { return meter_.measureCalls(); }
    /** Blocks whose output held a value that was not a number and left as silence (health counter broken_output, feature 013). */
    uint32_t brokenOutput() const { return brokenOutput_.load(std::memory_order_relaxed); }
    /** Drum hits that could not begin at their frame since the session started (health counter late_hits, feature 014). */
    uint32_t lateHits() const { return lateHits_.load(std::memory_order_relaxed); }
    /** Wraps of the repeat at which a source had no prepared audio (health counter inexact_passages, feature 014). */
    uint32_t inexactPassages() const { return inexactPassages_.load(std::memory_order_relaxed); }
    /** The largest number of drum voices that sounded in one block since the session started (health counter drum_voices_max). */
    uint32_t drumVoicesMax() const { return drumVoicesMax_.load(std::memory_order_relaxed); }

    // --- Audio thread ----------------------------------------------------------------------------------------------

    /** Renders [frames] interleaved stereo frames, overwriting [interleavedStereo]; larger blocks go in bounded pieces. */
    void render(float* interleavedStereo, uint32_t frames) { render(interleavedStereo, frames, InputBlock{}); }

    /** The duplex form: [input] is the block the device read for this callback (feature 010). */
    void render(float* interleavedStereo, uint32_t frames, const InputBlock& input);

private:
    enum Command : uint32_t { kNone = 0, kPlay = 1, kPause = 2 };
    enum RecordCommand : uint32_t { kRecordNone = 0, kRecordStart = 1, kRecordCancel = 2, kRecordStop = 3 };
    enum class CaptureState { Idle, Armed, PreRoll, Recording };
    static constexpr uint32_t kNoSplit = UINT32_MAX;

    struct RecordRequest {
        uint64_t sequence = 0;
        int64_t start = 0;
        int64_t preRoll = 0;
    };

    /** A wrap made in this block: where in the block, and the beat the click is anchored to there. */
    struct ClickWrap {
        uint32_t offset = 0;
        double beats = 0.0;
    };
    /** A block of n frames holds at most n / 480 + 1 wraps (rule 13). */
    static constexpr size_t kMaxBlockWraps = kMaxBlockFrames / 480 + 2;

    void renderBlock(float* out, uint32_t frames, const InputBlock& input);
    void applyMix(uint32_t trackCount);
    void takeAutomation(const automation::AutomationTable& table);
    void followEntry(const automation::AutomationEntry& entry, const automation::AutomationCurve* curve, const automation::AutomationCurve* old);
    /** Feature 015, rules 3 and 12: the stretch about to be rendered, [still] while the transport stands at [frame]. */
    void beginStretch(int64_t frame, bool still) { stretch_ = automation::Span{frame, tempo_.framesPerBeat(), mixClock_, still}; }
    void stripMono(uint32_t track, uint32_t channels, uint32_t frames);
    void stripStereo(uint32_t track, bool balance, uint32_t frames);
    void runRack(uint32_t target, float* stereo, uint32_t frames);
    /** Rule 13: [late] sudden changes a follower first wrote more than 48 frames after their place join automation_late. */
    void countLate(uint32_t late) {
        if (late != 0) automationLate_.store(automationLate_.load(std::memory_order_relaxed) + late, std::memory_order_relaxed);
    }
    void finishBus(float* out, uint32_t frames);
    void recomputeClipFrames();
    void requestSources(int64_t position);
    /**
     * Renders [frames] frames from [position] on. With [wraps] the repeat's wraps are made on the way (rule 14) and
     * [endPosition] is where the playhead stands after the last frame; without, it is [position] + [frames].
     */
    uint32_t renderPlaying(int64_t position, uint32_t frames, float* out, const InputBlock& input, uint32_t inputOffset, bool wraps, int64_t& endPosition);
    // The repeat (transport_repeat.cpp).
    void prepareRepeat(uint32_t frames, bool moved, bool changed);
    void takeRepeatRule(bool spans);
    bool repeatArmed() const { return span_.exists() && heads_ != nullptr && heads_->startBeats == span_.startBeats; }
    void orderRepeatHeads(bool changed);
    void fillRepeatOrder(RepeatOrder& order, double startBeats, int64_t start, int64_t length, bool changed);
    int64_t wrapRepeat(uint32_t cursor);
    void takeRepeatHeads(const RepeatHeads& heads, int64_t target, uint32_t cursor);
    void releaseRepeatHeads(const RepeatHeads* heads);
    void dropHeadViews();
    void readersDone();
    void fadeClip(float* interleaved, uint32_t channels, int64_t position, uint32_t frames) const;
    uint32_t renderSegment(int64_t position, uint32_t frames, float* out, const float* inputSlice, uint32_t inputChannels, bool clips);
    bool renderInput(float* out, uint32_t frames, const float* inputSlice, uint32_t inputChannels);
    int32_t monitoredTrack(uint32_t trackCount, const float* inputSlice, uint32_t inputChannels) const;
    void prepareRacks();
    void advanceRacks(uint32_t frames);
    void racksAtStart(bool jumped);
    void applyDrumTable(const DrumTable& table);
    void drainDrumTriggers(uint32_t trackCount);
    bool startDrumVoice(uint32_t track, uint32_t sound, uint32_t level, bool audition);
    uint32_t renderDrumTrack(uint32_t track, const DrumEvent* events, uint32_t count, uint32_t frames);
    void releaseDrumVoices();
    void endDrumVoices();
    bool renderStoppedDrums(float* out, uint32_t frames, const float* inputSlice, uint32_t inputChannels);
    void publishDrumState();

    const uint32_t rate_;
    const uint32_t releaseFrames_;

    // Host → callback.
    TripleBuffer<ArrangementSnapshot> arrangementSlots_;
    TripleBuffer<TempoMap> tempoSlots_;
    MixParams mixParams_;  // feature 012: the lock-free gain, pan, audibility and metering switch (research R4)
    std::atomic<float> masterTarget_{1.0f};
    std::atomic<MetronomeRenderer*> metronome_{nullptr};
    std::atomic<bool> metronomeEnabled_{false};
    std::atomic<uint32_t> command_{kNone};
    std::atomic<CaptureSource*> capture_{nullptr};
    std::atomic<int32_t> armedTrack_{-1};
    std::atomic<uint32_t> monitorRequested_{0};  // written by the host, cleared by the callback after an output reopen
    std::atomic<uint32_t> recordCommand_{kRecordNone};
    TripleBuffer<RecordRequest> recordRequests_;
    uint64_t recordSequence_ = 0;  // host-owned

    // Callback → host.
    std::atomic<bool> monitoring_{false};
    std::atomic<bool> rendering_{false};
    std::atomic<bool> playing_{false};
    std::atomic<bool> readersActive_{false};
    std::atomic<uint64_t> blocks_{0};
    std::atomic<uint32_t> starvation_{0};
    std::atomic<uint32_t> clipsActive_{0};
    std::atomic<uint32_t> masterClips_{0};
    Seqlock<TransportRecord> record_;
    Seqlock<MixRecord> mixRecord_;  // feature 012: the meters, one record per block while metering is on (research R6)

    // Callback-owned.
    TransportClock clock_;
    TempoMap tempo_;
    const ArrangementSnapshot* arrangement_ = nullptr;
    uint64_t framesVersion_ = UINT64_MAX;  // the arrangement version the clip frames were computed for
    uint64_t appliedMix_ = UINT64_MAX;     // the MixParams version the strips' targets were set from
    uint32_t appliedMixTracks_ = UINT32_MAX;
    MixMeter meter_;
    bool meteringOn_ = false;
    bool meterPublished_ = false;  // a record went out since metering was last on: one zeroed record follows the switch off
    bool clampThisBlock_ = false;
    float masterApplied_ = 1.0f;
    bool clickRunning_ = false;
    bool releasing_ = false;
    uint32_t releaseRemaining_ = 0;
    std::array<TrackStrip, TEMBRA_MAX_TRACKS> strips_;
    std::array<bool, TEMBRA_MAX_TRACKS> stripSet_{};
    MasterBus bus_;
    std::vector<float> clipScratch_;
    std::vector<float> stripScratch_;
    std::vector<float> clickScratch_;
    std::vector<int64_t> clipStart_;
    std::vector<int64_t> clipEnd_;
    std::vector<int64_t> clipOffset_;  // the source's frame at the clip's start, at clipSpeed_
    std::vector<double> clipSpeed_;
    std::vector<int32_t> activeClip_;

    // Capture (feature 010), callback-owned.
    CaptureState captureState_ = CaptureState::Idle;
    uint64_t appliedRecordSequence_ = 0;
    bool preRolling_ = false;
    int64_t preRollStart_ = 0;        // the transport frame capture begins at
    int64_t preRollReturnFrame_ = 0;  // the position a cancel restores
    int64_t takeStart_ = 0;
    int64_t muteFrom_ = INT64_MAX;    // the armed track's clips are skipped from this frame on
    bool generationsSeen_ = false;
    uint32_t seenInputGeneration_ = 0;
    uint32_t seenOutputGeneration_ = 0;
    MonitorStrip monitor_;  // the input's 5 ms fade; the armed track's strip does the rest (feature 013, rule 3)

    // Effects (feature 013), callback-owned but the pool pointer and the counter.
    fx::EffectPool* effects_ = nullptr;                   // set while the callback cannot see the renderer
    std::array<fx::EffectRack, fx::kRackTargets> racks_;  // the tracks' racks, then the master's
    uint64_t appliedTable_ = UINT64_MAX;                  // the rack table version the racks were given
    std::vector<float> preFader_;                         // rule 1: a track's stereo block before its rack and strip
    std::array<bool, TEMBRA_MAX_TRACKS> balanceLaw_{};    // each track's last law: true after a stereo source
    bool resetOnPlay_ = false;                            // rule 7: a seek arrived while stopped
    bool inputWorking_ = false;                           // rule 7: stopped, and racks work on the monitored input
    int32_t inputTrack_ = -1;                             // the track whose rack does (the master's does with it)
    bool brokenThisBlock_ = false;                        // rule 8
    std::atomic<uint32_t> brokenOutput_{0};

    // Drums (feature 014, contracts/engine-c-abi-v12.md "Renderer rules").
    /** A published table and its place in the row of publishes, so the callback knows one it has not applied yet. */
    struct DrumSlot {
        DrumTable table;
        uint32_t sequence = 0;
    };
    // Host -> callback.
    TripleBuffer<DrumSlot> drumSlots_;
    DrumTriggers drumTriggers_;
    std::atomic<const DrumSampleSet*> drumSet_{nullptr};
    // Host-owned: the arrangements published so far (ArrangementSnapshot::serial). Atomic since feature 015: the
    // automation host reads it under its own mutex, beside the command mutex that writes it.
    std::atomic<uint32_t> arrangementSerial_{0};
    uint32_t drumSequence_ = 0;       // host-owned: the tables published so far
    std::array<std::atomic<uint32_t>, TEMBRA_MAX_TRACKS> hostDrumToken_{};  // the newest table's tokens, for the taps
    // Callback -> host.
    Seqlock<tembra_drum_state> drumState_;
    std::atomic<uint32_t> lateHits_{0};
    std::atomic<uint32_t> inexactPassages_{0};
    std::atomic<uint32_t> drumVoicesMax_{0};
    // Callback-owned.
    DrumTable drumTable_;               // rule 1: the last applied table, the callback's own copy
    uint32_t appliedDrumSequence_ = 0;
    uint64_t drumTracks_ = 0;           // bit t: track t is a drum track in the applied table
    uint64_t drumSounding_ = 0;         // bit t: a voice of track t is in the air
    uint64_t drumWorking_ = 0;          // stopped (rule 10): bit t: track t is worked on for its voices or their ring
    bool drumMasterWorking_ = false;    // stopped: the master's rack is worked on for them
    std::array<DrumVoices, TEMBRA_MAX_TRACKS> drumVoices_;
    DrumScheduler drumScheduler_;
    uint32_t triggersServed_ = 0;
    uint32_t drumVoicesBlock_ = 0;      // the most voices that sounded in one stretch of this block
    tembra_drum_state drumStatePublished_{};

    // The repeat (feature 014, contracts/engine-c-abi-v12.md "Renderer rules" 13 to 17).
    // Host -> callback.
    TripleBuffer<RepeatRule> repeatSlots_;
    uint32_t repeatSequence_ = 0;            // host-owned: the rules published so far
    RepeatRule hostRepeat_;                  // host-owned: the one published last
    // Callback -> host.
    std::atomic<uint32_t> repeatTaken_{0};   // the sequence of the last publish the callback took
    // Both ways, lock-free: the orders out, the heads in, the heads back.
    RepeatExchange repeatExchange_;
    // Callback-owned.
    uint32_t repeatSeen_ = 0;
    RepeatRule rule_;                        // the rule
    RepeatRule pendingRule_;                 // the one that waits beside it (rule 16)
    bool pendingAtSpanEnd_ = false;          // it takes over by the jump whatever its span
    bool jumpReady_ = false;                 // decided in the prologue: the next span end is the jump
    int64_t jumpFrame_ = 0;                  // where to
    RepeatSpan span_;                        // the rule's span at the playhead; none while stopped or during a take
    const RepeatHeads* heads_ = nullptr;         // the heads for span_'s start: with them the rule is armed
    const RepeatHeads* pendingHeads_ = nullptr;  // the heads for the place the pending rule takes over at
    const RepeatHeads* reading_ = nullptr;       // the heads the sources read from since the last wrap
    uint32_t headEpoch_ = 1;                 // the sources' head views are good for one epoch: from a wrap to the next
    uint32_t passes_ = 0;
    bool committed_ = false;                 // the playhead will wrap at wrapEnd_
    int64_t wrapEnd_ = INT64_MAX;
    int64_t fadeOutEnd_ = INT64_MAX;         // clip audio fades out over the 240 frames before this frame
    int64_t fadeInStart_ = INT64_MIN;        // and in over the 240 frames from this one
    int64_t sinceMove_ = INT64_MAX / 2;      // frames rendered since the block that took a seek, a tempo or an arrangement began
    int64_t moveBlock_ = 0;                  // that block's frames
    RepeatOrders orders_;                    // what the builder was asked for last
    RepeatOrder orderScratch_;
    bool ordersDirty_ = false;
    uint32_t orderId_ = 0;
    std::array<ClickWrap, kMaxBlockWraps> clickWraps_{};
    uint32_t clickWrapCount_ = 0;
    int64_t lastWrapFrom_ = 0;               // rule 17: the last wrap
    int64_t lastWrapTo_ = 0;
    int64_t lastWrapOffset_ = 0;             // in this block; valid with wrappedThisBlock_
    bool wrappedThisBlock_ = false;
    int64_t sinceWrap_ = -1;                 // frames rendered since it at this block's first frame; -1: none to tell

    // Automation (feature 015, contracts/engine-c-abi-v13.md "Renderer rules").
    automation::AutomationHost* automation_ = nullptr;  // set while the callback cannot see the renderer
    // Callback -> host.
    std::atomic<uint32_t> automationLate_{0};
    std::atomic<uint32_t> automationCurvesMax_{0};
    // Callback-owned.
    std::unique_ptr<automation::AutomationTable> automationTable_;  // rule 1: the last applied table, the callback's own copy
    std::array<automation::StripAutomation, TEMBRA_MAX_TRACKS> followers_;  // rule 2: each strip's volume and pan entries
    automation::StripAutomation masterFollower_;                            // the master's volume entry: a strip with one side
    automation::Span stretch_;   // the stretch being rendered (rules 3 and 12)
    uint64_t mixClock_ = 0;      // the frames put out before it: a follower that was heard up to here is awake (rule 11)
};

}  // namespace tembra

#endif  // TEMBRA_TRANSPORT_TRANSPORT_RENDERER_H
