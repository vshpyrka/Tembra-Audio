#include "transport/transport_renderer.h"

#include <algorithm>
#include <cmath>
#include <cstring>

#include "tembra_engine.h"
#include "timeline/clip_placement.h"

namespace tembra {

namespace {

/** False when any of [count] samples is not a number or is infinite (renderer rule 8): the exponent bits, all set. */
bool allFinite(const float* samples, size_t count) {
    uint32_t broken = 0;
    for (size_t i = 0; i < count; ++i) {
        uint32_t bits = 0;
        std::memcpy(&bits, &samples[i], sizeof(bits));
        broken |= (bits & 0x7f800000u) == 0x7f800000u ? 1u : 0u;
    }
    return broken == 0;
}

/** [frames] frames of [in] ([channels] interleaved) as interleaved stereo: a mono source on both sides, wider ones by their first pair. */
void toStereo(const float* in, uint32_t channels, float* out, uint32_t frames) {
    if (channels <= 1) {
        for (uint32_t i = 0; i < frames; ++i) {
            out[2 * i] = in[i];
            out[2 * i + 1] = in[i];
        }
        return;
    }
    for (uint32_t i = 0; i < frames; ++i) {
        out[2 * i] = in[i * channels];
        out[2 * i + 1] = in[i * channels + 1];
    }
}

}  // namespace

TransportRenderer::TransportRenderer(uint32_t rate)
    : rate_(rate),
      releaseFrames_(std::max<uint32_t>(1, static_cast<uint32_t>(std::llround(kPauseReleaseSeconds * rate)))),
      bus_(rate),
      clipScratch_(kMaxBlockFrames * ClipSource::kMaxChannels, 0.0f),
      stripScratch_(kMaxBlockFrames * 2, 0.0f),
      clickScratch_(kMaxBlockFrames * 2, 0.0f),
      clipStart_(TEMBRA_MAX_CLIPS, 0),
      clipEnd_(TEMBRA_MAX_CLIPS, 0),
      clipOffset_(TEMBRA_MAX_CLIPS, 0),
      clipSpeed_(TEMBRA_MAX_CLIPS, 1.0),
      activeClip_(TEMBRA_MAX_TRACKS, -1),
      monitor_(rate),
      preFader_(kMaxBlockFrames * 2, 0.0f) {
    tempo_.rate = rate;
    for (TrackStrip& strip : strips_) strip.setRate(rate);
    meter_.setRate(rate);
}

void TransportRenderer::requestRecordStart(int64_t startFrame, int64_t preRollFrames) {
    RecordRequest request;
    request.sequence = ++recordSequence_;
    request.start = startFrame;
    request.preRoll = preRollFrames < 0 ? 0 : preRollFrames;
    recordRequests_.write(request);
    recordCommand_.store(kRecordStart, std::memory_order_seq_cst);
}

// --- Host -------------------------------------------------------------------------------------------------------

void TransportRenderer::setEffects(fx::EffectPool* pool) {
    effects_ = pool;
    for (uint32_t target = 0; target < fx::kRackTargets; ++target) racks_[target].bind(pool, target, rate_);
    appliedTable_ = UINT64_MAX;
}

void TransportRenderer::silence() {
    clock_.playing = false;
    clock_.frame = 0;
    releasing_ = false;
    releaseRemaining_ = 0;
    clickRunning_ = false;
    // A renderer outlives its transport sessions (one per stream rate): the health counters start each one at zero.
    starvation_.store(0, std::memory_order_relaxed);
    clipsActive_.store(0, std::memory_order_relaxed);
    masterClips_.store(0, std::memory_order_relaxed);
    // Feature 012: the mixer's parameters, the meter and its record start over with the session (the arrangement seeds
    // gain and audibility, the session pushes the pans, the sheet turns metering on).
    mixParams_.reset();
    appliedMix_ = UINT64_MAX;
    appliedMixTracks_ = UINT32_MAX;
    // The next session's first arrangement snaps every strip to the stored parameters instead of ramping from the
    // last session's: a pan pushed before the arrangement lands renders at once, with nothing of the old mix in the meters.
    stripSet_.fill(false);
    // Feature 013: every rack is reset and holds nothing; the next block takes the pool's table again (rule 7).
    for (fx::EffectRack& rack : racks_) rack.clear();
    appliedTable_ = UINT64_MAX;
    balanceLaw_.fill(false);
    resetOnPlay_ = false;
    inputWorking_ = false;
    inputTrack_ = -1;
    brokenThisBlock_ = false;
    brokenOutput_.store(0, std::memory_order_relaxed);
    meter_.reset();
    meteringOn_ = false;
    meterPublished_ = false;
    clampThisBlock_ = false;
    mixRecord_.store(MixRecord{});
    command_.store(kNone, std::memory_order_release);
    playing_.store(false, std::memory_order_release);
    readersActive_.store(false, std::memory_order_release);
    captureState_ = CaptureState::Idle;
    preRolling_ = false;
    muteFrom_ = INT64_MAX;
    generationsSeen_ = false;
    monitor_.setEnabled(false);
    monitor_.advance(static_cast<uint32_t>(rate_));
    monitoring_.store(false, std::memory_order_release);
    monitorRequested_.store(0, std::memory_order_release);
    recordCommand_.store(kRecordNone, std::memory_order_release);
}

// --- Audio thread -----------------------------------------------------------------------------------------------

void TransportRenderer::render(float* out, uint32_t frames, const InputBlock& input) {
    rendering_.store(true, std::memory_order_seq_cst);
    for (uint32_t done = 0; done < frames;) {
        const uint32_t chunk = std::min<uint32_t>(frames - done, static_cast<uint32_t>(kMaxBlockFrames));
        InputBlock piece = input;
        if (input.interleaved != nullptr) {
            if (done >= input.frames) {
                piece = InputBlock{};
                piece.inputGeneration = input.inputGeneration;
                piece.outputGeneration = input.outputGeneration;
            } else {
                piece.interleaved = input.interleaved + static_cast<size_t>(done) * input.channels;
                piece.frames = std::min<uint32_t>(chunk, input.frames - done);
                piece.shortFrames = done == 0 ? input.shortFrames : 0;
            }
        }
        renderBlock(out + static_cast<size_t>(done) * 2, chunk, piece);
        done += chunk;
    }
    rendering_.store(false, std::memory_order_seq_cst);
}

void TransportRenderer::applyMix(uint32_t trackCount) {
    // Feature 012 (research R4): the strips' targets come from the lock-free parameter block, read once per changed
    // version; the strip applies the pan law for its source kind and ramps both sides over 10 ms.
    const uint32_t count = std::min<uint32_t>(trackCount, TEMBRA_MAX_TRACKS);
    for (uint32_t t = 0; t < count; ++t) {
        const float gain = mixParams_.gain(t);
        const float pan = mixParams_.pan(t);
        const bool audible = mixParams_.audible(t);
        if (stripSet_[t]) {
            strips_[t].setTarget(gain, pan, audible);
        } else {
            strips_[t].snap(gain, pan, audible);
            stripSet_[t] = true;
        }
    }
    // The monitored input has no strip of its own since feature 013: it joins the armed track before that track's rack
    // and follows the track's fader, pan and audibility through the track's own strip (rule 3).
}

// --- The racks (feature 013, contracts/engine-c-abi-v9.md "Renderer rules") ----------------------------------------

void TransportRenderer::prepareRacks() {
    // Rules 5 and 6, once per render block and never per stretch: one triple-buffer read of the table, the orders
    // handed on only when it changed, then per rack that holds anything its switch, the tempo and one version
    // compare per slot.
    const fx::RackTable& table = effects_->beginBlock();
    if (table.version != appliedTable_) {
        for (uint32_t target = 0; target < fx::kRackTargets; ++target) racks_[target].setOrder(table.racks[target]);
        appliedTable_ = table.version;
    }
    const double framesPerBeat = tempo_.framesPerBeat();
    for (fx::EffectRack& rack : racks_) {
        if (!rack.vacant()) rack.prepare(framesPerBeat);
    }
}

void TransportRenderer::advanceRacks(uint32_t frames) {
    if (effects_ == nullptr) return;
    for (fx::EffectRack& rack : racks_) rack.advance(frames);
}

void TransportRenderer::racksAtStart(bool jumped) {
    // Rule 7: play after the playhead moved while stopped starts every rack clean, but those working on the monitored
    // input, which hold nothing from before the jump and whose ring goes on. Play from the same place resets nothing.
    if (jumped || resetOnPlay_) {
        for (uint32_t target = 0; target < fx::kRackTargets; ++target) {
            if (inputWorking_ && (target == fx::kMasterRack || static_cast<int32_t>(target) == inputTrack_)) continue;
            racks_[target].reset();
        }
    }
    resetOnPlay_ = false;
    inputWorking_ = false;  // playing: every track's rack works by rule 1
    inputTrack_ = -1;
}

int32_t TransportRenderer::monitoredTrack(uint32_t trackCount, const float* inputSlice, uint32_t inputChannels) const {
    if (!monitor_.active() || inputSlice == nullptr || inputChannels == 0) return -1;
    const int32_t armed = armedTrack_.load(std::memory_order_acquire);
    return armed >= 0 && static_cast<uint32_t>(armed) < trackCount ? armed : -1;
}

void TransportRenderer::finishBus(float* out, uint32_t frames) {
    if (effects_ != nullptr) {
        // Rule 4: the master's rack on the summed block, before the master gain and the clamp.
        fx::EffectRack& master = racks_[fx::kMasterRack];
        if (master.sounds()) {
            master.process(bus_.mix(), frames);
        } else {
            master.advance(frames);
        }
        // Rule 8: one check of the block after the last rack. A value that is not a number never reaches the device:
        // the stretch is silenced here, the whole block when it ends, and every rack starts clean.
        if (!allFinite(bus_.mix(), static_cast<size_t>(frames) * 2)) {
            std::memset(bus_.mix(), 0, static_cast<size_t>(frames) * 2 * sizeof(float));
            for (fx::EffectRack& rack : racks_) rack.reset();
            if (meteringOn_) meter_.reset();  // a strip's meter may have measured the broken block
            brokenThisBlock_ = true;
        }
    }
    bus_.finish(out, frames);
    if (bus_.clampEngaged()) clampThisBlock_ = true;
}

bool TransportRenderer::renderInput(float* out, uint32_t frames, const float* inputSlice, uint32_t inputChannels) {
    // Stopped (rule 7): no rack is processed, but the armed track's and the master's while the input is monitored.
    // False when nothing works on the input: the caller writes the silence of revision 8.
    const uint32_t trackCount = std::min<uint32_t>(arrangement_->trackCount, TEMBRA_MAX_TRACKS);
    const int32_t monitored = monitoredTrack(trackCount, inputSlice, inputChannels);
    if (monitored >= 0 && (!inputWorking_ || inputTrack_ != monitored)) {
        // A rack that starts working while stopped is reset first: a pause silences its clips' rings and echoes and
        // the input never meets an old one. One the input leaves is cut here, so it keeps nothing either.
        if (inputWorking_ && inputTrack_ >= 0) racks_[inputTrack_].reset();
        racks_[monitored].reset();
        if (!inputWorking_) racks_[fx::kMasterRack].reset();
        inputWorking_ = true;
        inputTrack_ = monitored;
    }
    if (!inputWorking_) {
        monitor_.advance(frames);
        advanceRacks(frames);
        return false;
    }
    const uint32_t t = static_cast<uint32_t>(inputTrack_);
    bus_.begin(frames);
    if (t < trackCount) {
        std::memset(preFader_.data(), 0, static_cast<size_t>(frames) * 2 * sizeof(float));
        bool balance = balanceLaw_[t];
        if (monitored >= 0) {
            balance = inputChannels > 1;  // nothing else plays on the track: the input's own law
            monitor_.mix(inputSlice, inputChannels, preFader_.data(), frames);
        } else {
            monitor_.advance(frames);  // monitoring stopped: the racks ring out on silence
        }
        balanceLaw_[t] = balance;
        if (racks_[t].sounds()) {
            racks_[t].process(preFader_.data(), frames);
        } else {
            racks_[t].advance(frames);
        }
        strips_[t].processStereo(preFader_.data(), balance, stripScratch_.data(), frames);
        if (meteringOn_) meter_.measureStrip(t, stripScratch_.data(), frames);
        bus_.add(stripScratch_.data(), frames);
    } else {
        monitor_.advance(frames);
    }
    for (uint32_t other = 0; other < TEMBRA_MAX_TRACKS; ++other) {
        if (other != t) racks_[other].advance(frames);
    }
    finishBus(out, frames);
    if (monitored < 0 && (t >= trackCount || racks_[t].idle()) && racks_[fx::kMasterRack].idle()) {
        inputWorking_ = false;  // rung out: from here they stand still
        inputTrack_ = -1;
    }
    return true;
}

void TransportRenderer::recomputeClipFrames() {
    const ArrangementSnapshot& arrangement = *arrangement_;
    const uint32_t count = std::min<uint32_t>(arrangement.clipCount, TEMBRA_MAX_CLIPS);
    for (uint32_t i = 0; i < count; ++i) {
        const ClipPlacement place = placeClip(arrangement.clips[i], tempo_);
        clipStart_[i] = place.start;
        clipEnd_[i] = place.start + place.length;
        clipOffset_[i] = place.offset;
        clipSpeed_[i] = place.speed;
    }
    // Clips are sorted by track then start: a later start on the same track cuts the earlier clip (FR-027).
    for (uint32_t i = 0; i + 1 < count; ++i) {
        if (arrangement.clips[i + 1].track == arrangement.clips[i].track && clipStart_[i + 1] < clipEnd_[i]) {
            clipEnd_[i] = std::max(clipStart_[i], clipStart_[i + 1]);
        }
    }
}

void TransportRenderer::requestSources(int64_t position) {
    // The first frame every source will be asked for from [position] on (the host does the same in planPrime);
    // a source whose fifo does not already hold it is parked and requested now, so the streamer has it ready.
    const ArrangementSnapshot& arrangement = *arrangement_;
    const uint32_t count = std::min<uint32_t>(arrangement.clipCount, TEMBRA_MAX_CLIPS);
    for (uint32_t i = 0; i < count; ++i) {
        if (arrangement.clips[i].source != nullptr) arrangement.clips[i].source->rtNeededAt = INT64_MAX;
    }
    for (uint32_t i = 0; i < count; ++i) {
        const ClipState& clip = arrangement.clips[i];
        if (clip.source == nullptr || clipEnd_[i] <= position) continue;
        const int64_t neededAt = std::max(clipStart_[i], position);
        const int64_t frame = clipOffset_[i] + (neededAt - clipStart_[i]);
        if (neededAt < clip.source->rtNeededAt) {
            clip.source->rtNeededAt = neededAt;
            clip.source->rtNeededFrame = frame;
            clip.source->rtNeededSpeed = clipSpeed_[i];
        }
    }
    for (uint32_t i = 0; i < count; ++i) {
        ClipSource* source = arrangement.clips[i].source;
        if (source == nullptr || source->rtNeededAt == INT64_MAX) continue;
        if (!source->holds(source->rtNeededFrame, source->rtNeededSpeed)) source->park(source->rtNeededFrame, source->rtNeededAt, source->rtNeededSpeed);
        source->rtNeededAt = INT64_MAX;
    }
}

uint32_t TransportRenderer::renderSegment(int64_t position, uint32_t frames, float* out, const float* inputSlice, uint32_t inputChannels, bool clips) {
    const ArrangementSnapshot& arrangement = *arrangement_;
    const uint32_t trackCount = std::min<uint32_t>(arrangement.trackCount, TEMBRA_MAX_TRACKS);
    const uint32_t clipCount = std::min<uint32_t>(arrangement.clipCount, TEMBRA_MAX_CLIPS);
    bus_.begin(frames);
    for (uint32_t t = 0; t < trackCount; ++t) activeClip_[t] = -1;
    if (clips) {
        for (uint32_t i = 0; i < clipCount; ++i) {
            if (clipStart_[i] <= position && position < clipEnd_[i] && arrangement.clips[i].track < trackCount) {
                activeClip_[arrangement.clips[i].track] = static_cast<int32_t>(i);
            }
        }
    }
    // The armed track's clips at or after the take start are being replaced: silent while the take runs (research R11).
    const int32_t armed = armedTrack_.load(std::memory_order_acquire);
    if (armed >= 0 && static_cast<uint32_t>(armed) < trackCount && position >= muteFrom_) activeClip_[armed] = -1;
    // Rule 3 (feature 013): the monitored input joins the armed track before its rack; with no such track only its
    // fade moves on.
    const int32_t monitored = monitoredTrack(trackCount, inputSlice, inputChannels);
    if (monitored < 0) monitor_.advance(frames);
    uint32_t active = 0;
    for (uint32_t t = 0; t < trackCount; ++t) {
        fx::EffectRack& rack = racks_[t];
        const ClipState* clip = nullptr;
        uint32_t i = 0;
        if (activeClip_[t] >= 0) {
            i = static_cast<uint32_t>(activeClip_[t]);
            if (arrangement.clips[i].source != nullptr) clip = &arrangement.clips[i];
        }
        const bool input = static_cast<int32_t>(t) == monitored;
        const bool rackSounds = rack.sounds();
        // Rules 1 and 2: without a clip and without the input the track is worked on only until its rack is idle.
        if (clip == nullptr && !input && (!rackSounds || rack.idle())) {
            strips_[t].advance(frames);
            rack.advance(frames);
            continue;
        }
        uint32_t channels = 1;
        if (clip != nullptr) {
            channels = clip->source->channels();
            const int64_t sourceFrame = clipOffset_[i] + (position - clipStart_[i]);
            if (!clip->source->pop(sourceFrame, frames, clipScratch_.data(), clipSpeed_[i])) starvation_.fetch_add(1, std::memory_order_relaxed);
            ++active;
        }
        if (!rackSounds && !input) {
            // Rule 1: a rack that is empty, or off with its ramp at zero, leaves the track on revision 8's path.
            strips_[t].process(clipScratch_.data(), channels, stripScratch_.data(), frames);
            balanceLaw_[t] = channels > 1;
            rack.advance(frames);
        } else {
            // The clip's frames (or zeros) on a stereo scratch, the input added, the rack in place, then the strip with
            // the law of the track's source: the clip's while one plays, the input's own beside none, and the last
            // one while the track rings out.
            bool balance = balanceLaw_[t];
            if (clip != nullptr) {
                balance = channels > 1;
                toStereo(clipScratch_.data(), channels, preFader_.data(), frames);
            } else {
                std::memset(preFader_.data(), 0, static_cast<size_t>(frames) * 2 * sizeof(float));
                if (input) balance = inputChannels > 1;
            }
            if (input) monitor_.mix(inputSlice, inputChannels, preFader_.data(), frames);
            balanceLaw_[t] = balance;
            if (rackSounds) {
                rack.process(preFader_.data(), frames);
            } else {
                rack.advance(frames);
            }
            strips_[t].processStereo(preFader_.data(), balance, stripScratch_.data(), frames);
        }
        if (meteringOn_) meter_.measureStrip(t, stripScratch_.data(), frames);  // post-rack, post-fader, post-pan
        bus_.add(stripScratch_.data(), frames);
    }
    for (uint32_t t = trackCount; t < TEMBRA_MAX_TRACKS; ++t) racks_[t].advance(frames);
    finishBus(out, frames);
    return active;
}

uint32_t TransportRenderer::renderPlaying(int64_t position, uint32_t frames, float* out, const InputBlock& input, uint32_t inputOffset) {
    const uint32_t clipCount = std::min<uint32_t>(arrangement_->clipCount, TEMBRA_MAX_CLIPS);
    const int64_t end = position + frames;
    uint32_t active = 0;
    for (uint32_t cursor = 0; cursor < frames;) {
        const int64_t a = position + cursor;
        int64_t b = end;
        for (uint32_t i = 0; i < clipCount; ++i) {
            const int64_t s = clipStart_[i];
            const int64_t e = clipEnd_[i];
            if (s > a && s < b) b = s;
            if (e > a && e < b) b = e;
        }
        // The pre-roll ends and the take begins at preRollStart_: a boundary like a clip edge (research R10).
        if (preRolling_ && preRollStart_ > a && preRollStart_ < b) b = preRollStart_;
        if (muteFrom_ != INT64_MAX && muteFrom_ > a && muteFrom_ < b) b = muteFrom_;
        const uint32_t n = static_cast<uint32_t>(b - a);
        const bool clips = !(preRolling_ && a < preRollStart_);
        const uint32_t inputAt = inputOffset + cursor;
        const float* slice = (input.interleaved != nullptr && inputAt + n <= input.frames) ? input.interleaved + static_cast<size_t>(inputAt) * input.channels : nullptr;
        active = std::max(active, renderSegment(a, n, out + static_cast<size_t>(cursor) * 2, slice, input.channels, clips));
        cursor += n;
    }
    return active;
}

void TransportRenderer::renderBlock(float* out, uint32_t frames, const InputBlock& input) {
    const int64_t blockTimeNs = MetronomeRenderer::nowNanos();

    // 1. The newest snapshots.
    const ArrangementSnapshot& arrangement = arrangementSlots_.latest();
    arrangement_ = &arrangement;
    const TempoMap& tempo = tempoSlots_.latest();
    bool tempoChanged = false;
    if (tempo != tempo_) {
        // The playhead stays on its beat, so clips that follow the tempo go on from the same music. A running take and
        // its count-in are counted in frames: they keep them (the app refuses tempo changes then).
        const bool taking = captureState_ == CaptureState::Recording || captureState_ == CaptureState::PreRoll;
        if (!taking && tempo.framesPerBeat() != tempo_.framesPerBeat()) clock_.frame = tempo.beatsToFrame(tempo_.frameToBeats(clock_.frame));
        tempo_ = tempo;
        tempoChanged = true;
    }
    // Feature 012: the mixer's parameters (one version load per block) and the metering switch.
    const uint64_t mixVersion = mixParams_.version();
    if (mixVersion != appliedMix_ || arrangement.trackCount != appliedMixTracks_) {
        applyMix(arrangement.trackCount);
        appliedMix_ = mixVersion;
        appliedMixTracks_ = arrangement.trackCount;
    }
    const bool metering = mixParams_.metering();
    if (metering && !meteringOn_) meter_.reset();  // turned on: the meters start from silence, not from stale history
    meteringOn_ = metering;
    clampThisBlock_ = false;
    if (meteringOn_) meter_.beginBlock(frames);
    // Feature 013: the rack table, the settings and the tempo, once per render block (rules 5 and 6).
    brokenThisBlock_ = false;
    if (effects_ != nullptr) prepareRacks();
    bool clipsMoved = false;
    if (framesVersion_ != arrangement.version || tempoChanged) {
        recomputeClipFrames();
        framesVersion_ = arrangement.version;
        clipsMoved = true;
    }
    const float master = masterTarget_.load(std::memory_order_acquire);
    if (master != masterApplied_) {
        masterApplied_ = master;
        bus_.setMaster(master);
    }

    // 2. A pending seek: the clock moves, a release tail is cut, and the sources are asked for the new position.
    bool anchor = false;
    if (clock_.applyPending()) {
        anchor = true;
        if (!clock_.playing) resetOnPlay_ = true;  // rule 7: the racks start clean at the next play
        if (releasing_) {
            releasing_ = false;
            releaseRemaining_ = 0;
            readersActive_.store(false, std::memory_order_release);
        }
        if (clock_.playing) requestSources(clock_.frame);
    }

    // 3. Play and pause.
    const uint32_t command = command_.exchange(kNone, std::memory_order_acq_rel);
    if (command == kPlay && !clock_.playing) {
        clock_.playing = true;
        releasing_ = false;
        releaseRemaining_ = 0;
        readersActive_.store(true, std::memory_order_release);
        playing_.store(true, std::memory_order_release);
        anchor = true;
        requestSources(clock_.frame);
        racksAtStart(false);
    } else if (command == kPause && clock_.playing) {
        clock_.playing = false;
        playing_.store(false, std::memory_order_release);
        releasing_ = true;
        releaseRemaining_ = releaseFrames_;
    } else if (clipsMoved && clock_.playing) {
        requestSources(clock_.frame);  // a new arrangement or tempo while playing: sources may need new positions
    }

    // 3a. Capture (feature 010): the armed source, the platform's reopens, monitoring and the record commands.
    CaptureSource* capture = capture_.load(std::memory_order_acquire);
    const bool armed = capture != nullptr;
    if (!armed) {
        captureState_ = CaptureState::Idle;
        preRolling_ = false;
        muteFrom_ = INT64_MAX;
        generationsSeen_ = false;
    } else if (captureState_ == CaptureState::Idle) {
        captureState_ = CaptureState::Armed;
        muteFrom_ = INT64_MAX;
        generationsSeen_ = false;
    }
    if (!generationsSeen_) {
        seenInputGeneration_ = input.inputGeneration;
        seenOutputGeneration_ = input.outputGeneration;
        generationsSeen_ = true;
    } else {
        if (input.outputGeneration != seenOutputGeneration_) {
            seenOutputGeneration_ = input.outputGeneration;
            monitorRequested_.store(0, std::memory_order_release);  // the route may be the speaker now (research R12)
        }
        if (input.inputGeneration != seenInputGeneration_) {
            seenInputGeneration_ = input.inputGeneration;
            if (captureState_ == CaptureState::Recording && capture != nullptr) capture->endTake(TEMBRA_TAKE_STOP_INPUT_LOST);
        }
    }
    const bool monitorWanted = armed && monitorRequested_.load(std::memory_order_acquire) != 0;
    monitor_.setEnabled(monitorWanted);
    monitoring_.store(monitorWanted, std::memory_order_release);
    const uint32_t recordCommand = recordCommand_.exchange(kRecordNone, std::memory_order_seq_cst);
    uint32_t keepFrom = kNoSplit;  // the offset within this block where capture begins, when it begins here
    if (recordCommand == kRecordStart && captureState_ == CaptureState::Armed) {
        const RecordRequest& request = recordRequests_.latest();
        appliedRecordSequence_ = request.sequence;
        if (!clock_.playing && request.preRoll > 0) {
            preRollReturnFrame_ = clock_.frame;
            preRollStart_ = request.start;
            clock_.frame = request.start - request.preRoll;
            preRolling_ = true;
            captureState_ = CaptureState::PreRoll;
        } else {
            captureState_ = CaptureState::Recording;
            takeStart_ = clock_.frame;
            muteFrom_ = takeStart_;
            keepFrom = 0;
        }
        if (!clock_.playing) {
            clock_.playing = true;
            releasing_ = false;
            releaseRemaining_ = 0;
            readersActive_.store(true, std::memory_order_release);
            playing_.store(true, std::memory_order_release);
            anchor = true;
            requestSources(preRolling_ ? preRollStart_ : clock_.frame);
            racksAtStart(preRolling_);  // a count-in starts before the playhead: a jump (rule 7)
        }
    } else if (recordCommand == kRecordCancel && captureState_ == CaptureState::PreRoll) {
        clock_.playing = false;
        clock_.frame = preRollReturnFrame_;
        resetOnPlay_ = true;  // the playhead went back to where the count-in began
        preRolling_ = false;
        captureState_ = CaptureState::Armed;
        playing_.store(false, std::memory_order_release);
        readersActive_.store(false, std::memory_order_release);
        releasing_ = false;
        releaseRemaining_ = 0;
    } else if (recordCommand == kRecordStop || recordCommand == kRecordCancel) {
        if (captureState_ == CaptureState::PreRoll) {
            // A stop during the pre-roll is a cancel: nothing was captured.
            clock_.playing = false;
            clock_.frame = preRollReturnFrame_;
            resetOnPlay_ = true;
            preRolling_ = false;
            playing_.store(false, std::memory_order_release);
            readersActive_.store(false, std::memory_order_release);
            releasing_ = false;
            releaseRemaining_ = 0;
        }
        if (captureState_ == CaptureState::Recording || captureState_ == CaptureState::PreRoll) {
            captureState_ = CaptureState::Armed;
            muteFrom_ = INT64_MAX;
        }
    }
    if (captureState_ == CaptureState::Recording && capture != nullptr && capture->engineStopRequested()) {
        captureState_ = CaptureState::Armed;  // the recorder thread (cap, disk, write failure) or the input reopen ended it
        muteFrom_ = INT64_MAX;
    }
    // The pre-roll ends inside this block: the take begins at that offset (sample-accurate, research R10).
    const int64_t blockStart = clock_.frame;
    uint32_t preRollEndsAt = kNoSplit;
    if (captureState_ == CaptureState::PreRoll && clock_.playing) {
        if (preRollStart_ <= blockStart) preRollEndsAt = 0;
        else if (preRollStart_ < blockStart + static_cast<int64_t>(frames)) preRollEndsAt = static_cast<uint32_t>(preRollStart_ - blockStart);
        if (preRollEndsAt != kNoSplit) {
            keepFrom = preRollEndsAt;
            takeStart_ = preRollStart_;
            muteFrom_ = takeStart_;
        }
    }

    // 4. The click: started on play, anchored on play, seek and tempo change, released on pause and when disabled.
    // During the count-in it runs whatever the toggle says (FR-015) and, with the toggle off, stops at the start.
    MetronomeRenderer* metronome = metronome_.load(std::memory_order_acquire);
    const bool clickWanted = metronomeEnabled_.load(std::memory_order_acquire);
    uint32_t clickCut = kNoSplit;
    if (metronome != nullptr) {
        if (clock_.playing && (clickWanted || preRolling_)) {
            if (!clickRunning_) {
                metronome->start();
                clickRunning_ = true;
                anchor = true;
            }
            if (anchor || tempoChanged) metronome->anchor(metronome->framePosition(), tempo_.frameToBeats(clock_.frame));
            if (preRollEndsAt != kNoSplit && !clickWanted) clickCut = preRollEndsAt;
        } else if (clickRunning_) {
            metronome->stop();
            clickRunning_ = false;
        }
    }

    // 5. The mix.
    uint32_t active = 0;
    if (clock_.playing) {
        active = renderPlaying(blockStart, frames, out, input, 0);
        clock_.advance(frames);
    } else if (releasing_) {
        const uint32_t done = releaseFrames_ - releaseRemaining_;
        const uint32_t tail = std::min(frames, releaseRemaining_);
        active = renderPlaying(blockStart + done, tail, out, input, 0);
        for (uint32_t i = 0; i < tail; ++i) {
            const float gain = static_cast<float>(releaseFrames_ - (done + i)) / static_cast<float>(releaseFrames_);
            out[2 * i] *= gain;
            out[2 * i + 1] *= gain;
        }
        if (tail < frames) {
            // The rest of the block is stopped: the monitored input alone, through the racks working on it (the input
            // is heard while stopped, research R12; rule 7), or revision 8's silence through the bus.
            const float* slice = (input.interleaved != nullptr && input.frames >= frames) ? input.interleaved + static_cast<size_t>(tail) * input.channels : nullptr;
            float* rest = out + static_cast<size_t>(tail) * 2;
            if (!renderInput(rest, frames - tail, slice, input.channels)) {
                bus_.begin(frames - tail);
                bus_.finish(rest, frames - tail);
            }
        }
        releaseRemaining_ -= tail;
        if (releaseRemaining_ == 0) {
            releasing_ = false;
            readersActive_.store(false, std::memory_order_release);
        }
    } else {
        const float* slice = (input.interleaved != nullptr && input.frames >= frames) ? input.interleaved : nullptr;
        if (!renderInput(out, frames, slice, input.channels)) std::memset(out, 0, static_cast<size_t>(frames) * 2 * sizeof(float));
    }
    // Rule 8: a block in which a stretch was broken leaves as silence from its first frame, and is counted.
    if (brokenThisBlock_) {
        std::memset(out, 0, static_cast<size_t>(frames) * 2 * sizeof(float));
        brokenOutput_.fetch_add(1, std::memory_order_relaxed);
    }
    if (preRollEndsAt != kNoSplit) {
        preRolling_ = false;
        captureState_ = CaptureState::Recording;
    }
    // 5a. The master after the clamp, before the click (feature 012): the clamp count for the health counters whether or
    // not the sheet is open; the meter's master measurement and latch only while metering is on.
    if (clampThisBlock_) masterClips_.fetch_add(1, std::memory_order_relaxed);
    if (meteringOn_) meter_.measureMaster(out, frames, clampThisBlock_);

    // 6. The click after the bus: never attenuated by the master (research R4). With the toggle off the count-in's
    // click is stopped at the take's start, before the downbeat tick would sound.
    if (metronome != nullptr) {
        if (clickCut != kNoSplit) {
            if (clickCut > 0) metronome->render(clickScratch_.data(), clickCut);
            metronome->stop();
            clickRunning_ = false;
            metronome->render(clickScratch_.data() + static_cast<size_t>(clickCut) * 2, frames - clickCut);
            for (uint32_t i = 0; i < frames * 2; ++i) out[i] += clickScratch_[i];
        } else {
            metronome->render(clickScratch_.data(), frames);
            if (clickRunning_ || metronome->isActive()) {
                for (uint32_t i = 0; i < frames * 2; ++i) out[i] += clickScratch_[i];
            }
        }
    }

    // 6a. Capture: the meter from every block, the kept frames while the take runs (research R5, R8, R9).
    if (capture != nullptr && input.interleaved != nullptr && input.frames > 0) {
        capture->measure(input.interleaved, input.channels, input.frames, input.shortFrames);
        if (captureState_ == CaptureState::Recording && keepFrom != kNoSplit) {
            capture->capture(input.interleaved, input.channels, input.frames, keepFrom);
        } else if (captureState_ == CaptureState::Recording) {
            capture->capture(input.interleaved, input.channels, input.frames, 0);
        }
    }

    // 7. Publish.
    const uint64_t blocks = blocks_.load(std::memory_order_relaxed) + 1;
    TransportRecord record;
    record.frame = blockStart;
    record.playing = clock_.playing ? 1u : 0u;
    record.rate = rate_;
    record.blockTimeNs = blockTimeNs;
    record.framesPerBeat = tempo_.framesPerBeat();
    record.seekSequence = clock_.appliedSeekSequence();
    record.blocks = blocks;
    record.recording = captureState_ == CaptureState::Recording ? 1u : 0u;
    record.preRoll = captureState_ == CaptureState::PreRoll ? 1u : 0u;
    if (captureState_ == CaptureState::PreRoll && record.framesPerBeat > 0.0) {
        record.countInBeatsLeft = static_cast<int32_t>(std::ceil(static_cast<double>(preRollStart_ - blockStart) / record.framesPerBeat - 1e-9));
        if (record.countInBeatsLeft < 1) record.countInBeatsLeft = 1;
    }
    record.takeStartFrame = takeStart_;
    record_.store(record);
    if (capture != nullptr) {
        capture->publish(true, captureState_ == CaptureState::Recording, captureState_ == CaptureState::PreRoll, monitorWanted, takeStart_, blocks);
    }
    // Feature 012: one meter record per block while metering is on; one zeroed record when it turns off.
    if (meteringOn_) {
        meter_.publish(mixRecord_, blocks, arrangement.trackCount);
        meterPublished_ = true;
    } else if (meterPublished_) {
        meter_.publishSilent(mixRecord_, blocks);
        meterPublished_ = false;
    }
    // Feature 013, rule 9: the watched effects' readings, once per render block, after the mix.
    if (effects_ != nullptr) effects_->endBlock(blocks);
    clipsActive_.store(active, std::memory_order_relaxed);
    blocks_.fetch_add(1, std::memory_order_acq_rel);
}

}  // namespace tembra
