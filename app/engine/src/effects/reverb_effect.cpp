#include "effects/reverb_effect.h"

#include <algorithm>
#include <cmath>

namespace tembra::fx {

namespace {

constexpr double kPi = 3.14159265358979323846;
/** ln(1000): the fall of an amplitude by 60 dB. */
constexpr double kLn1000 = 6.907755278982137;
/** 20 / ln(10): the shelf's gain in dB, 40 log10(A), from the logarithm of its energy gain A^2. */
constexpr double kDbPerNeperOfEnergy = 8.685889638065035;
/** The highs' decay is never shorter (contract "Reverb"). */
constexpr double kShortestHighsSeconds = 0.1;
/** How much of the decay Damping takes from the highs at 100 %. */
constexpr double kDampingDepth = 0.85;

/**
 * The diffusers: Schroeder all-passes, short enough that their own ring (ten times the longest, 54 ms) stays well
 * inside the shortest Decay of 0.2 s, and of lengths that share no factor.
 */
constexpr double kDiffuserSeconds[ReverbEffect::kDiffusers] = {0.00131, 0.00227, 0.00367, 0.00539};
constexpr float kDiffusion = 0.5f;

constexpr float kStepPerFrame = 1.0f / static_cast<float>(ControlClock::kStride);

/** The highs' decay in seconds for a ring that falls at [fall] = 1 / Decay (contract "Reverb"). */
double highsSecondsFor(double fall, double damping) {
    return std::max(kShortestHighsSeconds, (1.0 - kDampingDepth * damping) / fall);
}

/** A section's five numbers as a move of nothing. */
BiquadCoefficients noStep() {
    BiquadCoefficients none;
    none.b0 = 0.0;
    return none;
}

bool isPrime(uint32_t n) {
    if (n < 2) return false;
    for (uint32_t d = 2; d * d <= n; ++d) {
        if (n % d == 0) return false;
    }
    return true;
}

/** The prime nearest to [target] inside [low, high]; [target] held inside the range where it holds no prime. */
uint32_t nearestPrime(uint32_t target, uint32_t low, uint32_t high) {
    if (high < low) high = low;
    target = std::min(std::max(target, low), high);
    for (uint32_t away = 0; away <= high - low; ++away) {
        if (target + away <= high && isPrime(target + away)) return target + away;
        if (target >= low + away && isPrime(target - away)) return target - away;
    }
    return target;
}

/** A setting as apply() takes it: inside its range, and the value it had when what arrives is not a number. */
float saneSetting(uint32_t index, float value, float current) {
    return std::isnan(value) ? current : clampParam(TEMBRA_EFFECT_REVERB, index, value);
}

}  // namespace

ReverbEffect::ReverbEffect() {
    decaySeconds_ = paramRange(TEMBRA_EFFECT_REVERB, reverb::kDecaySeconds).fallback;
    fall_.snap(1.0f / decaySeconds_);
    preDelayMs_.snap(paramRange(TEMBRA_EFFECT_REVERB, reverb::kPreDelayMs).fallback);
    damping_.snap(paramRange(TEMBRA_EFFECT_REVERB, reverb::kDamping).fallback);
    mix_.snap(paramRange(TEMBRA_EFFECT_REVERB, reverb::kMix).fallback);
}

void ReverbEffect::prepare(double rate) {
    rate_ = rate;
    fall_.prepare(rate);
    preDelayMs_.prepare(rate, kPreDelayGlideSeconds);
    damping_.prepare(rate);
    mix_.prepare(rate);

    // Eight primes spread evenly on a logarithmic scale between 29 and 56 ms: distinct primes share no factor.
    const uint32_t shortest = static_cast<uint32_t>(std::ceil(kShortestLineSeconds * rate));
    const uint32_t longest = static_cast<uint32_t>(std::floor(kLongestLineSeconds * rate));
    const double first = kShortestLineSeconds * 1.02;
    const double last = kLongestLineSeconds * 0.99;
    std::array<uint32_t, kLines> sorted{};
    uint32_t above = shortest;
    for (uint32_t i = 0; i < kLines; ++i) {
        const double seconds = first * std::pow(last / first, static_cast<double>(i) / static_cast<double>(kLines - 1));
        sorted[i] = nearestPrime(static_cast<uint32_t>(std::llround(seconds * rate)), above, longest);
        above = sorted[i] + 1;
    }
    // Even lines sound on the left and odd lines on the right: each side gets short and long lines alike.
    static constexpr uint32_t kOrder[kLines] = {0, 1, 3, 2, 4, 5, 7, 6};
    for (uint32_t i = 0; i < kLines; ++i) {
        lineFrames_[i] = sorted[kOrder[i]];
        line_[i].prepare(lineFrames_[i]);
    }

    uint32_t longer = 2;
    for (uint32_t i = 0; i < kDiffusers; ++i) {
        const uint32_t target = static_cast<uint32_t>(std::llround(kDiffuserSeconds[i] * rate));
        diffuserFrames_[i] = nearestPrime(target, longer, std::max(longer, shortest - 1));
        longer = diffuserFrames_[i] + 1;
        diffuser_[i].prepare(diffuserFrames_[i]);
    }
    lastRight_.prepare(diffuserFrames_[kDiffusers - 1]);

    // The read is one frame behind the write and interpolates toward one more.
    const double longestPreDelay = static_cast<double>(paramRange(TEMBRA_EFFECT_REVERB, reverb::kPreDelayMs).max) * 0.001;
    preDelay_.prepare(static_cast<uint32_t>(std::ceil(longestPreDelay * rate)) + 2);

    // A line of d seconds hands its side one unit of energy every d seconds, falling by 60 dB over Decay: summed over
    // the ring that is outGain^2 * sum(1 / d) * Decay / (2 ln 1000), which is 1 at kUnitySeconds.
    for (uint32_t side = 0; side < 2; ++side) {
        double passesPerSecond = 0.0;
        for (uint32_t i = side; i < kLines; i += 2) passesPerSecond += rate / static_cast<double>(lineFrames_[i]);
        outGain_[side] = static_cast<float>(std::sqrt(2.0 * kLn1000 / (kUnitySeconds * passesPerSecond)));
    }

    // The absorption's shelf (the header): its midpoint an octave under the pitch where the highs' decay is held, and
    // the two pitches the filter is exact at as the cookbook's prototype sees them, squared: m for the middle (1 kHz)
    // and v for the highs (6 kHz), both over the midpoint. The slope S = 1 / (1 - m) leaves the middle at the low
    // pitches' level for every gain; the gain for a cut at the highs is absorptionFor()'s to find.
    highsHz_ = std::min(kHighsHz, 0.4 * rate);
    shelfHz_ = highsHz_ / kShelfBelowHighs;
    const double shelfTan = std::tan(kPi * shelfHz_ / rate);
    const double mids = std::tan(kPi * highsHz_ / (kMidsBelowHighs * rate)) / shelfTan;
    const double highs = std::tan(kPi * highsHz_ / rate) / shelfTan;
    const double m = mids * mids;
    const double v = highs * highs;
    shelfSlope_ = 1.0 / (1.0 - m);
    shelfSquare_ = v * (v - m);
    shelfLinear_ = 1.0 - m * v;

    reset();
}

void ReverbEffect::reset() {
    preDelay_.reset();
    for (DelayLine& diffuser : diffuser_) diffuser.reset();
    lastRight_.reset();
    for (DelayLine& line : line_) line.reset();
    state1_.fill(0.0);
    state2_.fill(0.0);
    settle();
    clock_.restart();
    fresh_ = true;
}

void ReverbEffect::apply(const float* values) {
    decaySeconds_ = saneSetting(reverb::kDecaySeconds, values[reverb::kDecaySeconds], decaySeconds_);
    fall_.setTarget(1.0f / decaySeconds_);
    preDelayMs_.setTarget(saneSetting(reverb::kPreDelayMs, values[reverb::kPreDelayMs], preDelayMs_.target()));
    damping_.setTarget(saneSetting(reverb::kDamping, values[reverb::kDamping], damping_.target()));
    mix_.setTarget(saneSetting(reverb::kMix, values[reverb::kMix], mix_.target()));
    if (fresh_) settle();  // nothing has sounded yet
}

double ReverbEffect::ringSeconds() const {
    return static_cast<double>(preDelayMs_.target()) * 0.001 + static_cast<double>(decaySeconds_);
}

BiquadCoefficients ReverbEffect::absorptionFor(double seconds, double fall, double highsSeconds) const {
    // What a pass costs the highs more than the lows, as a ratio of energies: 10^(-6 d / rate * (1 / decayHigh -
    // 1 / decay)). The shelf's energy gain x = A^2 for which its level at the highs' pitch is that ratio P solves
    // v (v - m) x^2 + (1 - m v) (1 - P) x - P v (v - m) = 0 (the header); written so that nothing is lost where P is
    // small. No cut is no shelf.
    const double more = 1.0 / highsSeconds - fall;
    double shelfDb = 0.0;
    if (more > 0.0) {
        const double power = std::exp(-2.0 * kLn1000 * seconds * more);
        const double linear = shelfLinear_ * (1.0 - power);
        const double x = 2.0 * shelfSquare_ * power / (linear + std::sqrt(linear * linear + 4.0 * shelfSquare_ * shelfSquare_ * power));
        shelfDb = std::max(kDbPerNeperOfEnergy * std::log(x), -kDeepestShelfDb);
    }
    BiquadCoefficients filter = BiquadCoefficients::highShelf(shelfHz_, shelfDb, rate_, shelfSlope_);
    // The lows' and the middle's share: 10^(-3 d / (rate decay)).
    const double gain = std::exp(-kLn1000 * seconds * fall);
    filter.b0 *= gain;
    filter.b1 *= gain;
    filter.b2 *= gain;
    return filter;
}

ReverbEffect::Design ReverbEffect::designFor(double fall, double damping) const {
    const double highsSeconds = highsSecondsFor(fall, damping);
    Design design;
    double share = 0.0;
    for (uint32_t i = 0; i < kLines; ++i) {
        const double seconds = static_cast<double>(lineFrames_[i]) / rate_;
        design.absorption[i] = absorptionFor(seconds, fall, highsSeconds);
        // One pass through the line costs this much energy at the low pitches, in nepers; the energy the line owes
        // its side before its first pass has come round, under the same fall.
        const double loss = 2.0 * kLn1000 * seconds * fall;
        const double owed = -std::expm1(-loss) / loss;
        const double out = static_cast<double>(outGain_[i & 1u]);
        share += out * out * owed;
    }
    design.direct = static_cast<float>(std::sqrt(0.5 * share));
    return design;
}

BiquadCoefficients ReverbEffect::absorption(uint32_t line, double decaySeconds, double damping) const {
    const double fall = 1.0 / decaySeconds;
    return absorptionFor(static_cast<double>(lineFrames_[line]) / rate_, fall, highsSecondsFor(fall, damping));
}

void ReverbEffect::settle() {
    fall_.finish();
    preDelayMs_.finish();
    damping_.finish();
    mix_.finish();
    end_ = designFor(static_cast<double>(fall_.value()), static_cast<double>(damping_.value()));
    now_ = end_;
    absorptionStep_.fill(noStep());
    directStep_ = 0.0f;
    gliding_ = false;
    preEnd_ = static_cast<double>(preDelayMs_.value()) * 0.001 * rate_;
    preNow_ = preEnd_;
    preStep_ = 0.0;
    mixEnd_ = mix_.value();
    mixNow_ = mixEnd_;
    mixStep_ = 0.0f;
}

void ReverbEffect::stepControls() {
    if (gliding_) now_ = end_;  // the last period's walk lands exactly
    preNow_ = preEnd_;
    mixNow_ = mixEnd_;

    // Feature 015 (rule 10): a setting a curve moves follows the curve's value for the end of this period in place of
    // its step. Decay's smoother runs along 1 / decay: the curve's seconds are turned into it, and a way to the curve
    // is gone along it as a hand's is, within the range's own. The decay the effect answers for is the curve's.
    bool fallMoved = false;
    float fed = 0.0f;
    automation::FedTick decay;
    if (fedTick(reverb::kDecaySeconds, decay)) {
        const float before = fall_.value();
        decaySeconds_ = decay.exact;
        const bool onItsWay = decay.anew ? fall_.follow(1.0f / decay.exact, 1.0f / decay.against) : fall_.follow(1.0f / decay.exact);
        if (onItsWay) {
            const ParamRange range = paramRange(TEMBRA_EFFECT_REVERB, reverb::kDecaySeconds);
            if (fall_.value() < 1.0f / range.max) {
                fall_.pin(1.0f / range.max);
            } else if (fall_.value() > 1.0f / range.min) {
                fall_.pin(1.0f / range.min);
            }
        }
        fedTook(reverb::kDecaySeconds, onItsWay);
        fallMoved = fall_.value() != before;
    } else {
        fallMoved = fall_.step();
    }
    const bool dampingMoved = stepSetting(reverb::kDamping, damping_);
    if (fallMoved || dampingMoved) {
        // The absorption for where the two smoothers stand now, and a straight walk to it over this period.
        end_ = designFor(static_cast<double>(fall_.value()), static_cast<double>(damping_.value()));
        const double perFrame = static_cast<double>(kStepPerFrame);
        for (uint32_t i = 0; i < kLines; ++i) {
            const BiquadCoefficients& from = now_.absorption[i];
            const BiquadCoefficients& to = end_.absorption[i];
            BiquadCoefficients& step = absorptionStep_[i];
            step.b0 = (to.b0 - from.b0) * perFrame;
            step.b1 = (to.b1 - from.b1) * perFrame;
            step.b2 = (to.b2 - from.b2) * perFrame;
            step.a1 = (to.a1 - from.a1) * perFrame;
            step.a2 = (to.a2 - from.a2) * perFrame;
        }
        directStep_ = (end_.direct - now_.direct) * kStepPerFrame;
        gliding_ = true;
    } else {
        gliding_ = false;  // at rest on end_: nothing is added to the numbers
    }
    // The pre-delay has a way of its own to a new value, 60 ms long: a curve's value is the target of that glide.
    if (fedTarget(reverb::kPreDelayMs, fed)) preDelayMs_.setTarget(fed);
    if (preDelayMs_.step()) preEnd_ = static_cast<double>(preDelayMs_.value()) * 0.001 * rate_;
    if (stepSetting(reverb::kMix, mix_)) mixEnd_ = mix_.value();

    preStep_ = (preEnd_ - preNow_) * static_cast<double>(kStepPerFrame);
    mixStep_ = (mixEnd_ - mixNow_) * kStepPerFrame;
}

void ReverbEffect::process(float* stereo, uint32_t frames) {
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

void ReverbEffect::renderChunk(float* stereo, uint32_t frames) {
    // A Mix resting on 0 leaves the samples as they are; the network still hears the sound, so that turning Mix up
    // finds the ring of what was just played.
    const bool dryOnly = mixNow_ == 0.0f && mixStep_ == 0.0f;
    const bool gliding = gliding_;
    constexpr float kHouseholder = 2.0f / static_cast<float>(kLines);

    for (uint32_t frame = 0; frame < frames; ++frame) {
        const float dryLeft = stereo[2 * frame];
        const float dryRight = stereo[2 * frame + 1];

        // Mono sum, then the pre-delay: written first, so a pre-delay of 0 reads the frame just written.
        preDelay_.write(0.5f * (dryLeft + dryRight));
        float sound = preDelay_.readInterpolated(preNow_ + 1.0);
        preNow_ += preStep_;

        // Four all-passes in series, v[n] = x[n] + g v[n - D], y[n] = v[n - D] - g v[n]. The fourth is there once per
        // side with g mirrored: the same length and the same level at every pitch, another phase.
        for (uint32_t i = 0; i + 1 < kDiffusers; ++i) {
            const float delayed = diffuser_[i].read(diffuserFrames_[i]);
            const float fed = sound + kDiffusion * delayed;
            diffuser_[i].write(fed);
            sound = delayed - kDiffusion * fed;
        }
        const uint32_t lastFrames = diffuserFrames_[kDiffusers - 1];
        const float delayedLeft = diffuser_[kDiffusers - 1].read(lastFrames);
        const float fedLeft = sound + kDiffusion * delayedLeft;
        diffuser_[kDiffusers - 1].write(fedLeft);
        const float delayedRight = lastRight_.read(lastFrames);
        const float fedRight = sound - kDiffusion * delayedRight;
        lastRight_.write(fedRight);
        const float side[2] = {delayedLeft - kDiffusion * fedLeft, delayedRight + kDiffusion * fedRight};

        // The network: each line's return through its absorption filter (a section in transposed direct form II), the
        // returns mixed by I - (2/N) 1 1^T.
        float returned[kLines];
        float sum = 0.0f;
        for (uint32_t i = 0; i < kLines; ++i) {
            const double tap = static_cast<double>(line_[i].read(lineFrames_[i]));
            const BiquadCoefficients& filter = now_.absorption[i];
            const double out = filter.b0 * tap + state1_[i];
            state1_[i] = filter.b1 * tap - filter.a1 * out + state2_[i];
            state2_[i] = filter.b2 * tap - filter.a2 * out;
            returned[i] = static_cast<float>(out);
            sum += returned[i];
        }
        const float shared = kHouseholder * sum;
        for (uint32_t i = 0; i < kLines; ++i) line_[i].write(side[i & 1u] + returned[i] - shared);

        if (!dryOnly) {
            const float wetLeft =
                now_.direct * side[0] + outGain_[0] * (returned[0] - returned[2] + returned[4] - returned[6]);
            const float wetRight =
                now_.direct * side[1] + outGain_[1] * (returned[1] - returned[3] + returned[5] - returned[7]);
            stereo[2 * frame] = (1.0f - mixNow_) * dryLeft + mixNow_ * wetLeft;
            stereo[2 * frame + 1] = (1.0f - mixNow_) * dryRight + mixNow_ * wetRight;
        }
        if (gliding) {
            // Decay or Damping is on its way: the absorption's numbers and the diffusers' share walk on by one frame.
            for (uint32_t i = 0; i < kLines; ++i) {
                BiquadCoefficients& filter = now_.absorption[i];
                const BiquadCoefficients& step = absorptionStep_[i];
                filter.b0 += step.b0;
                filter.b1 += step.b1;
                filter.b2 += step.b2;
                filter.a1 += step.a1;
                filter.a2 += step.a2;
            }
            now_.direct += directStep_;
        }
        mixNow_ += mixStep_;
    }
}

}  // namespace tembra::fx
