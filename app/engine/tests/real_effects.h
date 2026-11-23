// The engine's own five effects in the tests that need them together with the pool, the racks and the renderer
// (feature 013, T020 to T022, T026): the factory, a wrapper that counts what a rack does with one of them, the pink
// noise the idle, fuzz and timing tests feed them, and the reference chain's presets from the oracle's fixtures.
// test_effects.h holds the effects the tests define themselves; this file holds what stands around the real ones.
#ifndef TEMBRA_TESTS_REAL_EFFECTS_H
#define TEMBRA_TESTS_REAL_EFFECTS_H

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <memory>
#include <string_view>
#include <vector>

#include "effects/compressor_effect.h"
#include "effects/delay_effect.h"
#include "effects/distortion_effect.h"
#include "effects/effect.h"
#include "effects/effect_kinds.h"
#include "effects/eq_effect.h"
#include "effects/reverb_effect.h"
#include "fixtures/effect_fixtures.h"
#include "tembra_engine.h"
#include "test_effects.h"

namespace tembra::testfx {

/** A new effect of [kind] (TEMBRA_EFFECT_DISTORTION .. TEMBRA_EFFECT_DELAY), not yet prepared; null for any other. */
inline std::unique_ptr<tembra::fx::Effect> makeReal(uint32_t kind) {
    switch (kind) {
        case TEMBRA_EFFECT_DISTORTION: return std::make_unique<tembra::fx::DistortionEffect>();
        case TEMBRA_EFFECT_EQ: return std::make_unique<tembra::fx::EqEffect>();
        case TEMBRA_EFFECT_COMPRESSOR: return std::make_unique<tembra::fx::CompressorEffect>();
        case TEMBRA_EFFECT_REVERB: return std::make_unique<tembra::fx::ReverbEffect>();
        case TEMBRA_EFFECT_DELAY: return std::make_unique<tembra::fx::DelayEffect>();
        default: return nullptr;
    }
}

inline const char* nameOf(uint32_t kind) {
    switch (kind) {
        case TEMBRA_EFFECT_DISTORTION: return "Distortion";
        case TEMBRA_EFFECT_EQ: return "Parametric EQ";
        case TEMBRA_EFFECT_COMPRESSOR: return "Compressor";
        case TEMBRA_EFFECT_REVERB: return "Reverb";
        case TEMBRA_EFFECT_DELAY: return "Delay";
        default: return "?";
    }
}

/**
 * One of the engine's effects behind a Probe: every call goes on to the effect it holds and is counted, so a test sees
 * when a rack processed, reset and skipped a real effect. Its kind is the held effect's, so the pool gives it that
 * kind's settings, ranges and defaults (EffectPool::adoptForTest).
 */
class WatchedEffect final : public tembra::fx::Effect {
public:
    WatchedEffect(std::unique_ptr<tembra::fx::Effect> inner, Probe* probe) : inner_(std::move(inner)), probe_(probe) {}
    WatchedEffect(uint32_t kind, Probe* probe) : WatchedEffect(makeReal(kind), probe) {}
    ~WatchedEffect() override { probe_->destroyed = true; }

    uint32_t kind() const override { return inner_->kind(); }
    void prepare(double rate) override {
        ++probe_->prepares;
        probe_->rate = rate;
        probe_->prepareThread = std::this_thread::get_id();
        inner_->prepare(rate);
    }
    void reset() override {
        ++probe_->resets;
        inner_->reset();
    }
    void apply(const float* values) override {
        ++probe_->applies;
        for (uint32_t i = 0; i < tembra::fx::kMaxParams; ++i) probe_->values[i] = values[i];
        inner_->apply(values);
    }
    void setFramesPerBeat(double framesPerBeat) override {
        ++probe_->tempoCalls;
        probe_->framesPerBeat = framesPerBeat;
        inner_->setFramesPerBeat(framesPerBeat);
    }
    void process(float* stereo, uint32_t frames) override {
        ++probe_->processCalls;
        probe_->frames += frames;
        if (frames > probe_->largestCall) probe_->largestCall = frames;
        inner_->process(stereo, frames);
    }
    double ringSeconds() const override { return inner_->ringSeconds(); }
    uint32_t latencyFrames() const override { return inner_->latencyFrames(); }
    bool holdsSound() const override { return inner_->holdsSound(); }
    bool readings(float& reductionDb, float& inputDb) override {
        ++probe_->readingsCalls;
        return inner_->readings(reductionDb, inputDb);
    }

private:
    std::unique_ptr<tembra::fx::Effect> inner_;
    Probe* probe_;
};

/** The DSP contract's defaults of [kind], in its parameter order. */
inline std::vector<float> defaultsOf(uint32_t kind) {
    std::vector<float> values(tembra::fx::paramCount(kind));
    for (uint32_t i = 0; i < values.size(); ++i) values[i] = tembra::fx::paramRange(kind, i).fallback;
    return values;
}

/** The values of the preset [name] of [kind] from the oracle's fixtures (tests/fixtures/effect_fixtures.h); empty when there is none. */
inline std::vector<float> presetOf(uint32_t kind, std::string_view name) {
    const auto find = [name](const auto& table) {
        for (const auto& row : table) {
            if (row.name == name) return std::vector<float>(row.values.begin(), row.values.end());
        }
        return std::vector<float>{};
    };
    switch (kind) {
        case TEMBRA_EFFECT_DISTORTION: return find(tembra::fixtures::kDistortionPresets);
        case TEMBRA_EFFECT_EQ: return find(tembra::fixtures::kEqPresets);
        case TEMBRA_EFFECT_COMPRESSOR: return find(tembra::fixtures::kCompressorPresets);
        case TEMBRA_EFFECT_REVERB: return find(tembra::fixtures::kReverbPresets);
        case TEMBRA_EFFECT_DELAY: return find(tembra::fixtures::kDelayPresets);
        default: return {};
    }
}

/** One effect of the reference chain: its kind and its preset. */
struct ChainLink {
    uint32_t kind;
    const char* preset;
};

/**
 * The reference chain (T026, SC-007), first to last: one of each effect at the presets Warm Tube, Vocal Presence,
 * Punchy, Small Room and Slapback. The device and simulator tests build the same chain from the same numbers
 * (TestEffects.referenceChain in :shared:engine's commonTest).
 */
inline constexpr ChainLink kReferenceChain[5] = {
    {TEMBRA_EFFECT_DISTORTION, "Warm Tube"},   {TEMBRA_EFFECT_EQ, "Vocal Presence"}, {TEMBRA_EFFECT_COMPRESSOR, "Punchy"},
    {TEMBRA_EFFECT_REVERB, "Small Room"},      {TEMBRA_EFFECT_DELAY, "Slapback"},
};

/**
 * Pink noise from a seed: white noise from a 64-bit xorshift generator (the same samples on every machine and standard
 * library) through Paul Kellet's filter (-3 dB per octave from about 10 Hz up), scaled to an rms of a quarter of
 * [peak] and held inside +-[peak]. The hold touches about one sample in forty thousand (measured over ten million:
 * the noise's own largest sample is 4.97 times its rms), so the level a test names is exact at the top and true on
 * average: rms = peak - 12 dB.
 */
class PinkNoise {
public:
    explicit PinkNoise(uint64_t seed, float peak = 1.0f) : state_(seed == 0 ? 0x9e3779b97f4a7c15ull : seed), peak_(peak) {
        for (int i = 0; i < 4096; ++i) next();  // the slowest pole has settled
    }

