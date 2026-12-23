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
      preFader_(kMaxBlockFrames * 2, 0.0f),
      automationTable_(std::make_unique<automation::AutomationTable>()) {
    tempo_.rate = rate;
    for (TrackStrip& strip : strips_) strip.setRate(rate);
    meter_.setRate(rate);
    for (DrumVoices& voices : drumVoices_) voices.setRate(rate);
    for (automation::StripAutomation& follower : followers_) follower.setRate(rate);
    masterFollower_.setRate(rate);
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

void TransportRenderer::setArrangement(const ArrangementSnapshot& snapshot) {
    // Every arrangement is numbered as it is published: a drum table names the one it belongs to (feature 014, rule 1).
    const uint32_t serial = arrangementSerial_.load(std::memory_order_relaxed) + 1;
    arrangementSerial_.store(serial, std::memory_order_release);
    arrangementSlots_.writeInPlace([&snapshot, serial](ArrangementSnapshot& slot) {
        slot = snapshot;
        slot.serial = serial;
    });
}

void TransportRenderer::setDrums(const tembra_drum_table* table, bool withNextArrangement) {
    const uint32_t serial = arrangementSerial_.load(std::memory_order_relaxed) + (withNextArrangement ? 1u : 0u);
    const uint32_t sequence = ++drumSequence_;
    drumSlots_.writeInPlace([table, serial, sequence](DrumSlot& slot) {
        if (table != nullptr) {
            slot.table.fill(*table, serial);
        } else {
            slot.table.clear(serial);
        }
        slot.sequence = sequence;
    });
    // What a tap sent from now on is meant for: the track that this table has at its index.
    for (uint32_t t = 0; t < TEMBRA_MAX_TRACKS; ++t) {
        hostDrumToken_[t].store(table != nullptr ? table->tracks[t].token : 0u, std::memory_order_relaxed);
    }
}

bool TransportRenderer::triggerDrum(uint32_t track, uint32_t sound, uint32_t level) {
    if (track >= TEMBRA_MAX_TRACKS || sound >= TEMBRA_DRUM_SOUNDS || level < TEMBRA_DRUM_SOFT || level > TEMBRA_DRUM_ACCENT) return false;
    DrumTrigger tap;
    tap.track = track;
    tap.token = hostDrumToken_[track].load(std::memory_order_relaxed);
    tap.sound = static_cast<uint8_t>(sound);
    tap.level = static_cast<uint8_t>(level);
    return drumTriggers_.push(tap);
}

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
    // Feature 015: a session starts without automation. No entry, no follower, no effect that follows a curve.
    if (effects_ != nullptr) effects_->releaseFeeds();
    for (automation::StripAutomation& follower : followers_) follower.reset();
    masterFollower_.reset();
    mixClock_ = 0;
    stretch_ = automation::Span{};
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
    // Feature 014: a session starts without drums. No table (published and applied, so the next block finds nothing
    // new), no voice, no tap, the state and the counters at zero; the kits stay.
    const uint32_t serial = arrangementSerial_.load(std::memory_order_relaxed);
    const uint32_t sequence = ++drumSequence_;
    drumSlots_.writeInPlace([serial, sequence](DrumSlot& slot) {
        slot.table.clear(serial);
        slot.sequence = sequence;
    });
    drumTable_.clear(serial);
    appliedDrumSequence_ = sequence;
    for (std::atomic<uint32_t>& token : hostDrumToken_) token.store(0u, std::memory_order_relaxed);
    for (DrumVoices& voices : drumVoices_) {
        voices.endAll();
        voices.drop();
    }
    drumScheduler_.clear();
    drumTriggers_.reset();
    drumTracks_ = 0;
    drumSounding_ = 0;
    drumWorking_ = 0;
    drumMasterWorking_ = false;
    triggersServed_ = 0;
    drumVoicesBlock_ = 0;
    drumStatePublished_ = tembra_drum_state{};
    drumState_.store(drumStatePublished_);
    lateHits_.store(0, std::memory_order_relaxed);
    inexactPassages_.store(0, std::memory_order_relaxed);
    drumVoicesMax_.store(0, std::memory_order_relaxed);
    // The repeat: a session starts without a rule (published and taken, so the next block finds nothing new). The heads
    // are the streamer's to free, which has stopped: nothing is given back, the exchange only forgets them, and no
    // source's view of one outlives the epoch.
    hostRepeat_ = RepeatRule::none(++repeatSequence_);
    repeatSlots_.write(hostRepeat_);
    repeatSeen_ = hostRepeat_.sequence;
    repeatTaken_.store(hostRepeat_.sequence, std::memory_order_release);
    rule_ = RepeatRule{};
    pendingRule_ = RepeatRule{};
    pendingAtSpanEnd_ = false;
    jumpReady_ = false;
    span_ = RepeatSpan{};
    heads_ = nullptr;
    pendingHeads_ = nullptr;
    reading_ = nullptr;
    if (++headEpoch_ == 0) headEpoch_ = 1;
    passes_ = 0;
    committed_ = false;
    wrapEnd_ = INT64_MAX;
    fadeOutEnd_ = INT64_MAX;
    fadeInStart_ = INT64_MIN;
    sinceMove_ = INT64_MAX / 2;
    moveBlock_ = 0;
    orders_ = RepeatOrders{};
    ordersDirty_ = false;
    repeatExchange_.clear();
    clickWrapCount_ = 0;
    wrappedThisBlock_ = false;
    sinceWrap_ = -1;
    // Feature 015: a session starts without automation. The host opens with an empty table numbered 0, which is the
    // one this renderer holds from here on; the counters start at zero.
    automationTable_->clear();
    automationLate_.store(0, std::memory_order_relaxed);
    automationCurvesMax_.store(0, std::memory_order_relaxed);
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
        if (stripSet_[t] && followers_[t].follows()) {
            // Feature 015, rule 2: the plain parameters go on being stored behind the strip's curves. Its follower
            // gives the strip what is heard of them (the fader or the pan without an entry, the audibility).
            followers_[t].setPlain(gain, pan, audible);
        } else if (stripSet_[t]) {
            strips_[t].setTarget(gain, pan, audible);
        } else {
            strips_[t].snap(gain, pan, audible);
            stripSet_[t] = true;
            if (followers_[t].follows()) followers_[t].setPlain(gain, pan, audible);
        }
    }
    // The monitored input has no strip of its own since feature 013: it joins the armed track before that track's rack
    // and follows the track's fader, pan and audibility through the track's own strip (rule 3).
}

