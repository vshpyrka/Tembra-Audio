// The drum voices (feature 014, contracts/engine-c-abi-v12.md rules 5 to 8 and 11). Real-time code: no allocation,
// lock, I/O or trace scope in this unit (it is on the trace-poison list).
#include "drums/drum_voices.h"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace tembra {

namespace {

constexpr double kPi = 3.14159265358979323846;

}  // namespace

void DrumVoices::setRate(uint32_t rate) {
    releaseFrames_ = std::max<uint32_t>(1, static_cast<uint32_t>(std::llround(kReleaseSeconds * rate)));
    cosStep_ = std::cos(kPi / static_cast<double>(releaseFrames_));
    for (uint32_t sound = 0; sound < kSounds; ++sound) {
        gain_[sound].setRate(rate);
        audible_[sound].setRate(rate);
    }
}

void DrumVoices::setSettings(const float* gains, uint32_t audibleMask) {
    for (uint32_t sound = 0; sound < kSounds; ++sound) {
        const float gain = gains[sound];
        const float audible = ((audibleMask >> sound) & 1u) != 0 ? 1.0f : 0.0f;
        if (!voices_[sound][0].active && !voices_[sound][1].active) {
            // Nothing of this sound is in the air: nothing to ramp, and its next hit begins at these values.
            gain_[sound].snap(gain);
            audible_[sound].snap(audible);
            continue;
        }
        // A table arrives with every edit; a ramp under way is only begun again by a new target.
        if (gain_[sound].target() != gain) gain_[sound].setTarget(gain);
        if (audible_[sound].target() != audible) audible_[sound].setTarget(audible);
    }
}

void DrumVoices::beginRelease(Voice& voice) {
    if (releaseFrames_ <= 1) {
        end(voice);
        return;
    }
    // The k-th frame of the release plays at (1 + cos(k x pi / N)) / 2, k = 1 .. N - 1; the N-th would be silent.
    voice.releaseLeft = releaseFrames_ - 1;
    voice.cosBefore = 1.0;
    voice.cosNow = cosStep_;
}

void DrumVoices::end(Voice& voice) {
    if (!voice.active) return;
    voice.active = false;
    voice.releaseLeft = 0;
    --active_;
}

void DrumVoices::start(uint32_t sound, uint32_t level, const float* pcm, uint32_t length, bool audition) {
    const float levelFactor = levelGain(level);
    if (sound >= kSounds || levelFactor == 0.0f || pcm == nullptr || length == 0) return;
    Voice& sounding = voices_[sound][0];
    Voice& releasing = voices_[sound][1];
    if (!sounding.active && !releasing.active) {
        // A ramp left where the last voice ended has nothing to be smooth against.
        gain_[sound].snap(gain_[sound].target());
        audible_[sound].snap(audible_[sound].target());
    }
    if (sounding.active) {
        // Rule 5: the ringing instance moves to the releasing place (what was releasing there ends) and fades in 3 ms
        // from where it is; one the hat rule or a seek already released keeps the release it has.
        end(releasing);
        releasing = sounding;
        if (releasing.releaseLeft == 0) beginRelease(releasing);
    }
    ++active_;  // the new instance; the one it moved away is still counted until its release is over
    sounding.pcm = pcm;
    sounding.length = length;
    sounding.position = 0;
    sounding.level = levelFactor;
    sounding.active = true;
    sounding.audition = audition;
    sounding.releaseLeft = 0;
    if (sound == kClosedHat) {
        // Rule 6: the closed hat stops the open one of this track.
        for (Voice& open : voices_[kOpenHat]) {
            if (open.active && open.releaseLeft == 0) beginRelease(open);
        }
    }
}

void DrumVoices::releaseAll() {
    if (active_ == 0) return;
    for (uint32_t sound = 0; sound < kSounds; ++sound) {
        for (Voice& voice : voices_[sound]) {
            if (voice.active && voice.releaseLeft == 0) beginRelease(voice);
        }
    }
}

void DrumVoices::endAll() {
    if (active_ == 0) return;
    for (uint32_t sound = 0; sound < kSounds; ++sound) {
        for (Voice& voice : voices_[sound]) {
            voice.active = false;
            voice.releaseLeft = 0;
        }
    }
    active_ = 0;
}

float DrumVoices::next(Voice& voice, float gain, float audible) {
    float sample = voice.pcm[voice.position] * voice.level * gain * (voice.audition ? 1.0f : audible);
    if (voice.releaseLeft != 0) {
        sample *= static_cast<float>(0.5 * (1.0 + voice.cosNow));
        const double after = 2.0 * cosStep_ * voice.cosNow - voice.cosBefore;  // cos((k + 1)t) = 2 cos t cos(kt) - cos((k - 1)t)
        voice.cosBefore = voice.cosNow;
        voice.cosNow = after;
        if (--voice.releaseLeft == 0) {
            end(voice);
            return sample;
        }
    }
    if (++voice.position >= voice.length) end(voice);
    return sample;
}

uint32_t DrumVoices::render(float* mono, uint32_t frames) {
    std::memset(mono, 0, static_cast<size_t>(frames) * sizeof(float));
    const uint32_t sounded = active_;
    if (sounded == 0) return 0;
    for (uint32_t sound = 0; sound < kSounds; ++sound) {
        Voice& sounding = voices_[sound][0];
        Voice& releasing = voices_[sound][1];
        if (!sounding.active && !releasing.active) continue;
        GainRamp& gain = gain_[sound];
        GainRamp& audible = audible_[sound];
        for (uint32_t i = 0; i < frames; ++i) {
            // Rule 7: the two ramps move with every frame a voice of the sound plays, audible or not.
            const float g = gain.next();
            const float a = audible.next();
            float sum = 0.0f;
            if (sounding.active) sum += next(sounding, g, a);
            if (releasing.active) sum += next(releasing, g, a);
            mono[i] += sum;
            if (!sounding.active && !releasing.active) break;
        }
    }
    return sounded;
}

}  // namespace tembra