    float next() {
        const double white = uniform();
        b_[0] = 0.99886 * b_[0] + white * 0.0555179;
        b_[1] = 0.99332 * b_[1] + white * 0.0750759;
        b_[2] = 0.96900 * b_[2] + white * 0.1538520;
        b_[3] = 0.86650 * b_[3] + white * 0.3104856;
        b_[4] = 0.55000 * b_[4] + white * 0.5329522;
        b_[5] = -0.7616 * b_[5] - white * 0.0168980;
        const double pink = b_[0] + b_[1] + b_[2] + b_[3] + b_[4] + b_[5] + b_[6] + white * 0.5362;
        b_[6] = white * 0.115926;
        const float sample = static_cast<float>(pink * kUnitRms) * 0.25f * peak_;
        return std::min(peak_, std::max(-peak_, sample));
    }

    /** [frames] of the noise on both sides alike, interleaved stereo. */
    void fill(float* stereo, uint32_t frames) {
        for (uint32_t i = 0; i < frames; ++i) stereo[2 * i] = stereo[2 * i + 1] = next();
    }

    float peak() const { return peak_; }

private:
    /** 1 / the filter's rms for white noise uniform in +-1 (measured over ten million samples: 1.7697). */
    static constexpr double kUnitRms = 1.0 / 1.7697;

    double uniform() {
        state_ ^= state_ >> 12;
        state_ ^= state_ << 25;
        state_ ^= state_ >> 27;
        const uint64_t bits = state_ * 0x2545f4914f6cdd1dull;
        return static_cast<double>(bits >> 11) * (2.0 / 9007199254740992.0) - 1.0;  // 53 bits into [-1, 1)
    }

    uint64_t state_;
    float peak_;
    double b_[7] = {};
};

/** A whole-number generator for the tests' random choices: the same sequence everywhere. */
class Dice {
public:
    explicit Dice(uint64_t seed) : state_(seed == 0 ? 0x9e3779b97f4a7c15ull : seed) {}

    uint64_t bits() {
        state_ ^= state_ >> 12;
        state_ ^= state_ << 25;
        state_ ^= state_ >> 27;
        return state_ * 0x2545f4914f6cdd1dull;
    }
    /** A whole number in [0, below). */
    uint32_t below(uint32_t below) { return static_cast<uint32_t>((bits() >> 32) % below); }
    /** A number in [0, 1). */
    double unit() { return static_cast<double>(bits() >> 11) * (1.0 / 9007199254740992.0); }
    /** A number in [low, high). */
    float between(float low, float high) { return low + static_cast<float>(unit()) * (high - low); }

private:
    uint64_t state_;
};

inline float peakOf(const std::vector<float>& samples, size_t from = 0, size_t to = SIZE_MAX) {
    float peak = 0.0f;
    for (size_t i = from; i < std::min(to, samples.size()); ++i) peak = std::max(peak, std::fabs(samples[i]));
    return peak;
}

inline bool allFinite(const std::vector<float>& samples) {
    for (const float sample : samples) {
        if (!std::isfinite(sample)) return false;
    }
    return true;
}

}  // namespace tembra::testfx

#endif  // TEMBRA_TESTS_REAL_EFFECTS_H