// --- Automation (feature 015, contracts/engine-c-abi-v13.md "Renderer rules") ---------------------------------------

void TransportRenderer::takeAutomation(const automation::AutomationTable& table) {
    // Rule 1: the old and the new entries walked together. Both are sorted by setting, so one pass finds every
    // setting whose entry is new, gone or another object; an old entry's pointer is compared and never followed. The
    // walk is as long as the two tables, not as a curve, and runs once per table.
    const automation::AutomationTable& old = *automationTable_;
    const bool masterFollowed = masterFollower_.follows();
    uint64_t followed = 0;
    for (uint32_t t = 0; t < TEMBRA_MAX_TRACKS; ++t) {
        if (followers_[t].follows()) followed |= uint64_t{1} << t;
    }
    uint32_t i = 0;
    uint32_t j = 0;
    while (i < old.count || j < table.count) {
        const uint64_t was = i < old.count ? old.entries[i].key() : UINT64_MAX;
        const uint64_t is = j < table.count ? table.entries[j].key() : UINT64_MAX;
        if (was < is) {
            followEntry(old.entries[i], nullptr, old.entries[i].curve);  // gone
            ++i;
        } else if (is < was) {
            followEntry(table.entries[j], table.entries[j].curve, nullptr);  // new
            ++j;
        } else {
            followEntry(table.entries[j], table.entries[j].curve, old.entries[i].curve);  // the same object, or another
            ++i;
            ++j;
        }
    }
    // Rule 2: a strip that begins to follow is told the plain parameters that stay behind its curves; one whose last
    // entry went returns to them as a setter's change does, in 10 ms from wherever its curves left it.
    for (uint32_t t = 0; t < TEMBRA_MAX_TRACKS; ++t) {
        const bool before = ((followed >> t) & 1u) != 0;
        const bool now = followers_[t].follows();
        if (!before && !now) continue;
        const float gain = mixParams_.gain(t);
        const float pan = mixParams_.pan(t);
        const bool audible = mixParams_.audible(t);
        if (now) {
            followers_[t].setPlain(gain, pan, audible);
        } else if (stripSet_[t]) {
            strips_[t].setTarget(gain, pan, audible);
        }
    }
    if (masterFollower_.follows()) {
        masterFollower_.setPlain(masterApplied_, 0.0f, true);
    } else if (masterFollowed) {
        bus_.setMaster(masterApplied_);
    }
    // The callback's own copy, then the word to the host that it follows this table and holds no pointer of an older
    // one, and the most entries a table had.
    automationTable_->copyFrom(table);
    if (table.count > automationCurvesMax_.load(std::memory_order_relaxed)) automationCurvesMax_.store(table.count, std::memory_order_relaxed);
    automation_->applied(table.sequence, table.count);
}

void TransportRenderer::followEntry(const automation::AutomationEntry& entry, const automation::AutomationCurve* curve, const automation::AutomationCurve* old) {
    // [curve] is the setting's entry in the table being taken (null: it has none any more), [old] the one it had.
    if (entry.kind == TEMBRA_AUTOMATION_EFFECT) {
        if (effects_ == nullptr) return;
        const uint32_t index = fx::EffectPool::slotOf(entry.effect);
        if (index >= fx::EffectPool::kSlots) return;
        automation::EffectFeed& feed = effects_->slot(index).feed;
        if (curve == nullptr) {
            feed.clear(entry.param, old);  // only if the slot's feed still holds that entry
        } else if (effects_->resolve(entry.effect) == static_cast<int32_t>(index)) {
            // Rule 2: a handle that is unknown or stale is passed over. One that lives is given its entry, also when
            // the entry is the same object as before: its effect may have been made since.
            feed.setRate(rate_);
            feed.set(entry.effect, entry.param, curve);
        }
        return;
    }
    if (curve == old) return;  // the same object: nothing changed for a strip
    automation::StripAutomation& follower = entry.target < TEMBRA_MAX_TRACKS ? followers_[entry.target] : masterFollower_;
    if (entry.kind == TEMBRA_AUTOMATION_VOLUME) {
        follower.setVolume(curve);
    } else if (entry.kind == TEMBRA_AUTOMATION_PAN && entry.target < TEMBRA_MAX_TRACKS) {
        follower.setPan(curve);
    }
}

