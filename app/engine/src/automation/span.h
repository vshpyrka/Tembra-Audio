// A stretch of output as a follower of automation sees it (feature 015; contracts/engine-c-abi-v13.md, renderer rules
// 3, 11 and 12), and the grid the followers share. The renderer makes one for each stretch it renders and hands it to
// the strips, the master and the racks that have entries. Plain values and pure functions: callback-safe.
#ifndef TEMBRA_AUTOMATION_SPAN_H
#define TEMBRA_AUTOMATION_SPAN_H

#include <cstdint>
#include <limits>

namespace tembra::automation {

/** The renderer's segment, or what it renders while the transport stands. */
struct Span {
    int64_t frame = 0;           // the transport frame of the stretch's first sample
    double framesPerBeat = 1.0;  // with the tempo being rendered: the place of frame f is f / framesPerBeat (rule 3)
    uint64_t clock = 0;          // the frames the renderer has put out before this stretch: who was heard up to here is awake
    bool still = false;          // the transport is stopped: every frame of the stretch is at the place of [frame] (rule 12)
};

/** The transport's grid: a step of a strip ends on a multiple of it, and a control period of an effect is as long. */
inline constexpr int64_t kStride = 32;

/** The place of a frame. Frames before zero (a count-in) lie before every point. */
inline double placeOf(int64_t frame, double framesPerBeat) {
    return frame < 0 ? -std::numeric_limits<double>::infinity() : static_cast<double>(frame) / framesPerBeat;
}

/**
 * The same for the questions "does a point lie on the way" and "which frame is this place's": a millionth of a frame
 * later, so that a point which lies on a frame is found there whatever the division rounded.
 */
inline constexpr double kFrameSlack = 1e-6;
inline double edgeOf(int64_t frame, double framesPerBeat) {
    return frame < 0 ? -std::numeric_limits<double>::infinity() : (static_cast<double>(frame) + kFrameSlack) / framesPerBeat;
}

/** The first multiple of the grid after [frame]. */
inline int64_t nextStride(int64_t frame) {
    const int64_t floored = frame >= 0 ? frame / kStride : -((-frame + kStride - 1) / kStride);
    return (floored + 1) * kStride;
}

}  // namespace tembra::automation

#endif  // TEMBRA_AUTOMATION_SPAN_H
