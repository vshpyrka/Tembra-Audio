#include "effects/eq_effect.h"

#include <algorithm>
#include <cmath>

namespace tembra::fx {

namespace {

/** A band's frequency never reaches half the rate (a 20 kHz band on a 32 kHz transport). */
constexpr double kHighestFrequency = 0.49;
/** ln(1000): a ring that falls by e per time constant has fallen by 60 dB after this many. */
constexpr double kSixtyDbConstants = 6.907755278982137;
/** A section whose poles sit on the unit circle to the last digit is given this, not infinity. */
constexpr double kLongestRingSeconds = 30.0;

bool hasGain(uint32_t type) { return type == eq::kLowShelf || type == eq::kBell || type == eq::kHighShelf; }
bool isCut(uint32_t type) { return type == eq::kLowCut || type == eq::kHighCut; }

/** The seconds a section's own ring takes to fall by 60 dB. */
double ringOf(const BiquadCoefficients& section, double rate) {
    const double radius = section.poleRadius();
    if (radius <= 0.0) return 0.0;
    if (radius >= 1.0) return kLongestRingSeconds;
    return std::min(kLongestRingSeconds, kSixtyDbConstants / (-std::log(radius) * rate));
}

}  // namespace

EqEffect::EqEffect() {
    for (uint32_t b = 0; b < eq::kBands; ++b) {
        Band& band = bands_[b];
        const uint32_t base = eq::kPerBand * b;
        band.hz.snap(paramRange(TEMBRA_EFFECT_EQ, base + eq::kFrequencyHz).fallback);
        band.gainDb.snap(paramRange(TEMBRA_EFFECT_EQ, base + eq::kGainDb).fallback);
        band.width.snap(paramRange(TEMBRA_EFFECT_EQ, base + eq::kWidth).fallback);
        // Every band of a new equaliser is a shelf or a Bell at 0 dB: none sounds.
    }
}

void EqEffect::prepare(double rate) {
    rate_ = rate;
    fadeStep_ = static_cast<float>(1.0 / std::max(1.0, std::round(kChoiceFadeSeconds * rate)));
    for (Band& band : bands_) {
        band.hz.prepare(rate);
        band.gainDb.prepare(rate);
        band.width.prepare(rate);
    }
    reset();
}

void EqEffect::reset() {
    clock_.restart();
    for (Band& band : bands_) adopt(band);
    summarise();
    fresh_ = true;
}

void EqEffect::apply(const float* values) {
    for (uint32_t b = 0; b < eq::kBands; ++b) {
        Band& band = bands_[b];
        const float* at = values + eq::kPerBand * b;
        const uint32_t type = choiceOf(at[eq::kType], eq::kHighCut);
        Shape wanted;
        // Feature 015: a band whose gain a curve is moving stays in the sound where the curve passes 0 dB; at rest on
        // 0 dB its stage is out as under a hand (the feed has the settings applied again when the moving ends).
        const bool gainMoves = feedMoves(eq::kPerBand * b + eq::kGainDb);
        wanted.sounds = at[eq::kOn] >= 0.5f && !(hasGain(type) && at[eq::kGainDb] == 0.0f && !gainMoves);
        if (wanted.sounds) {
            wanted.type = type;
            if (isCut(type)) wanted.slope = choiceOf(at[eq::kSlope], eq::kDb24);
        }
        band.wanted = wanted;
        band.hz.setTarget(at[eq::kFrequencyHz]);
        band.gainDb.setTarget(at[eq::kGainDb]);
        band.width.setTarget(at[eq::kWidth]);
    }
    if (fresh_) {
        for (Band& band : bands_) adopt(band);
        summarise();
    }
}

void EqEffect::adopt(Band& band) {
    band.live = 0;
    band.fade = 1.0f;
    band.voice[1].count = 0;
    band.shape = band.wanted;
    band.hz.finish();
    band.gainDb.finish();
    band.width.finish();
    tune(band, 0);
}

void EqEffect::beginFade(Band& band) {
    band.live ^= 1u;
    band.fade = 0.0f;
    band.shape = band.wanted;
    // The voice coming in starts where the knobs point: the cross-fade is what is heard of the way there.
    band.hz.finish();
    band.gainDb.finish();
    band.width.finish();
    tune(band, 0);
}

void EqEffect::tune(Band& band, uint32_t frames) {
    Voice& voice = band.voice[band.live];
    if (!band.shape.sounds) {
        voice.count = 0;
        band.ring = 0.0;
        return;
    }
    const double hz = std::min(static_cast<double>(band.hz.value()), kHighestFrequency * rate_);
    BiquadCoefficients sections[2];
    const uint32_t count = bandSections(band.shape.type, hz, static_cast<double>(band.gainDb.value()),
                                        static_cast<double>(band.width.value()), band.shape.slope, rate_, sections);
    double ring = 0.0;
    for (uint32_t s = 0; s < count; ++s) {
        if (frames == 0) {
            voice.section[s].set(sections[s]);
            voice.section[s].reset();
        } else {
            voice.section[s].interpolateTo(sections[s], frames);
        }
        ring += ringOf(sections[s], rate_);
    }
    voice.count = count;
    band.ring = ring;
}

void EqEffect::stepControls() {
    for (uint32_t b = 0; b < eq::kBands; ++b) {
        Band& band = bands_[b];
        const uint32_t base = eq::kPerBand * b;
        if (band.fade >= 1.0f) {
            band.voice[band.live ^ 1u].count = 0;  // the voice that went out is done
            if (band.wanted != band.shape) {
                // Feature 015: a setting a curve moves is asked for at every tick, this one too; the voice coming in
                // starts where the curve is.
                landSetting(base + eq::kFrequencyHz, band.hz);
                landSetting(base + eq::kGainDb, band.gainDb);
                landSetting(base + eq::kWidth, band.width);
                beginFade(band);
                continue;
            }
        }
        if (!band.shape.sounds) {
            // Nothing of these settings is in the sound: there is nothing to smooth. One a curve moves is kept where
            // the curve is (feature 015).
            landSetting(base + eq::kFrequencyHz, band.hz);
            landSetting(base + eq::kGainDb, band.gainDb);
            landSetting(base + eq::kWidth, band.width);
            continue;
        }
        // Each of the three steps, whether or not another moved; one a curve moves takes the curve's value for the
        // end of this period (feature 015, rule 10), and the stages walk there as they walk to a step's value.
        bool moved = stepSetting(base + eq::kFrequencyHz, band.hz);
        moved = stepSetting(base + eq::kGainDb, band.gainDb) || moved;
        moved = stepSetting(base + eq::kWidth, band.width) || moved;
        if (moved) tune(band, ControlClock::kStride);
    }
    summarise();
}

void EqEffect::summarise() {
    bool sounding = false;
    double ring = 0.0;
    for (const Band& band : bands_) {
        sounding = sounding || band.fade < 1.0f || band.voice[band.live].count > 0;
        ring += band.ring;
    }
    sounding_ = sounding;
    ring_ = ring;
}

void EqEffect::process(float* stereo, uint32_t frames) {
    fresh_ = false;
    while (frames > 0) {
        if (clock_.atTick()) stepControls();
        const uint32_t n = std::min(frames, clock_.untilTick());
        if (sounding_) renderChunk(stereo, n);  // else the input is the output, untouched
        clock_.advance(n);
        rendered(n);
        stereo += 2 * static_cast<size_t>(n);
        frames -= n;
    }
}

void EqEffect::renderChunk(float* stereo, uint32_t frames) {
    // The bands in series in double precision; one conversion in and one out, whatever the number of bands.
    double work[2 * ControlClock::kStride];
    const uint32_t samples = 2 * frames;
    for (uint32_t i = 0; i < samples; ++i) work[i] = static_cast<double>(stereo[i]);

    for (Band& band : bands_) {
        Voice& incoming = band.voice[band.live];
        if (band.fade >= 1.0f) {
            for (uint32_t s = 0; s < incoming.count; ++s) incoming.section[s].process(work, frames);
            continue;
        }
        Voice& outgoing = band.voice[band.live ^ 1u];
        float fade = band.fade;
        for (uint32_t i = 0; i < frames; ++i) {
            double oldLeft = work[2 * i], oldRight = work[2 * i + 1];
            double newLeft = oldLeft, newRight = oldRight;
            for (uint32_t s = 0; s < outgoing.count; ++s) outgoing.section[s].processFrame(oldLeft, oldRight);
            for (uint32_t s = 0; s < incoming.count; ++s) incoming.section[s].processFrame(newLeft, newRight);
            fade = std::min(1.0f, fade + fadeStep_);
            const double weight = static_cast<double>(fade);
            work[2 * i] = oldLeft + weight * (newLeft - oldLeft);
            work[2 * i + 1] = oldRight + weight * (newRight - oldRight);
        }
        band.fade = fade;
    }

    for (uint32_t i = 0; i < samples; ++i) stereo[i] = static_cast<float>(work[i]);
}

}  // namespace tembra::fx