// --- The strips and the racks beside automation (feature 015, rules 2, 10, 11 and 15) ------------------------------------
// A strip, a rack or the master without an entry takes the call it always took: the paths below differ from revision
// 12's only behind "this target has an entry".

void TransportRenderer::stripMono(uint32_t track, uint32_t channels, uint32_t frames) {
    automation::StripAutomation& follower = followers_[track];
    if (follower.follows()) {
        strips_[track].process(clipScratch_.data(), channels, stripScratch_.data(), frames, follower, stretch_);
        countLate(follower.takeLate());  // rule 13
    } else {
        strips_[track].process(clipScratch_.data(), channels, stripScratch_.data(), frames);
        follower.passed(stretch_.clock + frames);  // heard: an entry that arrives now finds a strip that is awake (rule 11)
    }
}

void TransportRenderer::stripStereo(uint32_t track, bool balance, uint32_t frames) {
    automation::StripAutomation& follower = followers_[track];
    if (follower.follows()) {
        strips_[track].processStereo(preFader_.data(), balance, stripScratch_.data(), frames, follower, stretch_);
        countLate(follower.takeLate());
    } else {
        strips_[track].processStereo(preFader_.data(), balance, stripScratch_.data(), frames);
        follower.passed(stretch_.clock + frames);
    }
}

void TransportRenderer::runRack(uint32_t target, float* stereo, uint32_t frames) {
    // Rule 10: a rack whose target has entries is told which stretch its frames are; its effects' feeds take the place
    // of each call's first frame from it.
    if (automationTable_->counts[target] != 0) {
        racks_[target].process(stereo, frames, stretch_);
        countLate(racks_[target].takeLate());  // rule 13: what its effects' feeds counted in these frames
    } else {
        racks_[target].process(stereo, frames);
    }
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
            // Feature 014: nor those working on a drum track's voices while stopped, for the same reason.
            if (target == fx::kMasterRack ? drumMasterWorking_ : ((drumWorking_ >> target) & 1u) != 0) continue;
            racks_[target].reset();
        }
    }
    resetOnPlay_ = false;
    inputWorking_ = false;  // playing: every track's rack works by rule 1
    inputTrack_ = -1;
    drumWorking_ = 0;
    drumMasterWorking_ = false;
}

// --- The drums (feature 014, contracts/engine-c-abi-v12.md "Renderer rules") ----------------------------------------

void TransportRenderer::applyDrumTable(const DrumTable& table) {
    // Rule 1: the one copy of the table, then per index the track's identity and its sounds' settings.
    drumTable_ = table;
    uint64_t tracks = 0;
    for (uint32_t t = 0; t < TEMBRA_MAX_TRACKS; ++t) {
        DrumVoices& voices = drumVoices_[t];
        const tembra_drum_track& track = drumTable_.tracks[t];
        const uint64_t bit = uint64_t{1} << t;
        if (track.is_drum == 0) {
            // No drum track at this index any more: what rang there ends with the table, as a clip that an
            // arrangement no longer holds ends with the arrangement.
            if (voices.held()) {
                voices.endAll();
                voices.drop();
                drumSounding_ &= ~bit;
            }
            continue;
        }
        tracks |= bit;
        if (!voices.holds(track.token)) {
            voices.releaseAll();  // another track's voices: 3 ms
            voices.take(track.token);
        }
        voices.setSettings(track.gains, track.audible_mask);  // rule 7: targets, each ramped over 10 ms
    }
    drumTracks_ = tracks;
}

bool TransportRenderer::startDrumVoice(uint32_t track, uint32_t sound, uint32_t level, bool audition) {
    // Rules 5 and 8: the sample of the track's kit as it is now, from the set of this stream's rate. A sound that is
    // not loaded yet cannot begin: counted late (rule 12).
    const DrumSampleSet* set = drumSet_.load(std::memory_order_acquire);
    const DrumSample* sample = set != nullptr ? set->sample(drumTable_.tracks[track].kit, sound) : nullptr;
    if (sample == nullptr || sample->pcm.empty()) {
        lateHits_.fetch_add(1, std::memory_order_relaxed);
        return false;
    }
    drumVoices_[track].start(sound, level, sample->pcm.data(), static_cast<uint32_t>(sample->pcm.size()), audition);
    drumSounding_ |= uint64_t{1} << track;
    return true;
}

void TransportRenderer::drainDrumTriggers(uint32_t trackCount) {
    // Rule 9: every tap that waits starts at this block's first frame, heard whatever its sound's mute. A tap for an
    // index that holds no drum track, or another one than the tap was sent for, is dropped. At most 64 a block.
    DrumTrigger tap;
    for (uint32_t n = 0; n < DrumTriggers::kCapacity && drumTriggers_.pop(tap); ++n) {
        if (tap.track >= trackCount || !drumTable_.isDrum(tap.track) || drumTable_.tracks[tap.track].token != tap.token) continue;
        if (tap.sound >= TEMBRA_DRUM_SOUNDS) continue;
        if (startDrumVoice(tap.track, tap.sound, tap.level, true)) ++triggersServed_;
    }
}

