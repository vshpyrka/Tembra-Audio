// The repeat's span (feature 014; contracts/engine-c-abi-v12.md "Renderer rules" 13; spec FR-054): the repetition of
// the pattern that a position lies in, cut by the clip, as beats and as the frames the tempo map gives them. A pure
// function of a rule, a tempo map and a frame, so the callback, tembra_transport_play and the tests agree on every
// span. Callback code: no allocation, lock, I/O or loop.
#ifndef TEMBRA_TRANSPORT_REPEAT_SPAN_H
#define TEMBRA_TRANSPORT_REPEAT_SPAN_H

#include <algorithm>
#include <cmath>
#include <cstdint>

#include "transport/repeat_rule.h"
#include "transport/tempo_map.h"

namespace tembra {

/** Clip audio fades out over this many frames before a wrap and in over as many after it (rule 14): 5 ms at 48 kHz. */
inline constexpr int64_t kRepeatFadeFrames = 240;
/** A span shorter than the two fades is no span: playback runs straight through it, so a block's wraps are bounded. */
inline constexpr int64_t kRepeatMinSpanFrames = 2 * kRepeatFadeFrames;
/** A wrap this soon after the block that took a seek, a new tempo or a new arrangement is not counted (rule 15): 200 ms at 48 kHz. */
inline constexpr int64_t kRepeatGraceFrames = 9600;

/** One repetition: [start, end) in frames, and the beats those frames were made from. No span: all zero. */
struct RepeatSpan {
    int64_t start = 0;
    int64_t end = 0;
    double startBeats = 0.0;
    double endBeats = 0.0;

    bool exists() const { return end > start; }
    int64_t frames() const { return end - start; }
};

namespace repeat_detail {

/** Repetition [k] of [rule], cut by the clip, at [tempo]'s frames. */
inline RepeatSpan repetition(const RepeatRule& rule, const TempoMap& tempo, double k) {
    const double origin = rule.clipStartBeats - rule.offsetBeats;
    RepeatSpan span;
    span.startBeats = std::max(rule.clipStartBeats, origin + k * rule.periodBeats);
    span.endBeats = std::min(rule.clipEndBeats, origin + (k + 1.0) * rule.periodBeats);
    span.start = tempo.beatsToFrame(span.startBeats);
    span.end = tempo.beatsToFrame(span.endBeats);
    return span;
}

}  // namespace repeat_detail

/**
 * The span of [rule] that [frame] lies in at [tempo]: with p the frame's beat and origin = clip_start - offset,
 * k = floor((p - origin) / period) and the span is [max(clip_start, origin + k x period),
 * min(clip_end, origin + (k + 1) x period)). The repetition is found from the frame, not from p alone: a beat's frame
 * is rounded, so the frame a span begins at can lie a fraction of a frame before its beat, and it belongs to that
 * span all the same. None outside the clip, without a rule, or when the repetition is shorter than
 * kRepeatMinSpanFrames.
 */
inline RepeatSpan repeatSpanAt(const RepeatRule& rule, const TempoMap& tempo, int64_t frame) {
    if (!rule.present() || !(rule.periodBeats > 0.0)) return RepeatSpan{};
    if (frame < tempo.beatsToFrame(rule.clipStartBeats) || frame >= tempo.beatsToFrame(rule.clipEndBeats)) return RepeatSpan{};
    const double origin = rule.clipStartBeats - rule.offsetBeats;
    double k = std::floor((tempo.frameToBeats(frame) - origin) / rule.periodBeats);
    if (k < 0.0) k = 0.0;
    RepeatSpan span = repeat_detail::repetition(rule, tempo, k);
    // The rounding of a beat to a frame moves an edge by less than a frame: one step either way settles it.
    if (frame < span.start && k > 0.0) {
        span = repeat_detail::repetition(rule, tempo, k - 1.0);
    } else if (frame >= span.end) {
        span = repeat_detail::repetition(rule, tempo, k + 1.0);
    }
    if (frame < span.start || frame >= span.end || span.frames() < kRepeatMinSpanFrames) return RepeatSpan{};
    return span;
}

}  // namespace tembra

#endif  // TEMBRA_TRANSPORT_REPEAT_SPAN_H
