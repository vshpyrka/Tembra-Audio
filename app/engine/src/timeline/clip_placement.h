// Where a clip lies on the transport's frames at a tempo (contracts/clip-tempo.md): the one arithmetic behind the
// callback's clip table and the host's prime plan, so both ask a source for the same frames at the same speed.
#ifndef TEMBRA_TIMELINE_CLIP_PLACEMENT_H
#define TEMBRA_TIMELINE_CLIP_PLACEMENT_H

#include <algorithm>
#include <cmath>
#include <cstdint>

#include "timeline/arrangement_snapshot.h"
#include "transport/tempo_map.h"

namespace tembra {

struct ClipPlacement {
    int64_t start = 0;   // transport frames
    int64_t length = 1;  // transport frames
    int64_t offset = 0;  // the source's frame at the clip's start, in the source's stream at [speed]
    double speed = 1.0;  // how fast the source's audio plays
};

/** A clip that follows the tempo keeps its length in beats; one that does not, or that is at its own tempo, keeps its frames. */
inline ClipPlacement placeClip(const ClipState& clip, const TempoMap& tempo) {
    ClipPlacement place;
    place.start = tempo.beatsToFrame(clip.startBeats);
    place.length = clip.outLength;
    place.offset = clip.outOffset;
    if (clip.tempoBpm == 0 || clip.sourceRate == 0 || static_cast<double>(clip.tempoBpm) == tempo.bpm) return place;
    const double clipTempo = static_cast<double>(clip.tempoBpm);
    const double sourceRate = static_cast<double>(clip.sourceRate);
    place.speed = tempo.bpm / clipTempo;
    place.offset = std::llround(static_cast<double>(clip.offsetFrames) / sourceRate * static_cast<double>(tempo.rate) / place.speed);
    const double lengthBeats = static_cast<double>(clip.lengthFrames) / sourceRate * clipTempo / 60.0;
    place.length = std::max<int64_t>(1, tempo.beatsToFrame(clip.startBeats + lengthBeats) - place.start);
    return place;
}

/**
 * Every clip's frames at [tempo], into four arrays of TEMBRA_MAX_CLIPS: where it starts and ends on the transport, its
 * source's frame at its start and the speed. Clips are sorted by track then start, and a later start on the same
 * track cuts the earlier clip (009 FR-027). The callback's clip table, and the host's copy of it for the repeat's
 * heads (feature 014): no allocation.
 */
inline void computeClipFrames(const ArrangementSnapshot& arrangement, const TempoMap& tempo, int64_t* start, int64_t* end, int64_t* offset, double* speed) {
    const uint32_t count = std::min<uint32_t>(arrangement.clipCount, TEMBRA_MAX_CLIPS);
    for (uint32_t i = 0; i < count; ++i) {
        const ClipPlacement place = placeClip(arrangement.clips[i], tempo);
        start[i] = place.start;
        end[i] = place.start + place.length;
        offset[i] = place.offset;
        speed[i] = place.speed;
    }
    for (uint32_t i = 0; i + 1 < count; ++i) {
        if (arrangement.clips[i + 1].track == arrangement.clips[i].track && start[i + 1] < end[i]) {
            end[i] = std::max(start[i], start[i + 1]);
        }
    }
}

}  // namespace tembra

#endif  // TEMBRA_TIMELINE_CLIP_PLACEMENT_H
