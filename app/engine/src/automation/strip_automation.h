// A strip that follows automation (feature 015; contracts/engine-c-abi-v13.md, renderer rules 5 to 9, 11 and 12): the
// volume and the pan entry of one track's strip, or the master's volume entry, and what they make the strip's two
// ramps do. The renderer owns one for each strip and one for the master and hands it each stretch it renders through
// that strip; the strip asks it what to do and renders the samples itself.
//
//  - At rest (the curves have one value over the stretch, or the transport stands): the values, as a setter would
//    give them, and only when they differ from the last ones given. The strip then runs exactly as it does without
//    automation: a flat curve is the plain setting at that value, bit for bit.
//  - Moving: steps on the transport's own grid. A step ends at the next frame that is a multiple of 32, at a sudden
//    change inside it, or where a running correction reaches zero; the two ramps are aimed once at the side gains of
//    the step's end and go there in a straight line, across the ends of the stretches the renderer cuts. So what a
//    strip writes does not depend on the block size, and it is exact at every step's end.
//  - Whatever is not continuous with what was written last is taken up by a correction on each side (correction.h).
//  - A strip that rendered nothing in the stretch before is asleep: it starts from the exact value.
//  - Rule 13: wherever the follower writes a value it has read from a curve, it looks whether a sudden change lies
//    between the stretch it wrote last and this one, and counts the ones whose place is more than 48 frames behind the
//    sample the value is written for (lateChanges). The steps bound that at one frame, so the count is zero unless a
//    step is not what rule 8 says; a new entry, a jump of the place and a sleep begin the count again.
//
// Callback-only. No allocation, lock or trace; per stretch a bounded look at each curve (curve_eval.h), per step one
// evaluation of each moving curve, and the pan law's sine and cosine only when the pan's value changed.
#ifndef TEMBRA_AUTOMATION_STRIP_AUTOMATION_H
#define TEMBRA_AUTOMATION_STRIP_AUTOMATION_H

#include <cstdint>

#include "automation/automation_curve.h"
#include "automation/correction.h"
#include "automation/curve_eval.h"
#include "automation/span.h"
#include "mixer/gain_ramp.h"

namespace tembra::automation {

class StripAutomation {
public:
    /** What the strip does with a stretch. */
    enum class Give : uint8_t {
        Nothing,  // at rest on the values it has
        Target,   // at rest: these values as a setter's (the 10 ms ramp)
        Snap,     // at rest after sleeping: these values at once
        Steps,    // moving: ask step() for each run of samples
    };

    struct Plan {
        Give give = Give::Nothing;
        float gain = 1.0f;
        float pan = 0.0f;
        bool audible = true;
    };

    /** Host, before the callback uses the follower. */
    void setRate(uint32_t rate) { correctionFrames_ = correctionFrames(rate); }

    /** A session starts: no entry, nothing remembered. */
    void reset();

    // --- The block prologue ---------------------------------------------------------------------------------------------

    /** The strip's volume entry, or null for none. Another object than the one it had is a changed entry (rule 9). */
    void setVolume(const AutomationCurve* curve);
    void setPan(const AutomationCurve* curve);

    /**
     * The plain parameters, which go on being stored behind the curves (rule 2): the fader and the pan where no entry
     * stands before them, and the audibility, which no curve replaces. A change of one that is heard is taken up as a
     * setter's change is.
     */
    void setPlain(float gain, float pan, bool audible);

    bool follows() const { return volume_ != nullptr || pan_ != nullptr; }
    float plainGain() const { return plainGain_; }
    float plainPan() const { return plainPan_; }
    bool plainAudible() const { return plainAudible_; }

    /** The strip rendered a stretch without the follower (it has no entry): heard up to [clockEnd]. */
    void passed(uint64_t clockEnd) { heard_ = clockEnd; }

    // --- A stretch -------------------------------------------------------------------------------------------------------

    /**
     * Rules 5, 6, 9, 11 and 12 for the [frames] of [span]: what the strip does with them. [stereoLaw] is the pan law of
     * the source (feature 012: balance for a stereo source); [left] and [right] are the strip's ramps, [right] null for
     * the master, which has one side and neither pan nor audibility.
     */
    Plan begin(const Span& span, uint32_t frames, bool stereoLaw, GainRamp& left, GainRamp* right);

