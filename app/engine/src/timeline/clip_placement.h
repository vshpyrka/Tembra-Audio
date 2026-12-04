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

}  // namespace tembra

#endif  // TEMBRA_TIMELINE_CLIP_PLACEMENT_H
