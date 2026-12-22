// The voices of one drum track (feature 014; contracts/engine-c-abi-v12.md rules 5 to 8 and 11; research R7): two per
// sound, the sounding instance and one that is releasing, sixteen in all, so no voice is ever stolen and nothing is
// allocated. A hit starts its sound at position 0 and moves the instance that was ringing to the releasing place with
// a 3 ms raised-cosine release; a Closed Hat releases the Open Hat; a sound's level and its audibility are targets
// with a 10 ms ramp each; a tapped voice takes the audibility as 1. The voices render as one mono channel, which the
// renderer takes down the path of a mono clip. Callback code: no allocation, lock, I/O or trace scope (the unit is on
// the trace-poison list); every loop is bounded by 16 voices and the frames asked for.
#ifndef TEMBRA_DRUMS_DRUM_VOICES_H
#define TEMBRA_DRUMS_DRUM_VOICES_H

#include <cstdint>

#include "mixer/gain_ramp.h"
#include "tembra_engine.h"

namespace tembra {

class DrumVoices {
public:
    static constexpr uint32_t kSounds = TEMBRA_DRUM_SOUNDS;
    static constexpr uint32_t kVoices = 2 * kSounds;
    static constexpr double kReleaseSeconds = 0.003;
    static constexpr uint32_t kClosedHat = 3;
    static constexpr uint32_t kOpenHat = 4;

    /** Rule 5: Soft is -12 dB, Normal -4 dB and Accent 0 dB of the sound's level; 0 for anything else. */
    static float levelGain(uint32_t level) {
        switch (level) {
            case TEMBRA_DRUM_SOFT: return 0.251f;
            case TEMBRA_DRUM_NORMAL: return 0.631f;
            case TEMBRA_DRUM_ACCENT: return 1.0f;
            default: return 0.0f;
        }
    }

    explicit DrumVoices(uint32_t rate = 48000) { setRate(rate); }

    /** Host, before the callback uses the voices (a renderer is built per stream rate). */
    void setRate(uint32_t rate);

    /** The frames of the release at this rate: 3 ms. */
    uint32_t releaseFrames() const { return releaseFrames_; }

    /**
     * Rule 7: [gains] (8, linear) and bit n of [audibleMask] are targets. A sound with a voice in the air ramps to
     * them over 10 ms; one without takes them at once, so its next hit begins at its level.
     */
    void setSettings(const float* gains, uint32_t audibleMask);

    /**
     * Rule 5: starts [sound] at [level] from [pcm] ([length] mono frames that outlive the voice) at the next frame
     * render() produces. The instance that was sounding is released in 3 ms from where it is (what was releasing in
     * its place ends); rule 6: a Closed Hat releases the Open Hat's instances. With [audition] the voice takes the
     * sound's audibility as 1 (a tap, rule 9).
     */
    void start(uint32_t sound, uint32_t level, const float* pcm, uint32_t length, bool audition);

    /** Rule 11, a seek, and rule 1, another track at this index: every voice is released in 3 ms. */
    void releaseAll();

    /** Rule 11, after the pause's release, and a close: every voice ends here. */
    void endAll();

    /** True while a voice sounds or releases. */
    bool active() const { return active_ != 0; }

    /** The voices in the air, 0..16. */
    uint32_t activeCount() const { return active_; }

    /** Writes the next [frames] frames of the voices' sum to [mono], overwriting it; returns the voices that sounded in them. */
    uint32_t render(float* mono, uint32_t frames);

    // --- The track's identity (rule 1) ---------------------------------------------------------------------------------

    /** True when the voices belong to the track with [token]. */
    bool holds(uint32_t token) const { return held_ && token_ == token; }
    bool held() const { return held_; }
    void take(uint32_t token) {
        token_ = token;
        held_ = true;
    }
    void drop() { held_ = false; }

private:
    struct Voice {
        const float* pcm = nullptr;
        uint32_t length = 0;
        uint32_t position = 0;
        float level = 0.0f;
        bool active = false;
        bool audition = false;
        uint32_t releaseLeft = 0;  // frames of the release still to come; 0 while the voice is not releasing
        double cosBefore = 1.0;    // cos((k - 1) x pi / N) and cos(k x pi / N) of the release's k-th frame
        double cosNow = 1.0;
    };

    void beginRelease(Voice& voice);
    void end(Voice& voice);
    float next(Voice& voice, float gain, float audible);

    Voice voices_[kSounds][2];  // per sound: [0] the sounding instance, [1] the one a re-hit moved away
    GainRamp gain_[kSounds];
    GainRamp audible_[kSounds];
    uint32_t active_ = 0;
    uint32_t releaseFrames_ = 144;
    double cosStep_ = 1.0;  // cos(pi / N): the raised cosine by its recurrence, so no table and no call per frame
    uint32_t token_ = 0;
    bool held_ = false;
};

}  // namespace tembra

#endif  // TEMBRA_DRUMS_DRUM_VOICES_H