uint32_t TransportRenderer::renderDrumTrack(uint32_t track, const DrumEvent* events, uint32_t count, uint32_t frames) {
    // Rule 2: the track's voices as one mono channel in clipScratch_, each hit started at its own frame. Answers the
    // most voices that sounded at once.
    DrumVoices& voices = drumVoices_[track];
    float* mono = clipScratch_.data();
    uint32_t most = 0;
    uint32_t cursor = 0;
    for (uint32_t e = 0; e < count; ++e) {
        const uint32_t at = std::min(static_cast<uint32_t>(events[e].offset), frames);
        if (at > cursor) {
            most = std::max(most, voices.render(mono + cursor, at - cursor));
            cursor = at;
        }
        startDrumVoice(track, events[e].sound, events[e].level, false);
    }
    if (cursor < frames) most = std::max(most, voices.render(mono + cursor, frames - cursor));
    if (!voices.active()) drumSounding_ &= ~(uint64_t{1} << track);
    return most;
}

void TransportRenderer::releaseDrumVoices() {
    if (drumSounding_ == 0) return;
    for (uint32_t t = 0; t < TEMBRA_MAX_TRACKS; ++t) {
        if (((drumSounding_ >> t) & 1u) != 0) drumVoices_[t].releaseAll();
    }
}

void TransportRenderer::endDrumVoices() {
    if (drumSounding_ == 0) return;
    for (uint32_t t = 0; t < TEMBRA_MAX_TRACKS; ++t) {
        if (((drumSounding_ >> t) & 1u) != 0) drumVoices_[t].endAll();
    }
    drumSounding_ = 0;
}

void TransportRenderer::publishDrumState() {
    if (drumVoicesBlock_ > drumVoicesMax_.load(std::memory_order_relaxed)) drumVoicesMax_.store(drumVoicesBlock_, std::memory_order_relaxed);
    // Rules 13 to 16: the span the playhead is in, whether its end will wrap, and the wraps made since the rule was set.
    const uint32_t armed = committed_ ? 1u : 0u;
    const double spanStart = span_.exists() ? span_.startBeats : 0.0;
    const double spanEnd = span_.exists() ? span_.endBeats : 0.0;
    tembra_drum_state& published = drumStatePublished_;
    if (drumTable_.version != published.table_version || triggersServed_ != published.triggers_served || armed != published.repeat_armed ||
        passes_ != published.passes || spanStart != published.span_start_beats || spanEnd != published.span_end_beats) {
        published.table_version = drumTable_.version;
        published.triggers_served = triggersServed_;
        published.repeat_armed = armed;
        published.passes = passes_;
        published.span_start_beats = spanStart;
        published.span_end_beats = spanEnd;
        drumState_.store(published);
    }
}

