// The parametric equaliser (feature 013, T048; contracts/effect-dsp.md "Parametric EQ"; research R8): four bands in
// series, each one or two cookbook biquads (biquad.h) on both sides alike. No latency, no readings.
//
// What moves and how:
//  - Frequency, gain and width are smoothed (5 ms, one step per control period of 32 frames; frequency and width
//    along their logarithm, LogSmoother, so that a band moves by equal intervals in equal times). After each step the
//    band's coefficients are computed for the smoothed values and its sections walk to them in a straight line over
//    the 32 frames that follow, so the filter never jumps and stays stable on the way.
//  - A band's switch, type and slope are choices. A band has two voices: the one in the sound and, during a change,
//    the one coming in, which starts silent with the new choice at the settings' targets while the output cross-fades
//    from the old to the new over 10 ms. A change that arrives during a cross-fade waits for its end (20 ms at most).
//  - A band that is off, and a Low shelf, Bell or High shelf whose gain is set to 0 dB, do not sound: they have no
//    voice. Going there is the same 10 ms cross-fade, to the band's untouched input. When no band sounds and no fade
//    runs, process() does not touch the block: a flat equaliser passes its input bit for bit.
//
// Real-time code but for prepare(): no allocation (the effect holds no buffer at all), no lock, no I/O, no trace.
#ifndef TEMBRA_EFFECTS_EQ_EFFECT_H
#define TEMBRA_EFFECTS_EQ_EFFECT_H

#include <cstdint>

#include "effects/biquad.h"
#include "effects/control_clock.h"
#include "effects/effect.h"
#include "effects/effect_kinds.h"
#include "effects/log_smoother.h"
#include "effects/setting_smoother.h"

namespace tembra::fx {

class EqEffect final : public Effect {
public:
    /** The time a change of switch, type or slope takes (contracts/effect-dsp.md "Settings"). */
    static constexpr double kChoiceFadeSeconds = 0.010;

    /** A new equaliser's settings (FR-024): flat, so that it passes its input until settings arrive. */
    EqEffect();

    uint32_t kind() const override { return TEMBRA_EFFECT_EQ; }
    void prepare(double rate) override;
    void reset() override;
    void apply(const float* values) override;
    void process(float* stereo, uint32_t frames) override;
    /** The time the sounding sections' own rings take to fall by 60 dB, added up; 0 for a flat equaliser. */
    double ringSeconds() const override { return ring_; }

private:
    /** What a band is apart from where its knobs stand; a difference between two of these is cross-faded. */
    struct Shape {
        bool sounds = false;
        uint32_t type = eq::kLowCut;   // kept at 0 while the band does not sound
        uint32_t slope = eq::kDb12;    // kept at 0 for every type but the cuts
        bool operator==(const Shape& other) const {
            return sounds == other.sounds && type == other.type && slope == other.slope;
        }
        bool operator!=(const Shape& other) const { return !(*this == other); }
    };

    /** One or two sections with one choice of type and slope; none where the band's input passes. */
    struct Voice {
        Biquad section[2];
        uint32_t count = 0;
    };

    struct Band {
        LogSmoother hz;
        SettingSmoother gainDb;
        LogSmoother width;
        Shape wanted;       // what the latest settings ask for
        Shape shape;        // what the live voice is
        Voice voice[2];
        uint32_t live = 0;  // the voice in the sound, or on its way in while fade < 1
        float fade = 1.0f;  // how far the live voice has come in; 1: it sounds alone
        double ring = 0.0;  // seconds, of the live voice at the settings it walks to
    };

    /** The live voice takes the wanted shape at the settings' targets at once, with nothing of before in it. */
    void adopt(Band& band);
    /** The live voice changes place with a new one of the wanted shape, and the 10 ms cross-fade begins. */
    void beginFade(Band& band);
    /** The live voice's sections for the smoothers' values: at once when [frames] is 0, else over that many frames. */
    void tune(Band& band, uint32_t frames);
    /** One control period: fades begin, smoothers step, coefficients follow. */
    void stepControls();
    /** Whether anything sounds, and the ring, from the bands as they stand. */
    void summarise();
    void renderChunk(float* stereo, uint32_t frames);

    Band bands_[eq::kBands];
    ControlClock clock_;
    double rate_ = 48000.0;
    float fadeStep_ = 1.0f / 480.0f;
    double ring_ = 0.0;
    bool sounding_ = false;  // a band has a voice, or a fade runs: the block is processed
    bool fresh_ = true;      // nothing has sounded since prepare() or reset(): settings are taken at once
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_EQ_EFFECT_H
