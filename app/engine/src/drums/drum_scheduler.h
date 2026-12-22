// The drum scheduler (feature 014; contracts/engine-c-abi-v12.md rules 3 and 4; research R6): from the applied table,
// the tempo map and one segment [a, b) of a playing transport, the hits that begin in it, per track, as offsets into
// the segment. A hit's beat is a closed form of the clip's origin and whole-number factors, never a running sum, so
// nothing drifts however long the project plays, and its frame is the tempo map's own rounding of that beat: the
// scheduler holds no position of its own and a tempo change is followed from the block that takes the new map.
// Callback code: no allocation, lock, I/O or trace scope (the unit is on the trace-poison list and is compiled with
// -ffp-contract=off so both platforms compute the same frames); every loop is bounded by 256 clips, kMaxStepsPerClip
// step times, 8 sounds and 32 events.
#ifndef TEMBRA_DRUMS_DRUM_SCHEDULER_H
#define TEMBRA_DRUMS_DRUM_SCHEDULER_H

#include <cstdint>

#include "drums/drum_table.h"
#include "tembra_engine.h"
#include "transport/tempo_map.h"

namespace tembra {

/** One hit: where in the segment it begins, which sound, how hard (TEMBRA_DRUM_SOFT, NORMAL or ACCENT). */
struct DrumEvent {
    uint32_t offset = 0;
    uint8_t sound = 0;
    uint8_t level = 0;
};

class DrumScheduler {
public:
    /** Rule 4: the hits one track's list holds for one segment; a hit beyond them is dropped and counted late. */
    static constexpr uint32_t kMaxEvents = 32;
    /**
     * The step times of one clip looked at for one segment. A segment is at most 4 096 frames and the shortest step
     * the app sends is 3 000 (a sixteenth at 240 BPM), so three are in reach, five with the margin; the cap only
     * bounds the work for a table whose beats_per_step is absurdly small, and what it cuts off is counted late.
     */
    static constexpr uint32_t kMaxStepsPerClip = 16;

    /**
     * Rule 3: the hits of every pattern clip of [table] whose frame f = tempo.beatsToFrame(beat) lies in a <= f < b,
     * in each track's list in the order of their offsets f - a (hits of one frame in the order of the sounds).
     */
    void collect(const DrumTable& table, const TempoMap& tempo, int64_t a, int64_t b);

    /** No hit for any track: a segment in which the patterns do not play. */
    void clear();

    uint32_t count(uint32_t track) const { return counts_[track]; }
    const DrumEvent* events(uint32_t track) const { return events_[track]; }

    /** Hits of the last collect() that found no room (rule 4): the renderer adds them to late_hits. */
    uint32_t dropped() const { return dropped_; }

    /**
     * The beat of step [step] of bar [bar] of repetition [repetition] of [clip]'s pattern (rule 3):
     * origin + r x period + bar x beatsPerBar + step x beats_per_step + swingDelay(step), with
     * origin = start_beats - offset_beats, beatsPerBar = steps_per_bar x beats_per_step, period = bars x beatsPerBar
     * and swingDelay = swing / 100 x beats_per_step / 3 for an odd step. Every term is a whole number times a constant.
     */
    static double hitBeat(const tembra_pattern_clip& clip, uint32_t stepsPerBar, double beatsPerStep, uint32_t swing, int64_t repetition, uint32_t bar, uint32_t step);

private:
    void add(uint32_t track, uint32_t offset, uint32_t sound, uint32_t level);

    DrumEvent events_[TEMBRA_MAX_TRACKS][kMaxEvents] = {};
    uint8_t counts_[TEMBRA_MAX_TRACKS] = {};
    uint32_t dropped_ = 0;
};

}  // namespace tembra

#endif  // TEMBRA_DRUMS_DRUM_SCHEDULER_H