bool TransportRenderer::renderStoppedDrums(float* out, uint32_t frames, const float* inputSlice, uint32_t inputChannels) {
    // Rule 10: stopped, a drum track with a sounding voice is worked on as the armed track is for the monitored
    // input (013, rule 7). Its rack and the master's are reset as they start, process the voices and ring out on
    // silence; every other rack stands still, so a tap never lets out what a paused track holds. The monitored input
    // goes on beside them exactly as renderInput renders it.
    const uint32_t trackCount = std::min<uint32_t>(arrangement_->trackCount, TEMBRA_MAX_TRACKS);
    const int32_t monitored = monitoredTrack(trackCount, inputSlice, inputChannels);
    const bool masterWorked = inputWorking_ || drumMasterWorking_;
    beginStretch(clock_.frame, true);  // feature 015, rule 12: every follower rests at the stopped playhead's place
    if (monitored >= 0 && (!inputWorking_ || inputTrack_ != monitored)) {
        if (inputWorking_ && inputTrack_ >= 0 && ((drumWorking_ >> inputTrack_) & 1u) == 0) racks_[inputTrack_].reset();
        if (((drumWorking_ >> monitored) & 1u) == 0) racks_[monitored].reset();
        inputWorking_ = true;
        inputTrack_ = monitored;
    }
    const uint64_t starting = drumSounding_ & ~drumWorking_;
    if (starting != 0) {
        for (uint32_t t = 0; t < trackCount; ++t) {
            if (((starting >> t) & 1u) != 0 && !(inputWorking_ && inputTrack_ == static_cast<int32_t>(t))) racks_[t].reset();
        }
        drumWorking_ |= starting;
    }
    if (!masterWorked) racks_[fx::kMasterRack].reset();
    drumMasterWorking_ = true;

    bus_.begin(frames);
    if (monitored < 0) monitor_.advance(frames);
    uint32_t sounding = 0;
    for (uint32_t t = 0; t < TEMBRA_MAX_TRACKS; ++t) {
        fx::EffectRack& rack = racks_[t];
        const uint64_t bit = uint64_t{1} << t;
        const bool inputHere = inputWorking_ && inputTrack_ == static_cast<int32_t>(t);
        if (t >= trackCount || ((drumWorking_ & bit) == 0 && !inputHere)) {
            rack.advance(frames);
            continue;
        }
        const bool input = static_cast<int32_t>(t) == monitored;
        const bool voices = (drumSounding_ & bit) != 0;
        const bool rackSounds = rack.sounds();
        if (voices) sounding += renderDrumTrack(t, nullptr, 0, frames);
        if (voices && !rackSounds && !input) {
            stripMono(t, 1, frames);  // the path of a mono clip
            balanceLaw_[t] = false;
            rack.advance(frames);
        } else {
            bool balance = balanceLaw_[t];
            if (voices) {
                balance = false;
                toStereo(clipScratch_.data(), 1, preFader_.data(), frames);
            } else {
                std::memset(preFader_.data(), 0, static_cast<size_t>(frames) * 2 * sizeof(float));
                if (input) balance = inputChannels > 1;
            }
            if (input) monitor_.mix(inputSlice, inputChannels, preFader_.data(), frames);
            balanceLaw_[t] = balance;
            if (rackSounds) {
                runRack(t, preFader_.data(), frames);
            } else {
                rack.advance(frames);
            }
            stripStereo(t, balance, frames);
        }
        if (meteringOn_) meter_.measureStrip(t, stripScratch_.data(), frames);
        bus_.add(stripScratch_.data(), frames);
    }
    finishBus(out, frames);
    mixClock_ += frames;
    if (sounding > drumVoicesBlock_) drumVoicesBlock_ = sounding;

    // Who is done: a drum track when its last voice ended and its rack rang out, the input's track as in renderInput,
    // and the master's rack when nothing feeds it and it holds nothing. From there the stopped path is the plain one.
    for (uint32_t t = 0; t < TEMBRA_MAX_TRACKS; ++t) {
        const uint64_t bit = uint64_t{1} << t;
        if ((drumWorking_ & bit) != 0 && (drumSounding_ & bit) == 0 && (t >= trackCount || racks_[t].idle())) drumWorking_ &= ~bit;
    }
    const bool masterIdle = racks_[fx::kMasterRack].idle();
    if (inputWorking_ && monitored < 0 && masterIdle && (inputTrack_ < 0 || static_cast<uint32_t>(inputTrack_) >= trackCount || racks_[inputTrack_].idle())) {
        inputWorking_ = false;
        inputTrack_ = -1;
    }
    if (drumWorking_ == 0 && drumSounding_ == 0 && (masterIdle || inputWorking_)) drumMasterWorking_ = false;
    return true;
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
            runRack(fx::kMasterRack, bus_.mix(), frames);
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
    if (masterFollower_.follows()) {
        // Feature 015, rule 7: the master is a strip with one side, and its volume entry moves its gain.
        bus_.finish(out, frames, masterFollower_, stretch_);
        countLate(masterFollower_.takeLate());
    } else {
        bus_.finish(out, frames);
        masterFollower_.passed(stretch_.clock + frames);
    }
    if (bus_.clampEngaged()) clampThisBlock_ = true;
}

bool TransportRenderer::renderInput(float* out, uint32_t frames, const float* inputSlice, uint32_t inputChannels) {
    // Stopped (rule 7): no rack is processed, but the armed track's and the master's while the input is monitored.
    // False when nothing works on the input: the caller writes the silence of revision 8.
    // Feature 014, rule 10: with a drum voice in the air, or a rack still ringing from one, the drums' stopped path.
    if (drumSounding_ != 0 || drumWorking_ != 0 || drumMasterWorking_) return renderStoppedDrums(out, frames, inputSlice, inputChannels);
    beginStretch(clock_.frame, true);  // feature 015, rule 12: every follower rests at the stopped playhead's place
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
        mixClock_ += frames;  // feature 015: nothing was heard in these frames, and every follower is asleep after them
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
            runRack(t, preFader_.data(), frames);
        } else {
            racks_[t].advance(frames);
        }
        stripStereo(t, balance, frames);
        if (meteringOn_) meter_.measureStrip(t, stripScratch_.data(), frames);
        bus_.add(stripScratch_.data(), frames);
    } else {
        monitor_.advance(frames);
    }
    for (uint32_t other = 0; other < TEMBRA_MAX_TRACKS; ++other) {
        if (other != t) racks_[other].advance(frames);
    }
    finishBus(out, frames);
    mixClock_ += frames;
    if (monitored < 0 && (t >= trackCount || racks_[t].idle()) && racks_[fx::kMasterRack].idle()) {
        inputWorking_ = false;  // rung out: from here they stand still
        inputTrack_ = -1;
    }
    return true;
}

void TransportRenderer::recomputeClipFrames() {
    // The arithmetic is shared with the host, which computes the same frames for the repeat's heads (feature 014).
    computeClipFrames(*arrangement_, tempo_, clipStart_.data(), clipEnd_.data(), clipOffset_.data(), clipSpeed_.data());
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
        // A frame inside the head a source reads since the last wrap is held too: an edit elsewhere leaves it playing.
        if (!source->holds(source->rtNeededFrame, source->rtNeededSpeed, headEpoch_)) source->park(source->rtNeededFrame, source->rtNeededAt, source->rtNeededSpeed);
        source->rtNeededAt = INT64_MAX;
    }
}

