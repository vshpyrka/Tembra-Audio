#include "effects/compressor_effect.h"

#include <algorithm>
#include <cmath>

namespace tembra::fx {

namespace {

constexpr float kDbPerNeper = 8.685889638065035f;     // 20 / ln 10: dB = this · ln(amplitude)
constexpr float kNepersPerDb = 0.11512925464970229f;  // ln 10 / 20: amplitude = exp(this · dB)
constexpr float kSilentDb = -120.0f;
/**
 * A release that has come within this of 0 dB while nothing asks for reduction is over: the peak follower and, once
 * it has, the smoothed reduction rest on exactly 0, the meter with them, and no sample is multiplied any more (a
 * ten-thousandth of a decibel is a factor of 1.00001).
 */
constexpr double kRestDb = 1e-4;

float defaultOf(uint32_t index) { return paramRange(TEMBRA_EFFECT_COMPRESSOR, index).fallback; }

/** The ratio as the slope of the reduction above the knee: 0 at 1:1, −0.75 at 4:1. */
float slopeOf(float ratio) { return 1.0f / ratio - 1.0f; }

/** 1 − α for a time constant of [ms] at [rate]: the part of the way covered in one frame. */
double perFrame(float ms, double rate) { return 1.0 - std::exp(-1.0 / (static_cast<double>(ms) / 1000.0 * rate)); }

}  // namespace

CompressorEffect::CompressorEffect()
    : attackMs_(defaultOf(compressor::kAttackMs)), releaseMs_(defaultOf(compressor::kReleaseMs)) {
    threshold_.snap(defaultOf(compressor::kThresholdDb));
    slope_.snap(slopeOf(defaultOf(compressor::kRatio)));
    knee_.snap(defaultOf(compressor::kKneeDb));
    makeup_.snap(defaultOf(compressor::kMakeupDb));
    snapControls();
}

void CompressorEffect::prepare(double rate) {
    rate_ = rate;
    threshold_.prepare(rate);
    slope_.prepare(rate);
    knee_.prepare(rate);
    makeup_.prepare(rate);
    findBallistics();
    primeFrames_ = static_cast<uint32_t>(std::max(1.0, std::round(kPrimeSeconds * rate_)));
    reset();
}

void CompressorEffect::findBallistics() {
    // The gain comes back through the follower and then through the attack's smoothing, and Release is the whole way:
    // the follower's share of it is what the attack leaves, and never under half (the header, "What Release is").
    const float followerMs = std::max(kLeastFollower * releaseMs_, releaseMs_ - attackMs_);
    attack_ = perFrame(attackMs_, rate_);
    follower_ = perFrame(followerMs, rate_);
    attackSeconds_ = static_cast<double>(attackMs_) / 1000.0;
    followerSeconds_ = static_cast<double>(followerMs) / 1000.0;
}

void CompressorEffect::reset() {
    clock_.restart();
    snapControls();
    held_ = 0.0;
    reduction_ = 0.0;
    priming_ = primeFrames_;  // the first frames that pass prime the detector
    deepest_ = 0.0;
    peak_ = 0.0f;
    fresh_ = true;
}

void CompressorEffect::apply(const float* values) {
    threshold_.setTarget(values[compressor::kThresholdDb]);
    slope_.setTarget(slopeOf(values[compressor::kRatio]));
    knee_.setTarget(values[compressor::kKneeDb]);
    makeup_.setTarget(values[compressor::kMakeupDb]);
    if (values[compressor::kAttackMs] != attackMs_ || values[compressor::kReleaseMs] != releaseMs_) {
        attackMs_ = values[compressor::kAttackMs];
        releaseMs_ = values[compressor::kReleaseMs];
        findBallistics();  // the follower's time constant is made of both
    }
    if (fresh_) snapControls();
}

void CompressorEffect::snapControls() {
    threshold_.finish();
    slope_.finish();
    knee_.finish();
    makeup_.finish();
    thresholdRamp_.snap(threshold_.value());
    slopeRamp_.snap(slope_.value());
    kneeRamp_.snap(knee_.value());
    makeupRamp_.snap(makeup_.value());
    findQuietBelow();
}

void CompressorEffect::stepControls() {
    // Feature 015 (rule 10): a setting a curve moves follows the curve's value for the end of this period in place of
    // its step. The ratio's smoother runs along the slope 1/R - 1: the curve's ratio is turned into it, and a way to
    // the curve is gone along the slope as a hand's is, within the slopes of the ratio's range.
    stepSetting(compressor::kThresholdDb, threshold_);
    float fed = 0.0f;
    automation::FedTick ratio;
    if (fedTick(compressor::kRatio, ratio)) {
        const bool onItsWay = ratio.anew ? slope_.follow(slopeOf(ratio.exact), slopeOf(ratio.against)) : slope_.follow(slopeOf(ratio.exact));
        if (onItsWay) {
            const ParamRange range = paramRange(TEMBRA_EFFECT_COMPRESSOR, compressor::kRatio);
            const float steepest = slopeOf(range.max);
            const float flattest = slopeOf(range.min);
            if (slope_.value() < steepest) {
                slope_.pin(steepest);
            } else if (slope_.value() > flattest) {
                slope_.pin(flattest);
            }
        }
        fedTook(compressor::kRatio, onItsWay);
    } else {
        slope_.step();
    }
    stepSetting(compressor::kKneeDb, knee_);
    stepSetting(compressor::kMakeupDb, makeup_);
    // Attack and release have no way of their own: a curve's value is taken as a setter's is.
    bool times = false;
    if (fedTarget(compressor::kAttackMs, fed) && fed != attackMs_) {
        attackMs_ = fed;
        times = true;
    }
    if (fedTarget(compressor::kReleaseMs, fed) && fed != releaseMs_) {
        releaseMs_ = fed;
        times = true;
    }
    if (times) findBallistics();
    thresholdRamp_.aim(threshold_.value());
    slopeRamp_.aim(slope_.value());
    kneeRamp_.aim(knee_.value());
    makeupRamp_.aim(makeup_.value());
    findQuietBelow();
}

void CompressorEffect::findQuietBelow() {
    // The knee begins at T − W/2. Both cross the period in straight lines, so the lower of its two ends is under every
    // frame's: a frame quieter than that is not reduced, and its logarithm need not be taken.
    const float db = std::min(thresholdRamp_.value - 0.5f * kneeRamp_.value, thresholdRamp_.target - 0.5f * kneeRamp_.target);
    if (db == quietBelowDb_) return;
    quietBelowDb_ = db;
    quietBelow_ = std::max(kFloor, std::exp(kNepersPerDb * db));
}

void CompressorEffect::process(float* stereo, uint32_t frames) {
    fresh_ = false;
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

void CompressorEffect::renderChunk(float* stereo, uint32_t frames) {
    float threshold = thresholdRamp_.value;
    float slope = slopeRamp_.value;
    float knee = kneeRamp_.value;
    float makeup = makeupRamp_.value;
    const float thresholdStep = thresholdRamp_.step;
    const float slopeStep = slopeRamp_.step;
    const float kneeStep = kneeRamp_.step;
    const float makeupStep = makeupRamp_.step;
    const float quietBelow = quietBelow_;
    const double attack = attack_;
    const double letGo = follower_;
    double held = held_;
    double reduction = reduction_;
    uint32_t priming = priming_;
    double deepest = deepest_;
    float peakSeen = peak_;

    for (uint32_t i = 0; i < frames; ++i) {
        threshold += thresholdStep;
        slope += slopeStep;
        knee += kneeStep;
        makeup += makeupStep;

        const float left = stereo[2 * i];
        const float right = stereo[2 * i + 1];
        const float peak = std::max(std::fabs(left), std::fabs(right));
        if (peak > peakSeen) peakSeen = peak;

        // The gain computer: how far the curve lies under the input at this frame's level.
        double wanted = 0.0;
        if (peak > quietBelow) {
            const float over = kDbPerNeper * std::log(peak) - threshold;
            const float half = 0.5f * knee;
            if (over >= half) {
                wanted = static_cast<double>(slope * over);
            } else if (over > -half) {
                const float into = over + half;
                wanted = static_cast<double>(slope * into * into / (2.0f * knee));
            }
        }

        // The peak follower: a frame that asks for more reduction is taken at once; what is held is let go toward a
        // frame that asks for less with the follower's time constant (Release less the Attack: findBallistics()).
        if (wanted < held) {
            held = wanted;
        } else {
            held += (wanted - held) * letGo;
            if (wanted == 0.0 && held > -kRestDb) held = 0.0;
        }
        // The attack smooths what is held; the first frames after reset() take it as it is (the primed start).
        if (priming > 0) {
            --priming;
            reduction = held;
        } else {
            reduction += (held - reduction) * attack;
            if (held == 0.0 && reduction > -kRestDb) reduction = 0.0;
        }
        if (reduction < deepest) deepest = reduction;

        const float totalDb = static_cast<float>(reduction) + makeup;
        if (totalDb != 0.0f) {
            const float gain = std::exp(kNepersPerDb * totalDb);
            stereo[2 * i] = left * gain;
            stereo[2 * i + 1] = right * gain;
        }
    }

    thresholdRamp_.value = threshold;
    slopeRamp_.value = slope;
    kneeRamp_.value = knee;
    makeupRamp_.value = makeup;
    held_ = held;
    reduction_ = reduction;
    priming_ = priming;
    deepest_ = deepest;
    peak_ = peakSeen;
}

bool CompressorEffect::readings(float& reductionDb, float& inputDb) {
    reductionDb = static_cast<float>(deepest_);
    inputDb = peak_ > kFloor ? std::max(kSilentDb, kDbPerNeper * std::log(peak_)) : kSilentDb;
    deepest_ = 0.0;
    peak_ = 0.0f;
    return true;
}

}  // namespace tembra::fx
