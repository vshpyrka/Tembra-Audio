#include "mixer/track_strip.h"

#include <cstddef>

#include "mixer/pan_law.h"

namespace tembra {

void TrackStrip::targets(float& left, float& right) const {
    float sideLeft = 1.0f;
    float sideRight = 1.0f;
    PanLaw::gains(pan_, stereo_, sideLeft, sideRight);
    const float fader = audible_ ? gain_ : 0.0f;
    left = fader * sideLeft;
    right = fader * sideRight;
}

void TrackStrip::setTarget(float gain, float pan, bool audible, bool stereo) {
    gain_ = gain;
    pan_ = pan;
    audible_ = audible;
    stereo_ = stereo;
    float left = 0.0f;
    float right = 0.0f;
    targets(left, right);
    left_.setTarget(left);
    right_.setTarget(right);
}

void TrackStrip::snap(float gain, float pan, bool audible, bool stereo) {
    gain_ = gain;
    pan_ = pan;
    audible_ = audible;
    stereo_ = stereo;
    float left = 0.0f;
    float right = 0.0f;
    targets(left, right);
    left_.snap(left);
    right_.snap(right);
}

void TrackStrip::render(const float* in, uint32_t channels, float* out, uint32_t frames) {
    if (channels <= 1) {
        for (uint32_t i = 0; i < frames; ++i) {
            const float sample = in[i];
            out[2 * i] = sample * left_.next();
            out[2 * i + 1] = sample * right_.next();
        }
        return;
    }
    // Stereo passes through with balance; wider sources contribute their first pair (the importer refuses them anyway).
    for (uint32_t i = 0; i < frames; ++i) {
        out[2 * i] = in[i * channels] * left_.next();
        out[2 * i + 1] = in[i * channels + 1] * right_.next();
    }
}

void TrackStrip::process(const float* in, uint32_t channels, float* out, uint32_t frames) {
    const bool stereo = channels > 1;
    if (stereo != stereo_) setTarget(gain_, pan_, audible_, stereo);
    render(in, channels, out, frames);
}

void TrackStrip::processStereo(const float* in, bool balanceLaw, float* out, uint32_t frames) {
    // The law is the source's, not the block's: a mono source that a rack made stereo keeps the constant-power law.
    if (balanceLaw != stereo_) setTarget(gain_, pan_, audible_, balanceLaw);
    render(in, 2, out, frames);
}

void TrackStrip::follow(const float* in, uint32_t channels, bool law, float* out, uint32_t frames, automation::StripAutomation& follower, const automation::Span& span) {
    using Give = automation::StripAutomation::Give;
    const automation::StripAutomation::Plan plan = follower.begin(span, frames, law, left_, &right_);
    if (plan.give != Give::Steps) {
        // Rule 6: at rest the strip is given its values the way a setter gives them, and only when they differ from
        // the last ones given (a change of the source's law is such a difference, as it is without automation). A
        // strip that slept takes them at once (rule 11). From there it runs as it always did.
        if (plan.give == Give::Target) setTarget(plan.gain, plan.pan, plan.audible, law);
        if (plan.give == Give::Snap) snap(plan.gain, plan.pan, plan.audible, law);
        render(in, channels, out, frames);
        return;
    }
    // Rule 7: the follower aims the two ramps at each step's end; the samples of a step are rendered as any others.
    stereo_ = law;
    for (uint32_t done = 0; done < frames;) {
        const uint32_t run = follower.step(frames - done, left_, &right_);
        render(in + static_cast<size_t>(done) * channels, channels, out + static_cast<size_t>(done) * 2, run);
        done += run;
    }
}

}  // namespace tembra