uint32_t TransportRenderer::renderSegment(int64_t position, uint32_t frames, float* out, const float* inputSlice, uint32_t inputChannels, bool clips) {
    const ArrangementSnapshot& arrangement = *arrangement_;
    const uint32_t trackCount = std::min<uint32_t>(arrangement.trackCount, TEMBRA_MAX_TRACKS);
    const uint32_t clipCount = std::min<uint32_t>(arrangement.clipCount, TEMBRA_MAX_CLIPS);
    beginStretch(position, false);  // feature 015, rule 3: the place of a frame of this stretch is the frame over the frames per beat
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
    // Feature 014, rules 3 and 4: the hits of this stretch, for every drum track at once. None while the transport is
    // stopped or counts in, and a project without a pattern clip never asks.
    const bool hits = clips && drumTable_.clipCount != 0;
    if (hits) {
        drumScheduler_.collect(drumTable_, tempo_, position, position + static_cast<int64_t>(frames));
        if (drumScheduler_.dropped() != 0) lateHits_.fetch_add(drumScheduler_.dropped(), std::memory_order_relaxed);
    }
    uint32_t drumVoices = 0;
    uint32_t active = 0;
    for (uint32_t t = 0; t < trackCount; ++t) {
        fx::EffectRack& rack = racks_[t];
        const ClipState* clip = nullptr;
        uint32_t i = 0;
        if (activeClip_[t] >= 0) {
            i = static_cast<uint32_t>(activeClip_[t]);
            if (arrangement.clips[i].source != nullptr) clip = &arrangement.clips[i];
        }
        // Rule 2 of revision 12: a drum track takes its frames from its voices instead of a clip, when one sounds or a
        // hit begins in this stretch.
        uint32_t hitCount = 0;
        bool drumSource = false;
        if (((drumTracks_ >> t) & 1u) != 0) {
            clip = nullptr;
            hitCount = hits ? drumScheduler_.count(t) : 0;
            drumSource = hitCount != 0 || ((drumSounding_ >> t) & 1u) != 0;
        }
        const bool input = static_cast<int32_t>(t) == monitored;
        const bool rackSounds = rack.sounds();
        // Rules 1 and 2: without a clip and without the input the track is worked on only until its rack is idle.
        if (clip == nullptr && !drumSource && !input && (!rackSounds || rack.idle())) {
            strips_[t].advance(frames);
            rack.advance(frames);
            continue;
        }
        uint32_t channels = 1;
        if (clip != nullptr) {
            channels = clip->source->channels();
            const int64_t sourceFrame = clipOffset_[i] + (position - clipStart_[i]);
            if (!clip->source->pop(sourceFrame, frames, clipScratch_.data(), clipSpeed_[i], headEpoch_)) starvation_.fetch_add(1, std::memory_order_relaxed);
            fadeClip(clipScratch_.data(), channels, position, frames);  // feature 014, rule 14: around a wrap of the repeat
            ++active;
        } else if (drumSource) {
            drumVoices += renderDrumTrack(t, drumScheduler_.events(t), hitCount, frames);  // one mono channel
        }
        if (!rackSounds && !input) {
            // Rule 1: a rack that is empty, or off with its ramp at zero, leaves the track on revision 8's path.
            stripMono(t, channels, frames);
            balanceLaw_[t] = channels > 1;
            rack.advance(frames);
        } else {
            // The clip's frames (or zeros) on a stereo scratch, the input added, the rack in place, then the strip with
            // the law of the track's source: the clip's while one plays, the input's own beside none, and the last
            // one while the track rings out.
            bool balance = balanceLaw_[t];
            if (clip != nullptr || drumSource) {
                balance = channels > 1;
                toStereo(clipScratch_.data(), channels, preFader_.data(), frames);
            } else {
                std::memset(preFader_.data(), 0, static_cast<size_t>(frames) * 2 * sizeof(float));
                if (input) balance = inputChannels > 1;
            }
            if (input) monitor_.mix(inputSlice, inputChannels, preFader_.data(), frames);
            balanceLaw_[t] = balance;
            if (rackSounds) {
                runRack(t, preFader_.data(), frames);
            } else {
                rack.advance(frames);
            }
            stripStereo(t, balance, frames);
        }
        if (meteringOn_) meter_.measureStrip(t, stripScratch_.data(), frames);  // post-rack, post-fader, post-pan
        bus_.add(stripScratch_.data(), frames);
    }
    for (uint32_t t = trackCount; t < TEMBRA_MAX_TRACKS; ++t) racks_[t].advance(frames);
    finishBus(out, frames);
    mixClock_ += frames;
    if (drumVoices > drumVoicesBlock_) drumVoicesBlock_ = drumVoices;
    return active;
}