    /**
     * Rules 7 and 8, after begin() answered Steps: aims the ramps when a step begins and answers how many of the
     * [remaining] samples to render with them before asking again.
     */
    uint32_t step(uint32_t remaining, GainRamp& left, GainRamp* right);

    /**
     * Rule 13: the sudden changes this follower first wrote more than 48 frames after their place since the last call.
     * The renderer adds them to automation_late after each stretch.
     */
    uint32_t takeLate() {
        const uint32_t late = late_;
        late_ = 0;
        return late;
    }

    // --- Test seams -------------------------------------------------------------------------------------------------------

    /** The values given to the strip at rest so far (targets and snaps). */
    uint32_t given() const { return given_; }
    /** The steps aimed so far. */
    uint32_t steps() const { return steps_; }
    /** The runs of the pan law for a position between the centre and a side, in steps. */
    uint32_t lawRuns() const { return lawRuns_; }
    bool stepping() const { return stepping_; }
#ifdef TEMBRA_BUILD_TESTS
    /**
     * Rule 13's seam: the follower is held back for the next [frames] samples of its steps. They run on the ramps as
     * they stand and nothing is aimed, so what its curves do on the way is written that much later. No build but the
     * tests' has it.
     */
    void holdBackForTest(uint32_t frames) { heldBack_ = frames; }
#endif

private:
    void sides(float pan);
    void exactAt(int64_t frame, float& left, float& right);
    void exactBefore(double place, float& left, float& right);
    void sidesOf(float gain, float pan, float& left, float& right);
    void restValues(const Span& span, float& gain, float& pan);
    void aim(GainRamp& left, GainRamp* right);
    void correctFrom(GainRamp& left, GainRamp* right);
    Plan give(Give how, float gain, float pan);
    void wrote(const AutomationCurve* curve, CurveCursor& cursor, uint32_t stretch);

    const AutomationCurve* volume_ = nullptr;
    const AutomationCurve* pan_ = nullptr;
    CurveCursor volumeCursor_;
    CurveCursor panCursor_;
    float plainGain_ = 1.0f;
    float plainPan_ = 0.0f;
    bool plainAudible_ = true;
    uint32_t correctionFrames_ = 480;

    // The last stretch.
    uint64_t heard_ = UINT64_MAX;  // the clock at its end
    int64_t nextFrame_ = 0;        // the frame that follows it when the place does not jump
    double framesPerBeat_ = 0.0;
    bool still_ = false;
    bool stereoLaw_ = false;
    bool disturbed_ = false;       // an entry or a heard plain value changed since

    // At rest: the last values given.
    bool hasGiven_ = false;
    float givenGain_ = 0.0f;
    float givenPan_ = 0.0f;
    bool givenAudible_ = true;
    bool givenLaw_ = false;
    bool stillKnown_ = false;      // the values at the place the transport stands at
    int64_t stillFrame_ = 0;
    float stillGain_ = 0.0f;
    float stillPan_ = 0.0f;

    // Moving.
    bool stepping_ = false;
    bool jumpAtEnd_ = false;       // the step in the air ends at a sudden change: what follows starts through a correction
    int64_t frame_ = 0;            // the frame of the next sample
    int64_t stepEnd_ = 0;          // where the ramps in the air land
    Correction correctionLeft_;
    Correction correctionRight_;
    bool lawKnown_ = false;        // the pan law's side gains for lawPan_ under lawStereo_
    bool lawStereo_ = false;
    float lawPan_ = 0.0f;
    float sideLeft_ = 1.0f;
    float sideRight_ = 1.0f;

    uint32_t given_ = 0;
    uint32_t steps_ = 0;
    uint32_t lawRuns_ = 0;
    uint32_t late_ = 0;            // rule 13: counted since takeLate()
#ifdef TEMBRA_BUILD_TESTS
    uint32_t heldBack_ = 0;        // the seam: samples of steps still to run without an aim
#endif
};

}  // namespace tembra::automation

#endif  // TEMBRA_AUTOMATION_STRIP_AUTOMATION_H
