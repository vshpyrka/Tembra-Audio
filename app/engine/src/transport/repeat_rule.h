// The repeat's rule as the callback reads it (feature 014; contracts/engine-c-abi-v12.md "Renderer rules" 13 and 16):
// the four beats of tembra_repeat_rule, the host's count of its publishes and the flags that travel with it, 40 bytes
// through a triple buffer. The host validates a rule before it publishes it; the callback only reads.
#ifndef TEMBRA_TRANSPORT_REPEAT_RULE_H
#define TEMBRA_TRANSPORT_REPEAT_RULE_H

#include <cmath>
#include <cstdint>

#include "tembra_engine.h"

namespace tembra {

/**
 * A pattern clip from [clipStartBeats] to [clipEndBeats] whose pattern is [periodBeats] long and begins [offsetBeats]
 * into itself at the clip's start. Trivially copyable. Two flags tell the callback what it may have missed, because a
 * triple buffer hands it the newest publish only: [carriesSpanEnd] when a rule it had not taken yet was waiting for a
 * span end (rule 16: the one that replaces it waits too), and [afterClear] when the rule was cleared in between
 * (clearing drops the armed rule and a pending one, so this rule is the rule at once).
 */
struct RepeatRule {
    static constexpr uint32_t kPresent = 1u;
    static constexpr uint32_t kAtSpanEnd = 2u;
    static constexpr uint32_t kCarriesSpanEnd = 4u;
    static constexpr uint32_t kAfterClear = 8u;

    double clipStartBeats = 0.0;
    double clipEndBeats = 0.0;
    double periodBeats = 0.0;
    double offsetBeats = 0.0;
    uint32_t sequence = 0;  // the host's count of publishes: the callback knows a rule it has not taken yet
    uint32_t flags = 0;

    static RepeatRule of(const tembra_repeat_rule& rule, bool atSpanEnd, uint32_t sequence) {
        RepeatRule out;
        out.clipStartBeats = rule.clip_start_beats;
        out.clipEndBeats = rule.clip_end_beats;
        out.periodBeats = rule.period_beats;
        out.offsetBeats = rule.offset_beats;
        out.sequence = sequence;
        out.flags = kPresent | (atSpanEnd ? kAtSpanEnd : 0u);
        return out;
    }

    /** No rule: what NULL publishes. */
    static RepeatRule none(uint32_t sequence) {
        RepeatRule out;
        out.sequence = sequence;
        return out;
    }

    bool present() const { return (flags & kPresent) != 0; }
    bool atSpanEnd() const { return (flags & kAtSpanEnd) != 0; }
    bool carriesSpanEnd() const { return (flags & kCarriesSpanEnd) != 0; }
    bool afterClear() const { return (flags & kAfterClear) != 0; }
};

static_assert(sizeof(RepeatRule) == 40, "the rule's four doubles, its sequence and its flags");

/**
 * tembra_transport_set_repeat's argument check: a clip that ends after it begins, a pattern of a beat or more and an
 * offset inside the pattern, all of them numbers.
 */
inline int32_t validateRepeatRule(const tembra_repeat_rule& rule) {
    if (!std::isfinite(rule.clip_start_beats) || !std::isfinite(rule.clip_end_beats) || !std::isfinite(rule.period_beats) || !std::isfinite(rule.offset_beats)) {
        return TEMBRA_ERR_ARGUMENT;
    }
    if (!(rule.clip_end_beats > rule.clip_start_beats) || !(rule.period_beats >= 1.0)) return TEMBRA_ERR_ARGUMENT;
    if (!(rule.offset_beats >= 0.0) || !(rule.offset_beats < rule.period_beats)) return TEMBRA_ERR_ARGUMENT;
    return TEMBRA_OK;
}

}  // namespace tembra

#endif  // TEMBRA_TRANSPORT_REPEAT_RULE_H
