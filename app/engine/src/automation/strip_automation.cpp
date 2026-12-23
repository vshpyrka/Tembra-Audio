// The strips' follower of automation curves (feature 015; contracts/engine-c-abi-v13.md, renderer rules 5 to 9 and 11
// to 13). Real-time code, in the trace poison's list: nothing here allocates, locks, logs or traces.
#include "automation/strip_automation.h"

#include <algorithm>
#include <cmath>

#include "mixer/pan_law.h"

namespace tembra::automation {

void StripAutomation::reset() {
    volume_ = nullptr;
    pan_ = nullptr;
    volumeCursor_ = CurveCursor{};
    panCursor_ = CurveCursor{};
    plainGain_ = 1.0f;
    plainPan_ = 0.0f;
    plainAudible_ = true;
    heard_ = UINT64_MAX;
    nextFrame_ = 0;
    framesPerBeat_ = 0.0;
    still_ = false;
    stereoLaw_ = false;
    disturbed_ = false;
    hasGiven_ = false;
    stillKnown_ = false;
    stepping_ = false;
    jumpAtEnd_ = false;
    correctionLeft_.clear();
    correctionRight_.clear();
    lawKnown_ = false;
    given_ = 0;
    steps_ = 0;
    lawRuns_ = 0;
    late_ = 0;
#ifdef TEMBRA_BUILD_TESTS
    heldBack_ = 0;
#endif
}

void StripAutomation::setVolume(const AutomationCurve* curve) {
    if (curve == volume_) return;
    volume_ = curve;
    volumeCursor_ = CurveCursor{};  // found again by the search (rule 4)
    disturbed_ = true;
    stillKnown_ = false;
    if (!follows()) {
        // The last entry went: the strip is its plain parameters again, and the renderer gives it them.
        stepping_ = false;
        jumpAtEnd_ = false;
        hasGiven_ = false;
        correctionLeft_.clear();
        correctionRight_.clear();
    }
}

void StripAutomation::setPan(const AutomationCurve* curve) {
    if (curve == pan_) return;
    pan_ = curve;
    panCursor_ = CurveCursor{};
    disturbed_ = true;
    stillKnown_ = false;
    if (!follows()) {
        stepping_ = false;
        jumpAtEnd_ = false;
        hasGiven_ = false;
        correctionLeft_.clear();
        correctionRight_.clear();
    }
}

void StripAutomation::setPlain(float gain, float pan, bool audible) {
    // Only what is heard disturbs: a fader moved behind its curve is stored and nothing else (rule 2).
    if ((volume_ == nullptr && gain != plainGain_) || (pan_ == nullptr && pan != plainPan_) || audible != plainAudible_) disturbed_ = true;
    plainGain_ = gain;
    plainPan_ = pan;
    plainAudible_ = audible;
}

void StripAutomation::sides(float pan) {
    if (lawKnown_ && pan == lawPan_ && stereoLaw_ == lawStereo_) return;  // rule 7: the law runs only where the pan moved
    PanLaw::gains(pan, stereoLaw_, sideLeft_, sideRight_);
    lawPan_ = pan;
    lawStereo_ = stereoLaw_;
    lawKnown_ = true;
    ++lawRuns_;
}

void StripAutomation::wrote(const AutomationCurve* curve, CurveCursor& cursor, uint32_t stretch) {
    // Rule 13: the value just read from [curve] is written for the sample at frame_. A sudden change between the
    // stretch written last and this one is written here for the first time, and late when it lies far behind.
    if (curve != nullptr) late_ += lateChanges(*curve, cursor, stretch, frame_, framesPerBeat_);
}

void StripAutomation::sidesOf(float gain, float pan, float& left, float& right) {
    sides(pan);
    // The strip's own arithmetic (TrackStrip::targets): the fader times the side gain, nothing when it is not audible.
    const float fader = plainAudible_ ? gain : 0.0f;
    left = fader * sideLeft_;
    right = fader * sideRight_;
}

void StripAutomation::exactAt(int64_t frame, float& left, float& right) {
    // The curves' values at a frame: a point that lies on the frame is in force there (valueAtFrame).
    float gain = plainGain_;
    float pan = plainPan_;
    if (volume_ != nullptr) gain = valueAtFrame(*volume_, volumeCursor_, frame, framesPerBeat_);
    if (pan_ != nullptr) pan = valueAtFrame(*pan_, panCursor_, frame, framesPerBeat_);
    wrote(volume_, volumeCursor_, volumeCursor_.stretch);
    wrote(pan_, panCursor_, panCursor_.stretch);
    sidesOf(gain, pan, left, right);
}

void StripAutomation::exactBefore(double place, float& left, float& right) {
    // Rule 8: the values a step that ends at the sudden change at [place] lands on. The value before a sudden change
    // is the stretch before it: the change itself is not written yet (rule 13).
    float gain = plainGain_;
    float pan = plainPan_;
    if (volume_ != nullptr) {
        gain = valueBefore(*volume_, volumeCursor_, place);
        wrote(volume_, volumeCursor_, stretchBefore(*volume_, volumeCursor_, place));
    }
    if (pan_ != nullptr) {
        pan = valueBefore(*pan_, panCursor_, place);
        wrote(pan_, panCursor_, stretchBefore(*pan_, panCursor_, place));
    }
    sidesOf(gain, pan, left, right);
}

void StripAutomation::restValues(const Span& span, float& gain, float& pan) {
    gain = plainGain_;
    pan = plainPan_;
    if (span.still) {
        // Rule 12: the values at the place the transport stands at, worked out once for as long as it stands there.
        if (!stillKnown_ || stillFrame_ != span.frame) {
            stillGain_ = volume_ != nullptr ? valueAtFrame(*volume_, volumeCursor_, span.frame, span.framesPerBeat) : plainGain_;
            stillPan_ = pan_ != nullptr ? valueAtFrame(*pan_, panCursor_, span.frame, span.framesPerBeat) : plainPan_;
            stillFrame_ = span.frame;
            stillKnown_ = true;
        }
        if (volume_ != nullptr) gain = stillGain_;
        if (pan_ != nullptr) pan = stillPan_;
        return;
    }
    // Rule 6: at rest the value is the stored number of the point the cursor stands at, which movesIn just found.
    if (volume_ != nullptr) gain = volume_->points()[volumeCursor_.stretch].value;
    if (pan_ != nullptr) pan = pan_->points()[panCursor_.stretch].value;
}

StripAutomation::Plan StripAutomation::give(Give how, float gain, float pan) {
    hasGiven_ = true;
    givenGain_ = gain;
    givenPan_ = pan;
    givenAudible_ = plainAudible_;
    givenLaw_ = stereoLaw_;
    ++given_;
    // At rest the values are those of the stretches the cursors stand in (restValues), written from this stretch on.
    wrote(volume_, volumeCursor_, volumeCursor_.stretch);
    wrote(pan_, panCursor_, panCursor_.stretch);
    Plan plan;
    plan.give = how;
    plan.gain = gain;
    plan.pan = pan;
    plan.audible = plainAudible_;
    return plan;
}

void StripAutomation::correctFrom(GainRamp& left, GainRamp* right) {
    // Rule 9: the last value written minus the exact value now, on each side.
    float exactLeft = 0.0f;
    float exactRight = 0.0f;
    exactAt(frame_, exactLeft, exactRight);
    correctionLeft_.start(left.current() - exactLeft, correctionFrames_);
    if (right != nullptr) correctionRight_.start(right->current() - exactRight, correctionFrames_);
}

StripAutomation::Plan StripAutomation::begin(const Span& span, uint32_t frames, bool stereoLaw, GainRamp& left, GainRamp* right) {
    const bool asleep = heard_ != span.clock;  // rule 11: it rendered nothing in the stretch before
    // The place is not where the last stretch left it (a seek, the repeat's wrap, a tempo that moved the frames), the
    // transport started or stopped, the source's law changed, or an entry or a heard plain value did.
    const bool jumped = span.frame != nextFrame_ || span.framesPerBeat != framesPerBeat_ || span.still != still_;
    const bool disturbed = disturbed_ || jumped || stereoLaw != stereoLaw_;
    disturbed_ = false;
    if (asleep || jumped) {
        // Rule 13: what lies behind a follower that slept, or whose place jumped, was never its to write. (Another
        // entry begins again by itself: its cursor is new.)
        volumeCursor_.seen = kUnseen;
        panCursor_.seen = kUnseen;
    }
    heard_ = span.clock + frames;
    nextFrame_ = span.still ? span.frame : span.frame + static_cast<int64_t>(frames);
    if (span.framesPerBeat != framesPerBeat_) stillKnown_ = false;
    framesPerBeat_ = span.framesPerBeat;
    still_ = span.still;
    stereoLaw_ = stereoLaw;
    frame_ = span.frame;

    // Rule 5: rest or move. The way asked about is the stretch widened to the steps of the grid it touches: a step is
    // aimed at the value of its end, so a ramp that begins after this stretch but inside its last step already moves
    // the strip here. Asked so, what a strip writes is the same however the renderer cuts its frames. Both curves are
    // asked, so both cursors stand where the way begins.
    bool moves = false;
    if (!span.still) {
        const double from = edgeOf(nextStride(span.frame) - kStride, span.framesPerBeat);
        const double to = edgeOf(nextStride(span.frame + static_cast<int64_t>(frames) - 1), span.framesPerBeat);
        if (volume_ != nullptr) moves = movesIn(*volume_, volumeCursor_, from, to);
        if (pan_ != nullptr) moves = movesIn(*pan_, panCursor_, from, to) || moves;
    }

    if (asleep) {
        // Rule 11: the exact value, with no correction and nothing of what the ramps held.
        correctionLeft_.clear();
        correctionRight_.clear();
        jumpAtEnd_ = false;
        if (moves) {
            float exactLeft = 0.0f;
            float exactRight = 0.0f;
            exactAt(frame_, exactLeft, exactRight);
            left.snap(exactLeft);
            if (right != nullptr) right->snap(exactRight);
            stepping_ = true;
            stepEnd_ = frame_;
            hasGiven_ = false;
            Plan plan;
            plan.give = Give::Steps;
            return plan;
        }
        stepping_ = false;
        float gain = 0.0f;
        float pan = 0.0f;
        restValues(span, gain, pan);
        return give(Give::Snap, gain, pan);
    }

    if (stepping_) {
        // A stepped strip stays one while a curve moves, until the ramp in the air has landed and no correction runs.
        const bool landed = frame_ >= stepEnd_ && !jumpAtEnd_ && !correctionLeft_.running() && !correctionRight_.running();
        if (moves || (!disturbed && !landed)) {
            if (disturbed) {
                correctFrom(left, right);
                stepEnd_ = frame_;  // the step in the air was aimed for what no longer holds: a new one from here
                jumpAtEnd_ = false;
            }
            Plan plan;
            plan.give = Give::Steps;
            return plan;
        }
        // At rest from here: the values as a setter's. After a landed ramp they are where the ramps already stand,
        // and the strip's ramp settles at once; after a disturbance they are reached in the setter's 10 ms.
        stepping_ = false;
        jumpAtEnd_ = false;
        correctionLeft_.clear();
        correctionRight_.clear();
        float gain = 0.0f;
        float pan = 0.0f;
        restValues(span, gain, pan);
        return give(Give::Target, gain, pan);
    }

    if (moves) {
        // From rest into a ramp: whatever the strip's own 10 ms ramp still had to go is taken up (rule 9).
        correctFrom(left, right);
        stepping_ = true;
        stepEnd_ = frame_;
        jumpAtEnd_ = false;
        hasGiven_ = false;
        Plan plan;
        plan.give = Give::Steps;
        return plan;
    }

    // Rule 6: at rest, the value as a target and only when it differs from the last one given.
    float gain = 0.0f;
    float pan = 0.0f;
    restValues(span, gain, pan);
    if (hasGiven_ && gain == givenGain_ && pan == givenPan_ && plainAudible_ == givenAudible_ && stereoLaw == givenLaw_) return Plan{};
    return give(Give::Target, gain, pan);
}

void StripAutomation::aim(GainRamp& left, GainRamp* right) {
    if (jumpAtEnd_) {
        // Rule 8: the step before ended at a sudden change with the value before it. What follows starts from the
        // value after it, through a correction.
        correctFrom(left, right);
        jumpAtEnd_ = false;
    }
    int64_t end = nextStride(frame_);
    // A running correction ends a step where it reaches zero, so that its line is straight to its last frame.
    if (correctionLeft_.running()) end = std::min(end, frame_ + static_cast<int64_t>(correctionLeft_.left));
    if (correctionRight_.running()) end = std::min(end, frame_ + static_cast<int64_t>(correctionRight_.left));
    const double from = edgeOf(frame_, framesPerBeat_);
    const double to = edgeOf(end, framesPerBeat_);
    double jump = kNoJump;
    if (volume_ != nullptr) jump = nextJump(*volume_, volumeCursor_, from, to);
    if (pan_ != nullptr) jump = std::min(jump, nextJump(*pan_, panCursor_, from, to));
    float exactLeft = 0.0f;
    float exactRight = 0.0f;
    if (jump != kNoJump) {
        // The step ends at the frame of the change's place, on the value before it.
        const int64_t at = static_cast<int64_t>(std::ceil(jump * framesPerBeat_ - kFrameSlack));
        end = std::clamp(at, frame_ + 1, end);
        exactBefore(jump, exactLeft, exactRight);
        jumpAtEnd_ = true;
    } else {
        exactAt(end, exactLeft, exactRight);
    }
    const uint32_t length = static_cast<uint32_t>(end - frame_);
    left.rampTo(exactLeft + correctionLeft_.after(length), length);
    if (right != nullptr) right->rampTo(exactRight + correctionRight_.after(length), length);
    stepEnd_ = end;
    ++steps_;
}

uint32_t StripAutomation::step(uint32_t remaining, GainRamp& left, GainRamp* right) {
#ifdef TEMBRA_BUILD_TESTS
    if (heldBack_ != 0) {
        // Rule 13's seam: these samples run on the ramps as they stand, and the next aim finds the place this much on.
        const uint32_t held = std::min(remaining, heldBack_);
        heldBack_ -= held;
        frame_ += held;
        correctionLeft_.advance(held);
        correctionRight_.advance(held);
        return held;
    }
#endif
    if (frame_ >= stepEnd_) aim(left, right);
    const uint32_t run = static_cast<uint32_t>(std::min<int64_t>(static_cast<int64_t>(remaining), stepEnd_ - frame_));
    frame_ += run;
    correctionLeft_.advance(run);
    correctionRight_.advance(run);
    return run;
}

}  // namespace tembra::automation
