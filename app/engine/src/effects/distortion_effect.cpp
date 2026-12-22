#include "effects/distortion_effect.h"

#include <algorithm>
#include <cmath>

namespace tembra::fx {

namespace {

constexpr double kPi = 3.14159265358979323846;
constexpr float kNepersPerDb = 0.11512925464970229f;  // ln 10 / 20: amplitude = exp(this · dB)
constexpr float kDbPerNeper = 8.685889638065035f;     // 20 / ln 10: dB = this · ln(amplitude)
/** The readings' floor: an input whose peak is under a millionth of full scale reads as silence, -120 dB. */
constexpr float kSilentPeak = 1e-6f;
constexpr float kSilentDb = -120.0f;
/** ln(1000): a ring that falls by e per time constant has fallen by 60 dB after this many. */
constexpr double kSixtyDbConstants = 6.907755278982137;
/** The Tone filter's corner never reaches half the rate. */
constexpr double kHighestTone = 0.45;
constexpr uint32_t kLatency = Oversampler::kLatencyFrames;

float defaultOf(uint32_t index) { return paramRange(TEMBRA_EFFECT_DISTORTION, index).fallback; }

/** [value] one frame nearer [target] at [step] per frame. */
float toward(float value, float target, float step) {
    if (value < target) return std::min(target, value + step);
    if (value > target) return std::max(target, value - step);
    return value;
}

}  // namespace

// --- The curve -------------------------------------------------------------------------------------------------------

DistortionEffect::Curve DistortionEffect::Curve::of(uint32_t character, double drive) {
    const double s = std::min(1.0, drive / 0.25);
    // The contract's table: the ceiling c and the softness w per side.
    double ceilingUp = 1.0;
    double softUp = 0.0;
    double softDown = 0.0;
    if (character == distortion::kTube) {
        ceilingUp = 1.0 - 0.3 * s;
        softUp = s;
        softDown = 0.5 * s;
    } else if (character == distortion::kTape) {
        softUp = s;
        softDown = s;
    }
    Curve curve;
    curve.gain = std::pow(10.0, 30.0 * drive / 20.0);
    curve.upKnee = ceilingUp * (1.0 - softUp);
    curve.upTop = ceilingUp * (1.0 + softUp);
    curve.downKnee = 1.0 - softDown;
    curve.downTop = 1.0 + softDown;
    const double halfSwing = (curve.saturate(kFixedPoint * curve.gain) - curve.saturate(-kFixedPoint * curve.gain)) / 2.0;
    curve.level = kFixedPoint * (1.0 - 0.05 * s) / halfSwing;
    return curve;
}

void DistortionEffect::CurveRamp::aim(const Curve& next) {
    const double inverse = 1.0 / static_cast<double>(ControlClock::kStride);
    value = target;
    target = next;
    step.gain = (next.gain - value.gain) * inverse;
    step.level = (next.level - value.level) * inverse;
    step.upKnee = (next.upKnee - value.upKnee) * inverse;
    step.upTop = (next.upTop - value.upTop) * inverse;
    step.downKnee = (next.downKnee - value.downKnee) * inverse;
    step.downTop = (next.downTop - value.downTop) * inverse;
}

void DistortionEffect::CurveRamp::snap(const Curve& to) {
    value = to;
    target = to;
    step.gain = step.level = step.upKnee = step.upTop = step.downKnee = step.downTop = 0.0;
}

void DistortionEffect::CurveRamp::advance() {
    value.gain += step.gain;
    value.level += step.level;
    value.upKnee += step.upKnee;
    value.upTop += step.upTop;
    value.downKnee += step.downKnee;
    value.downTop += step.downTop;
}

// --- Settings --------------------------------------------------------------------------------------------------------

DistortionEffect::DistortionEffect() {
    wantedCharacter_ = choiceOf(defaultOf(distortion::kCharacter), distortion::kClip);
    drive_.snap(defaultOf(distortion::kDrive));
    toneHz_.snap(defaultOf(distortion::kToneHz));
    mix_.snap(defaultOf(distortion::kMix));
    outputDb_.snap(defaultOf(distortion::kOutputDb));
    snapControls();
}

void DistortionEffect::prepare(double rate) {
    rate_ = rate;
    drive_.prepare(rate);
    toneHz_.prepare(rate);
    mix_.prepare(rate);
    outputDb_.prepare(rate);
    fadeStep_ = static_cast<float>(1.0 / std::max(1.0, std::round(kChoiceFadeSeconds * rate)));
    dcCoefficient_ = 1.0 - std::exp(-2.0 * kPi * kDcBlockHz / rate);
    for (DelayLine& line : delay_) line.prepare(kLatency);  // the one allocation: 16 floats per side
    reset();
}

void DistortionEffect::reset() {
    clock_.restart();
    for (DelayLine& line : delay_) line.reset();
    snapControls();
    findRing();
    peak_ = 0.0f;
    fresh_ = true;
}

void DistortionEffect::apply(const float* values) {
    wantedCharacter_ = choiceOf(values[distortion::kCharacter], distortion::kClip);
    drive_.setTarget(values[distortion::kDrive]);
    toneHz_.setTarget(values[distortion::kToneHz]);
    mix_.setTarget(values[distortion::kMix]);
    outputDb_.setTarget(values[distortion::kOutputDb]);
    if (fresh_) snapControls();
    findRing();
}

void DistortionEffect::snapControls() {
    drive_.finish();
    toneHz_.finish();
    mix_.finish();
    outputDb_.finish();
    mixRamp_.snap(mix_.value());
    gainDb_ = outputDb_.value();
    gainRamp_.snap(std::exp(kNepersPerDb * gainDb_));
    // The wet side is out; the first control period starts whatever of it the settings ask for, from silence and at once.
    wet_ = false;
    shaperOn_ = false;
    toneOn_ = false;
    atOnce_ = true;
}

BiquadCoefficients DistortionEffect::toneCoefficients() const {
    const double hz = std::min(static_cast<double>(toneHz_.value()), kHighestTone * rate_);
    return BiquadCoefficients::lowPass(hz, std::sqrt(0.5), rate_);
}

void DistortionEffect::findRing() {
    // What the settings ask for, not what happens to run this period: the delay line and the oversampling filters
    // (2L + 1 frames), the Tone filter's own ring, and the time Tube's blocker takes to let go of the offset it holds.
    double ring = static_cast<double>(2 * kLatency + 1) / rate_;
    if (mix_.target() > 0.0f) {
        if (toneHz_.target() < kToneOpenHz) {
            const double hz = std::min(static_cast<double>(toneHz_.target()), kHighestTone * rate_);
            const double radius = BiquadCoefficients::lowPass(hz, std::sqrt(0.5), rate_).poleRadius();
            if (radius > 0.0 && radius < 1.0) ring += kSixtyDbConstants / (-std::log(radius) * rate_);
        }
        if (drive_.target() > 0.0f && wantedCharacter_ == distortion::kTube) {
            ring += kSixtyDbConstants / (2.0 * kPi * kDcBlockHz);
        }
    }
    ring_ = ring;
}

// --- One control period ----------------------------------------------------------------------------------------------

void DistortionEffect::startShaper() {
    for (Oversampler& oversampler : oversampler_) oversampler.reset();
    dc_[0] = dc_[1] = 0.0;
    liveCharacter_ = wantedCharacter_;
    oldCharacter_ = wantedCharacter_;
    character_.snap(1.0f);
    liveCurve_.snap(Curve::of(liveCharacter_, static_cast<double>(drive_.value())));
    shaperOn_ = true;
}

void DistortionEffect::startTone() {
    toneFilter_.set(toneCoefficients());
    toneFilter_.reset();
    toneOn_ = true;
}

void DistortionEffect::stepControls() {
    const bool atOnce = atOnce_;
    atOnce_ = false;
    // Feature 015 (rule 10): a setting a curve moves takes the curve's value for the end of this period in place of
    // its step; what is made of the settings below is made as before. The ring follows the settings where they are.
    const bool fed = feedMoving();
    stepSetting(distortion::kMix, mix_);
    mixRamp_.aim(mix_.value());
    stepSetting(distortion::kOutputDb, outputDb_);
    if (outputDb_.value() != gainDb_) {
        gainDb_ = outputDb_.value();
        gainRamp_.aim(std::exp(kNepersPerDb * gainDb_));
    } else {
        gainRamp_.aim(gainRamp_.target);
    }

    if (mix_.value() <= 0.0f && mix_.target() <= 0.0f) {
        // Nothing of the wet side is in the sound: it stands still and starts afresh when Mix opens.
        wet_ = false;
        shaperOn_ = false;
        toneOn_ = false;
        landSetting(distortion::kDrive, drive_);
        landSetting(distortion::kToneHz, toneHz_);
        if (fed) findRing();
        return;
    }
    if (!wet_) {
        // Mix opens, or these are the first settings: the wet side begins from silence, and the settings its stages
        // read are where they are wanted (nothing of the way there was in the sound).
        wet_ = true;
        shaperOn_ = false;
        toneOn_ = false;
        shaper_.snap(0.0f);
        tone_.snap(0.0f);
        drive_.finish();
        toneHz_.finish();
    }

    // A stage that comes in while sound is passing starts with empty filters. It runs unheard for this control
    // period, which is longer than the oversampling filters and long enough for the Tone filter to find the sound,
    // and fades in over 10 ms from the next. With nothing before it (the first period after prepare() or reset())
    // it is simply there.

    // The shaper: out at Drive 0.
    stepSetting(distortion::kDrive, drive_);
    const bool shaperWanted = drive_.value() > 0.0f || drive_.target() > 0.0f;
    bool shaperWarming = false;
    if (!shaperOn_ && shaperWanted) {
        startShaper();
        shaper_.snap(atOnce ? 1.0f : 0.0f);
        shaperWarming = !atOnce;
    } else if (shaperOn_ && !shaperWanted && shaper_.value <= 0.0f) {
        shaperOn_ = false;
    }
    if (!shaperWarming) shaper_.target = shaperWanted ? 1.0f : 0.0f;
    if (shaperOn_) {
        if (character_.value >= 1.0f && wantedCharacter_ != liveCharacter_) {
            // The live curve becomes the old one and goes out as the wanted character's comes in.
            oldCharacter_ = liveCharacter_;
            oldCurve_ = liveCurve_;
            liveCharacter_ = wantedCharacter_;
            liveCurve_.snap(Curve::of(liveCharacter_, static_cast<double>(drive_.value())));
            character_.value = 0.0f;
            character_.target = 1.0f;
        }
        liveCurve_.aim(Curve::of(liveCharacter_, static_cast<double>(drive_.value())));
        if (character_.value < 1.0f) oldCurve_.aim(Curve::of(oldCharacter_, static_cast<double>(drive_.value())));
    }

    // Tone: out at 20 kHz; its corner walks with the smoothed setting. A curve moves the setting whether the filter is
    // in or out, and what it says decides which.
    const bool toneFed = feedMoves(distortion::kToneHz);
    bool toneMoved = toneFed && stepSetting(distortion::kToneHz, toneHz_);
    const bool toneWanted = toneHz_.target() < kToneOpenHz;
    bool toneWarming = false;
    if (!toneOn_ && toneWanted) {
        startTone();
        tone_.snap(atOnce ? 1.0f : 0.0f);
        toneWarming = !atOnce;
    } else if (toneOn_ && !toneWanted && tone_.value <= 0.0f) {
        toneOn_ = false;
    }
    if (!toneWarming) tone_.target = toneWanted ? 1.0f : 0.0f;
    if (toneOn_) {
        if (!toneFed) toneMoved = toneHz_.step();
        if (toneMoved) toneFilter_.interpolateTo(toneCoefficients(), ControlClock::kStride);
    } else if (!toneFed) {
        toneHz_.finish();
    }
    if (fed) findRing();
}

// --- The sound -------------------------------------------------------------------------------------------------------

void DistortionEffect::process(float* stereo, uint32_t frames) {
    fresh_ = false;
    // The readings: the louder side's peak of what comes in, before anything is done to it.
    float peak = peak_;
    for (size_t i = 0; i < 2 * static_cast<size_t>(frames); ++i) peak = std::max(peak, std::fabs(stereo[i]));
    peak_ = peak;
    while (frames > 0) {
        if (clock_.atTick()) stepControls();
        const uint32_t n = std::min(frames, clock_.untilTick());
        if (wet_ && (shaperOn_ || toneOn_)) {
            renderWet(stereo, n);
        } else {
            renderDry(stereo, n);
        }
        clock_.advance(n);
        rendered(n);
        stereo += 2 * static_cast<size_t>(n);
        frames -= n;
    }
}

void DistortionEffect::renderDry(float* stereo, uint32_t frames) {
    // No stage of the wet side is in the sound: the input, L frames late, and the output gain where it is not 1.
    const bool unity = gainRamp_.step == 0.0f && gainRamp_.value == 1.0f;
    for (uint32_t i = 0; i < frames; ++i) {
        gainRamp_.value += gainRamp_.step;
        for (uint32_t side = 0; side < 2; ++side) {
            const float in = stereo[2 * i + side];
            const float delayed = delay_[side].read(kLatency);
            delay_[side].write(in);
            stereo[2 * i + side] = unity ? delayed : delayed * gainRamp_.value;
        }
    }
    mixRamp_.value += mixRamp_.step * static_cast<float>(frames);
}

void DistortionEffect::renderWet(float* stereo, uint32_t frames) {
    const bool liveTube = liveCharacter_ == distortion::kTube;
    const bool oldTube = oldCharacter_ == distortion::kTube;
    for (uint32_t i = 0; i < frames; ++i) {
        mixRamp_.value += mixRamp_.step;
        gainRamp_.value += gainRamp_.step;
        shaper_.value = toward(shaper_.value, shaper_.target, fadeStep_);
        tone_.value = toward(tone_.value, tone_.target, fadeStep_);

        const float in[2] = {stereo[2 * i], stereo[2 * i + 1]};
        double dry[2];
        double wet[2];
        for (uint32_t side = 0; side < 2; ++side) {
            dry[side] = static_cast<double>(delay_[side].read(kLatency));
            delay_[side].write(in[side]);
            wet[side] = dry[side];
        }

        if (shaperOn_) {
            const bool fading = character_.value < 1.0f;
            liveCurve_.advance();
            if (fading) {
                oldCurve_.advance();
                character_.value = std::min(1.0f, character_.value + fadeStep_);
            }
            const Curve& live = liveCurve_.value;
            const Curve& old = oldCurve_.value;
            const double weight = static_cast<double>(character_.value);
            const double tube = (liveTube ? weight : 0.0) + (oldTube ? 1.0 - weight : 0.0);
            const double amount = static_cast<double>(shaper_.value);
            // While the shaper runs unheard (its first period under sound) the blocker must not learn an offset from
            // filters that are still filling.
            const bool heard = shaper_.value > 0.0f || shaper_.target > 0.0f;
            for (uint32_t side = 0; side < 2; ++side) {
                // Up, the curve on each of the four, down.
                double high[Oversampler::kFactor];
                oversampler_[side].up(static_cast<double>(in[side]), high);
                if (fading) {
                    for (double& sample : high) {
                        const double before = old.shape(sample);
                        sample = before + weight * (live.shape(sample) - before);
                    }
                } else {
                    for (double& sample : high) sample = live.shape(sample);
                }
                const double shaped = oversampler_[side].down(high);
                // The blocker follows the offset in what the shaper added to the sound and, for Tube, takes it away.
                dc_[side] = heard ? dc_[side] + dcCoefficient_ * (shaped - dry[side] - dc_[side]) : 0.0;
                wet[side] += amount * (shaped - tube * dc_[side] - dry[side]);
            }
        }

        if (toneOn_) {
            double left = wet[0];
            double right = wet[1];
            toneFilter_.processFrame(left, right);
            const double amount = static_cast<double>(tone_.value);
            wet[0] += amount * (left - wet[0]);
            wet[1] += amount * (right - wet[1]);
        }

        const double mix = static_cast<double>(mixRamp_.value);
        const double gain = static_cast<double>(gainRamp_.value);
        stereo[2 * i] = static_cast<float>((dry[0] + mix * (wet[0] - dry[0])) * gain);
        stereo[2 * i + 1] = static_cast<float>((dry[1] + mix * (wet[1] - dry[1])) * gain);
    }
}

bool DistortionEffect::readings(float& reductionDb, float& inputDb) {
    reductionDb = 0.0f;
    inputDb = peak_ > kSilentPeak ? std::max(kSilentDb, kDbPerNeper * std::log(peak_)) : kSilentDb;
    peak_ = 0.0f;
    return true;
}

}  // namespace tembra::fx
