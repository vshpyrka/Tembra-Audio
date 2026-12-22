// The drum scheduler (feature 014, contracts/engine-c-abi-v12.md rules 3 and 4). Real-time code: no allocation, lock,
// I/O or trace scope in this unit (it is on the trace-poison list); compiled with -ffp-contract=off so a multiply and
// an add are never fused and both platforms round every beat alike.
#include "drums/drum_scheduler.h"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace tembra {

void DrumScheduler::clear() {
    std::memset(counts_, 0, sizeof(counts_));
    dropped_ = 0;
}

double DrumScheduler::hitBeat(const tembra_pattern_clip& clip, uint32_t stepsPerBar, double beatsPerStep, uint32_t swing, int64_t repetition, uint32_t bar, uint32_t step) {
    const double origin = clip.start_beats - clip.offset_beats;
    const double beatsPerBar = static_cast<double>(stepsPerBar) * beatsPerStep;
    const double period = static_cast<double>(clip.bars) * beatsPerBar;
    // Whole numbers times constants, added from the origin: no beat is the sum of the beats before it.
    double beat = origin + static_cast<double>(repetition) * period + static_cast<double>(bar) * beatsPerBar + static_cast<double>(step) * beatsPerStep;
    if ((step & 1u) != 0) beat += static_cast<double>(swing) / 100.0 * beatsPerStep / 3.0;
    return beat;
}

void DrumScheduler::add(uint32_t track, uint32_t offset, uint32_t sound, uint32_t level) {
    uint8_t& count = counts_[track];
    if (count >= kMaxEvents) {
        ++dropped_;  // rule 4: no room, counted late
        return;
    }
    DrumEvent* list = events_[track];
    // In place by offset, behind the hits already at it: one clip's hits arrive in order, a second clip's are merged.
    uint32_t at = count;
    while (at > 0 && list[at - 1].offset > offset) {
        list[at] = list[at - 1];
        --at;
    }
    list[at].offset = offset;
    list[at].sound = static_cast<uint8_t>(sound);
    list[at].level = static_cast<uint8_t>(level);
    ++count;
}

void DrumScheduler::collect(const DrumTable& table, const TempoMap& tempo, int64_t a, int64_t b) {
    clear();
    const uint32_t clipCount = std::min<uint32_t>(table.clipCount, TEMBRA_DRUM_MAX_CLIPS);
    const uint32_t stepsPerBar = table.stepsPerBar;
    const double beatsPerStep = table.beatsPerStep;
    const double framesPerBeat = tempo.framesPerBeat();
    if (clipCount == 0 || b <= a || stepsPerBar == 0 || stepsPerBar > TEMBRA_DRUM_MAX_STEPS || !(beatsPerStep > 0.0) || !(framesPerBeat > 0.0)) return;
    // The segment in beats. A step's hit lies at its own beat or up to a third of a step later (the swing), so the
    // steps one before the segment's first beat to one after its last hold every hit whose frame can be in [a, b);
    // the frame test below is the rule, this only bounds the search.
    const double beatA = static_cast<double>(a) / framesPerBeat;
    const double beatB = static_cast<double>(b) / framesPerBeat;
    for (uint32_t i = 0; i < clipCount; ++i) {
        const tembra_pattern_clip& clip = table.clips[i];
        if (clip.track >= TEMBRA_MAX_TRACKS || clip.bars == 0 || clip.bars > TEMBRA_DRUM_MAX_BARS) continue;
        const tembra_drum_track& track = table.tracks[clip.track];
        if (track.is_drum == 0) continue;
        const double end = clip.start_beats + clip.length_beats;
        if (!(beatB + beatsPerStep > clip.start_beats) || !(beatA - beatsPerStep < end)) continue;  // the clip is elsewhere
        const double origin = clip.start_beats - clip.offset_beats;
        double first = std::floor((beatA - origin) / beatsPerStep) - 1.0;
        double last = std::floor((beatB - origin) / beatsPerStep) + 1.0;
        if (first < 0.0) first = 0.0;  // nothing of a clip lies before its pattern's origin
        if (!(last >= first) || !(last < 4.0e15)) continue;
        if (last - first >= static_cast<double>(kMaxStepsPerClip)) {
            last = first + static_cast<double>(kMaxStepsPerClip - 1);
            ++dropped_;  // a grid finer than any the app sends: what lies beyond the cap is late
        }
        const int64_t patternSteps = static_cast<int64_t>(clip.bars) * stepsPerBar;
        const int64_t lastStep = static_cast<int64_t>(last);
        for (int64_t global = static_cast<int64_t>(first); global <= lastStep; ++global) {
            const int64_t repetition = global / patternSteps;
            const uint32_t within = static_cast<uint32_t>(global - repetition * patternSteps);
            const uint32_t bar = within / stepsPerBar;
            const uint32_t step = within - bar * stepsPerBar;
            const uint32_t word = clip.steps[bar][step];
            if (word == 0) continue;
            const double beat = hitBeat(clip, stepsPerBar, beatsPerStep, track.swing, repetition, bar, step);
            if (!(beat >= clip.start_beats) || !(beat < end)) continue;  // rule 3: inside the clip, its end open
            const int64_t frame = tempo.beatsToFrame(beat);
            if (frame < a || frame >= b) continue;
            const uint32_t offset = static_cast<uint32_t>(frame - a);
            for (uint32_t sound = 0; sound < TEMBRA_DRUM_SOUNDS; ++sound) {
                const uint32_t level = (word >> (2u * sound)) & 3u;
                if (level != 0) add(clip.track, offset, sound, level);
            }
        }
    }
}

}  // namespace tembra