uint32_t TransportRenderer::renderPlaying(int64_t position, uint32_t frames, float* out, const InputBlock& input, uint32_t inputOffset, bool wraps, int64_t& endPosition) {
    const uint32_t clipCount = std::min<uint32_t>(arrangement_->clipCount, TEMBRA_MAX_CLIPS);
    uint32_t active = 0;
    int64_t at = position;  // where the playhead is: [position] plus the frames rendered, until the repeat wraps
    for (uint32_t cursor = 0; cursor < frames;) {
        const int64_t a = at;
        int64_t b = a + static_cast<int64_t>(frames - cursor);
        for (uint32_t i = 0; i < clipCount; ++i) {
            const int64_t s = clipStart_[i];
            const int64_t e = clipEnd_[i];
            if (s > a && s < b) b = s;
            if (e > a && e < b) b = e;
        }
        // The pre-roll ends and the take begins at preRollStart_: a boundary like a clip edge (research R10).
        if (preRolling_ && preRollStart_ > a && preRollStart_ < b) b = preRollStart_;
        if (muteFrom_ != INT64_MAX && muteFrom_ > a && muteFrom_ < b) b = muteFrom_;
        // Feature 014, rule 14: the repeat's edges. Where the fade before a wrap begins, the wrap itself, and where
        // the fade after one begins and ends; a stretch then lies inside one fade or outside both.
        if (fadeOutEnd_ != INT64_MAX) {
            const int64_t fade = fadeOutEnd_ - kRepeatFadeFrames;
            if (fade > a && fade < b) b = fade;
            if (fadeOutEnd_ > a && fadeOutEnd_ < b) b = fadeOutEnd_;
        }
        if (fadeInStart_ != INT64_MIN) {
            const int64_t full = fadeInStart_ + kRepeatFadeFrames;
            if (fadeInStart_ > a && fadeInStart_ < b) b = fadeInStart_;
            if (full > a && full < b) b = full;
        }
        const uint32_t n = static_cast<uint32_t>(b - a);
        const bool clips = !(preRolling_ && a < preRollStart_);
        const uint32_t inputAt = inputOffset + cursor;
        const float* slice = (input.interleaved != nullptr && inputAt + n <= input.frames) ? input.interleaved + static_cast<size_t>(inputAt) * input.channels : nullptr;
        active = std::max(active, renderSegment(a, n, out + static_cast<size_t>(cursor) * 2, slice, input.channels, clips));
        cursor += n;
        at = b;
        // The span's end, also when it is this block's last frame: the clock goes back and the rest is rendered from there.
        if (wraps && committed_ && at == wrapEnd_) at = wrapRepeat(cursor);
    }
    endPosition = at;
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
        if (!taking && tempo.framesPerBeat() != tempo_.framesPerBeat()) {
            clock_.frame = tempo.beatsToFrame(tempo_.frameToBeats(clock_.frame));
            sinceWrap_ = -1;  // feature 014, rule 17: the repeat's last wrap was told in the old tempo's frames
        }
        tempo_ = tempo;
        tempoChanged = true;
    }
    // Feature 014, rule 1: the newest drum table, once the arrangement it belongs to is the one this block renders;
    // until then the block renders with its own copy of the last one. Voices on an index the arrangement no longer
    // has end here: nothing would render them.
    const DrumSlot& drums = drumSlots_.latest();
    if (drums.sequence != appliedDrumSequence_ && static_cast<int32_t>(arrangement.serial - drums.table.serial) >= 0) {
        applyDrumTable(drums.table);
        appliedDrumSequence_ = drums.sequence;
    }
    const uint32_t drumTrackCount = std::min<uint32_t>(arrangement.trackCount, TEMBRA_MAX_TRACKS);
    if (drumSounding_ != 0 && drumTrackCount < TEMBRA_MAX_TRACKS && (drumSounding_ >> drumTrackCount) != 0) {
        for (uint32_t t = drumTrackCount; t < TEMBRA_MAX_TRACKS; ++t) drumVoices_[t].endAll();
        drumSounding_ &= (uint64_t{1} << drumTrackCount) - 1;
    }
    drumVoicesBlock_ = 0;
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
        if (masterFollower_.follows()) {
            masterFollower_.setPlain(master, 0.0f, true);  // feature 015, rule 2: stored behind the master's curve
        } else {
            bus_.setMaster(master);
        }
    }
    // Feature 015, rule 1: the newest automation table, after the arrangement and the mix parameters, once the
    // arrangement it belongs to is the one this block renders; until then the block follows the curves it has.
    if (automation_ != nullptr) {
        const automation::AutomationTable& newest = automation_->latest();
        if (newest.sequence != automationTable_->sequence && static_cast<int32_t>(arrangement.serial - newest.serial) >= 0) takeAutomation(newest);
    }

    // 2. A pending seek: the clock moves, a release tail is cut, and the sources are asked for the new position.
    bool anchor = false;
    bool seekApplied = false;  // feature 014: the playhead was put somewhere in this block (the repeat's prologue asks)
    bool started = false;
    if (clock_.applyPending()) {
        anchor = true;
        seekApplied = true;
        sinceWrap_ = -1;
        releaseDrumVoices();  // feature 014, rule 11: a seek lets every drum voice go in 3 ms
        if (!clock_.playing) resetOnPlay_ = true;  // rule 7: the racks start clean at the next play
        if (releasing_) {
            releasing_ = false;
            releaseRemaining_ = 0;
            readersDone();
        }
        if (clock_.playing) requestSources(clock_.frame);
    }

    // 3. Play and pause.
    const uint32_t command = command_.exchange(kNone, std::memory_order_acq_rel);
    if (command == kPlay && !clock_.playing) {
        if (releasing_) endDrumVoices();  // feature 014, rule 11: a pause's release cut short by Play still ends every voice
        clock_.playing = true;
        releasing_ = false;
        releaseRemaining_ = 0;
        readersActive_.store(true, std::memory_order_release);
        playing_.store(true, std::memory_order_release);
        anchor = true;
        started = true;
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

    // Feature 014, rule 9: the pad taps that wait start at this block's first frame. Not inside the 5 ms of a pause's
    // release, which ends every voice: a tap sent with the pause waits for the block after it and is heard.
    if (!releasing_ && drumTriggers_.pending()) drainDrumTriggers(drumTrackCount);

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
            sinceWrap_ = -1;
            preRolling_ = true;
            captureState_ = CaptureState::PreRoll;
        } else {
            captureState_ = CaptureState::Recording;
            takeStart_ = clock_.frame;
            muteFrom_ = takeStart_;
            keepFrom = 0;
        }
        if (!clock_.playing) {
            if (releasing_) endDrumVoices();  // as Play does
            clock_.playing = true;
            releasing_ = false;
            releaseRemaining_ = 0;
            readersActive_.store(true, std::memory_order_release);
            playing_.store(true, std::memory_order_release);
            anchor = true;
            started = true;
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
        readersDone();
        sinceWrap_ = -1;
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
            readersDone();
            sinceWrap_ = -1;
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

    // 3b. The repeat (feature 014, rules 13 to 16): the newest rule, the heads the builder handed over, and whether the
    // span at the playhead will wrap. Decided here, before the block's first frame; the wrap itself is renderPlaying's.
    prepareRepeat(frames, seekApplied || tempoChanged || started, seekApplied || clipsMoved);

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
        // Without a wrap the clock moves by the block; with one (feature 014, rule 14) it is where the repeat left it.
        int64_t blockEnd = blockStart + static_cast<int64_t>(frames);
        active = renderPlaying(blockStart, frames, out, input, 0, true, blockEnd);
        clock_.frame = blockEnd;
    } else if (releasing_) {
        const uint32_t done = releaseFrames_ - releaseRemaining_;
        const uint32_t tail = std::min(frames, releaseRemaining_);
        int64_t tailEnd = 0;
        active = renderPlaying(blockStart + done, tail, out, input, 0, false, tailEnd);  // a release wraps nothing
        for (uint32_t i = 0; i < tail; ++i) {
            const float gain = static_cast<float>(releaseFrames_ - (done + i)) / static_cast<float>(releaseFrames_);
            out[2 * i] *= gain;
            out[2 * i + 1] *= gain;
        }
        if (tail == releaseRemaining_) endDrumVoices();  // feature 014, rule 11: the release is over and every voice with it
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
            readersDone();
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
        } else if (clickWrapCount_ != 0) {
            // Feature 014, rule 14: at every wrap of this block the click is anchored to the beat the playhead went
            // to, at the frame it went there, so it keeps to the bars the repeat plays. A tick that rings rings on.
            uint32_t at = 0;
            for (uint32_t w = 0; w < clickWrapCount_; ++w) {
                const uint32_t offset = clickWraps_[w].offset;
                if (offset > at) metronome->render(clickScratch_.data() + static_cast<size_t>(at) * 2, offset - at);
                if (clickRunning_) metronome->anchor(metronome->framePosition(), clickWraps_[w].beats);
                at = offset;
            }
            if (at < frames) metronome->render(clickScratch_.data() + static_cast<size_t>(at) * 2, frames - at);
            if (clickRunning_ || metronome->isActive()) {
                for (uint32_t i = 0; i < frames * 2; ++i) out[i] += clickScratch_[i];
            }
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
    // Feature 014, rule 17: the repeat's last wrap, told from this block's first frame, for the audible position.
    if (wrappedThisBlock_ || sinceWrap_ >= 0) {
        record.wrapped = 1;
        record.wrapFrom = lastWrapFrom_;
        record.wrapTo = lastWrapTo_;
        record.wrapOffset = wrappedThisBlock_ ? lastWrapOffset_ : -sinceWrap_;
    }
    if (wrappedThisBlock_) {
        sinceWrap_ = static_cast<int64_t>(frames) - lastWrapOffset_;
    } else if (sinceWrap_ >= 0) {
        sinceWrap_ += static_cast<int64_t>(frames);
    }
    if (!clock_.playing || sinceWrap_ > 4 * static_cast<int64_t>(rate_)) sinceWrap_ = -1;  // long past any latency
    if (sinceMove_ < INT64_MAX / 2) sinceMove_ += static_cast<int64_t>(frames);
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
    // Feature 014, rules 1 and 12: the table this block rendered with, the taps served, the most voices at once.
    publishDrumState();
    // Feature 015: the clock of the rule that frees a curve two rendered blocks after its table went.
    if (automation_ != nullptr) automation_->endBlock();
    clipsActive_.store(active, std::memory_order_relaxed);
    blocks_.fetch_add(1, std::memory_order_acq_rel);
}

}  // namespace tembra
