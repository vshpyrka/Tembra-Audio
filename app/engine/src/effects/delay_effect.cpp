#include "effects/delay_effect.h"

#include <algorithm>
#include <cmath>

namespace tembra::fx {

namespace {

constexpr double kPi = 3.14159265358979323846;
/** The glide lands on its target once it is this near, in frames: far below anything a read position can sound like. */
constexpr double kLandFrames = 1e-4;

constexpr float kStepPerFrame = 1.0f / static_cast<float>(ControlClock::kStride);

/** A setting as apply() takes it: inside its range, and the value it had when what arrives is not a number. */
float saneSetting(uint32_t index, float value, float current) {
    return std::isnan(value) ? current : clampParam(TEMBRA_EFFECT_DELAY, index, value);
}

/** A switch as apply() takes it. */
bool saneSwitch(float value, bool current) { return std::isnan(value) ? current : choiceOf(value, 1) == 1; }

}  // namespace

DelayEffect::DelayEffect() {
    sync_ = paramRange(TEMBRA_EFFECT_DELAY, delay::kSync).fallback >= 0.5f;
    timeMs_ = paramRange(TEMBRA_EFFECT_DELAY, delay::kTimeMs).fallback;
    timeBeats_ = paramRange(TEMBRA_EFFECT_DELAY, delay::kTimeBeats).fallback;
    feedback_.snap(paramRange(TEMBRA_EFFECT_DELAY, delay::kFeedback).fallback);
    damping_.snap(paramRange(TEMBRA_EFFECT_DELAY, delay::kDamping).fallback);
    mix_.snap(paramRange(TEMBRA_EFFECT_DELAY, delay::kMix).fallback);
    pingPong_.snap(paramRange(TEMBRA_EFFECT_DELAY, delay::kPingPong).fallback >= 0.5f ? 1.0f : 0.0f);
}

void DelayEffect::prepare(double rate) {
    rate_ = rate;
    framesPerBeat_ = rate * 0.5;
    feedback_.prepare(rate);
    damping_.prepare(rate);
    mix_.prepare(rate);
    pingPong_.prepare(rate);
    glide_ = 1.0 - std::exp(-1.0 / (kGlideSeconds * rate));

    // The interpolated read reaches one frame beyond the delay time.
    const uint32_t longest = static_cast<uint32_t>(std::ceil(delay::kLineSeconds * rate));
    left_.prepare(longest + 1);
    right_.prepare(longest + 1);
    longestFrames_ = std::max(1.0, std::min(delay::kLineSeconds * rate, static_cast<double>(left_.maxDelay()) - 1.0));

    const double dampingHz = std::min(kDampingHz, 0.4 * rate);
    dampingTerm_ = 1.0 - std::cos(2.0 * kPi * dampingHz / rate);

    reset();
}

void DelayEffect::reset() {
    left_.reset();
    right_.reset();
    lowLeft_ = 0.0;
    lowRight_ = 0.0;
    settle();
    clock_.restart();
    fresh_ = true;
}

void DelayEffect::apply(const float* values) {
    sync_ = saneSwitch(values[delay::kSync], sync_);
    timeMs_ = saneSetting(delay::kTimeMs, values[delay::kTimeMs], timeMs_);
    timeBeats_ = saneSetting(delay::kTimeBeats, values[delay::kTimeBeats], timeBeats_);
    // The range ends at 0.95: whatever arrives, the echoes die away (FR-036).
    feedback_.setTarget(saneSetting(delay::kFeedback, values[delay::kFeedback], feedback_.target()));
    damping_.setTarget(saneSetting(delay::kDamping, values[delay::kDamping], damping_.target()));
    mix_.setTarget(saneSetting(delay::kMix, values[delay::kMix], mix_.target()));
    pingPong_.setTarget(saneSwitch(values[delay::kPingPong], pingPong_.target() >= 0.5f) ? 1.0f : 0.0f);
    if (fresh_) settle();  // nothing has sounded yet
}

void DelayEffect::setFramesPerBeat(double framesPerBeat) {
    if (!(framesPerBeat > 0.0) || std::isinf(framesPerBeat)) return;
    framesPerBeat_ = framesPerBeat;
    if (fresh_) {
        timeTarget_ = wantedFrames();
        time_ = timeTarget_;
    }
}

double DelayEffect::ringSeconds() const {
    const double frames = std::max(time_, wantedFrames());
    const double feedback = static_cast<double>(std::max(feedback_.value(), feedback_.target()));
    const double echoes = feedback > 0.0 ? 1.0 + 3.0 / -std::log10(feedback) : 1.0;
    return frames / rate_ * echoes;
}

double DelayEffect::wantedFrames() const {
    const double frames = sync_ ? static_cast<double>(timeBeats_) * framesPerBeat_
                                : static_cast<double>(timeMs_) * 0.001 * rate_;
    return std::min(std::max(frames, 1.0), longestFrames_);
}

float DelayEffect::poleFor(float damping) const {
    if (damping <= 0.0f) return 0.0f;
    // (gain at 0 Hz / gain at kDampingHz)^2 - 1, which a one-pole low-pass of pole p gives as 2 p (1 - cos w) / (1 - p)^2.
    const double ratio = std::pow(10.0, kDampingDb * static_cast<double>(damping) / 10.0) - 1.0;
    return static_cast<float>(ratio / ((ratio + dampingTerm_) + std::sqrt(dampingTerm_ * (2.0 * ratio + dampingTerm_))));
}

void DelayEffect::settle() {
    feedback_.finish();
    damping_.finish();
    mix_.finish();
    pingPong_.snap(pingPong_.target());
    feedbackEnd_ = feedback_.value();
    feedbackNow_ = feedbackEnd_;
    feedbackStep_ = 0.0f;
    poleEnd_ = poleFor(damping_.value());
    poleNow_ = poleEnd_;
    poleStep_ = 0.0f;
    mixEnd_ = mix_.value();
    mixNow_ = mixEnd_;
    mixStep_ = 0.0f;
    timeTarget_ = wantedFrames();
    time_ = timeTarget_;
}

void DelayEffect::stepControls() {
    feedbackNow_ = feedbackEnd_;
    poleNow_ = poleEnd_;
    mixNow_ = mixEnd_;
    // Feature 015 (rule 10): a setting a curve moves takes the curve's value for the end of this period in place of
    // its step. The time has a way of its own to a new value, 60 ms long: a curve's value is the target of that glide.
    if (stepSetting(delay::kFeedback, feedback_)) feedbackEnd_ = feedback_.value();
    if (stepSetting(delay::kDamping, damping_)) poleEnd_ = poleFor(damping_.value());
    if (stepSetting(delay::kMix, mix_)) mixEnd_ = mix_.value();
    float fed = 0.0f;
    bool timed = false;
    if (fedTarget(delay::kTimeMs, fed)) {
        timeMs_ = fed;
        timed = true;
    }
    if (fedTarget(delay::kTimeBeats, fed)) {
        timeBeats_ = fed;
        timed = true;
    }
    if (timed) timeTarget_ = wantedFrames();
    feedbackStep_ = (feedbackEnd_ - feedbackNow_) * kStepPerFrame;
    poleStep_ = (poleEnd_ - poleNow_) * kStepPerFrame;
    mixStep_ = (mixEnd_ - mixNow_) * kStepPerFrame;
}

void DelayEffect::process(float* stereo, uint32_t frames) {
    timeTarget_ = wantedFrames();
    if (fresh_) {
        time_ = timeTarget_;
        fresh_ = false;
    }
    while (frames > 0) {
        if (clock_.atTick()) stepControls();
        const uint32_t n = std::min(frames, clock_.untilTick());
        renderChunk(stereo, n);
        clock_.advance(n);
        rendered(n);
        stereo += 2 * static_cast<size_t>(n);
        frames -= n;
    }
}

void DelayEffect::renderChunk(float* stereo, uint32_t frames) {
    // A Mix resting on 0 leaves the samples as they are; the lines still hear the sound, so that turning Mix up finds
    // the echoes of what was just played.
    const bool dryOnly = mixNow_ == 0.0f && mixStep_ == 0.0f;

    for (uint32_t frame = 0; frame < frames; ++frame) {
        const float dryLeft = stereo[2 * frame];
        const float dryRight = stereo[2 * frame + 1];

        // Read first, then write: the echo is the line's input of time_ frames ago.
        const float echoLeft = left_.readInterpolated(time_);
        const float echoRight = right_.readInterpolated(time_);
        if (time_ != timeTarget_) {
            const double gap = timeTarget_ - time_;
            time_ = std::fabs(gap) < kLandFrames ? timeTarget_ : time_ + gap * glide_;
        }

        // The way back: the low-pass, then the feedback gain. At Damping 0 the pole is 0 and the filter the identity.
        const double pole = static_cast<double>(poleNow_);
        lowLeft_ = (1.0 - pole) * static_cast<double>(echoLeft) + pole * lowLeft_;
        lowRight_ = (1.0 - pole) * static_cast<double>(echoRight) + pole * lowRight_;
        const float backLeft = feedbackNow_ * static_cast<float>(lowLeft_);
        const float backRight = feedbackNow_ * static_cast<float>(lowRight_);

        // Each side to its own line, or (Ping-pong) the two sides' sum to the left line and each return to the other.
        const float across = pingPong_.next();
        const float straight = 1.0f - across;
        const float middle = 0.5f * (dryLeft + dryRight);
        left_.write(straight * (dryLeft + backLeft) + across * (middle + backRight));
        right_.write(straight * (dryRight + backRight) + across * backLeft);

        if (!dryOnly) {
            stereo[2 * frame] = (1.0f - mixNow_) * dryLeft + mixNow_ * echoLeft;
            stereo[2 * frame + 1] = (1.0f - mixNow_) * dryRight + mixNow_ * echoRight;
        }
        feedbackNow_ += feedbackStep_;
        poleNow_ += poleStep_;
        mixNow_ += mixStep_;
    }
}

}  // namespace tembra::fx
