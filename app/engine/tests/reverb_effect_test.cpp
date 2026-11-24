// The reverb (feature 013, T018 and T174; contracts/effect-dsp.md "Reverb"; SC-003): the 60 dB fall against Decay at
// every Damping, the highs under Damping, what a pass of each line costs at 0 Hz, 1 kHz and 6 kHz over the whole of
// both ranges, the first wet frame at the pre-delay, the spread between left and right, mix 0 as the dry signal.
//
// How the fall is measured: the response to one impulse is filtered into a band (two band-pass sections in series: an
// octave wide at 1 kHz, a third of an octave at 6 kHz, where the contract pins the highs' decay to one frequency), its
// energy is summed backwards from the end (Schroeder's decay curve), and a least-squares line is fitted to that curve
// between 5 and 35 dB below its start; the time the line takes to fall by 60 dB is the figure compared with Decay.
// The settings and the expected times are the oracle's (fixtures/effect_fixtures.h).
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <array>
#include <cmath>
#include <complex>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <numeric>
#include <string>
#include <string_view>
#include <vector>

#include "effects/biquad.h"
#include "effects/effect_kinds.h"
#include "effects/flush_denormals.h"
#include "effects/reverb_effect.h"
#include "fixtures/effect_fixtures.h"
#include "signal_fixtures.h"

using tembra::fixtures::kReverbCases;
using tembra::fixtures::kReverbPresets;
using tembra::fixtures::ReverbCase;
using tembra::fx::ReverbEffect;

namespace {

constexpr double kRate = tembra::fixtures::kEffectSampleRate;
constexpr double kPi = tembra::fixtures::kPi;

using Settings = std::array<float, 4>;

/** The settings block apply() takes: the reverb's four values, the rest of the 24 at zero. */
std::array<float, tembra::fx::kMaxParams> blockOf(const Settings& values) {
    std::array<float, tembra::fx::kMaxParams> block{};
    std::copy(values.begin(), values.end(), block.begin());
    return block;
}

void applyTo(ReverbEffect& reverb, const Settings& values) { reverb.apply(blockOf(values).data()); }

const ReverbCase& caseNamed(std::string_view name) {
    for (const ReverbCase& candidate : kReverbCases) {
        if (candidate.name == name) return candidate;
    }
    FAIL("no reverb fixture case named " << std::string(name));
    return kReverbCases[0];
}

size_t framesOf(double seconds) { return static_cast<size_t>(std::llround(seconds * kRate)); }

/** Runs [stereo] (interleaved) through [reverb] in place, [block] frames at a time, as the callback does. */
void render(ReverbEffect& reverb, std::vector<float>& stereo, uint32_t block = 512) {
    const tembra::fx::FlushDenormals flush;
    size_t done = 0;
    const size_t frames = stereo.size() / 2;
    while (done < frames) {
        const uint32_t n = static_cast<uint32_t>(std::min<size_t>(block, frames - done));
        reverb.process(stereo.data() + 2 * done, n);
        done += n;
    }
}

/** [frames] of silence with one full-scale sample on both sides at frame 0. */
std::vector<float> impulse(size_t frames) {
    std::vector<float> stereo(frames * 2, 0.0f);
    stereo[0] = 1.0f;
    stereo[1] = 1.0f;
    return stereo;
}

/** The same sine on both sides: a sound in the middle. */
std::vector<float> monoSine(double hz, double amplitude, size_t frames, size_t firstFrame = 0) {
    std::vector<float> stereo(frames * 2);
    for (size_t i = 0; i < frames; ++i) {
        const float sample =
            static_cast<float>(amplitude * std::sin(2.0 * kPi * hz * static_cast<double>(firstFrame + i) / kRate));
        stereo[2 * i] = sample;
        stereo[2 * i + 1] = sample;
    }
    return stereo;
}

/** Loud noise, different on the two sides, peaking at [peak]. */
std::vector<float> stereoNoise(size_t frames, double peak, uint32_t seed) {
    const std::vector<float> left = tembra::fixtures::whiteNoise(20.0 * std::log10(peak), seed, kRate, static_cast<double>(frames) / kRate + 1.0);
    const std::vector<float> right = tembra::fixtures::whiteNoise(20.0 * std::log10(peak), seed * 7919u + 13u, kRate, static_cast<double>(frames) / kRate + 1.0);
    std::vector<float> stereo(frames * 2);
    for (size_t i = 0; i < frames; ++i) {
        stereo[2 * i] = left[i];
        stereo[2 * i + 1] = right[i];
    }
    return stereo;
}

struct Sides {
    std::vector<double> left;
    std::vector<double> right;
};

/** The reverb's own part of [out]: what is left once the plain sound, (1 - mix) * dry, is taken away, per unit of Mix. */
Sides wetOf(const std::vector<float>& out, const std::vector<float>& dry, double mix) {
    const size_t frames = out.size() / 2;
    Sides wet{std::vector<double>(frames), std::vector<double>(frames)};
    for (size_t i = 0; i < frames; ++i) {
        wet.left[i] = (static_cast<double>(out[2 * i]) - (1.0 - mix) * static_cast<double>(dry[2 * i])) / mix;
        wet.right[i] = (static_cast<double>(out[2 * i + 1]) - (1.0 - mix) * static_cast<double>(dry[2 * i + 1])) / mix;
    }
    return wet;
}

/** The ring of a reverb at [values] after an impulse: the wet part of [seconds] of output. */
Sides ringOf(const Settings& values, double seconds, double rate = kRate) {
    ReverbEffect reverb;
    reverb.prepare(rate);
    applyTo(reverb, values);
    const std::vector<float> dry = impulse(static_cast<size_t>(std::llround(seconds * rate)));
    std::vector<float> out = dry;
    render(reverb, out);
    return wetOf(out, dry, static_cast<double>(values[tembra::fx::reverb::kMix]));
}

/** The ring of one fixture case. */
Sides ringOf(const ReverbCase& fixture, double seconds, double rate = kRate) { return ringOf(fixture.values, seconds, rate); }

/** The highs' decay of the contract: decay·(1 − 0.85·damping), never under 0.1 s. */
double highsOf(double decay, double damping) { return std::max(0.1, decay * (1.0 - 0.85 * damping)); }

/** The level of a second-order section at [hz], in dB. */
double levelDb(const tembra::fx::BiquadCoefficients& c, double hz, double rate) {
    const std::complex<double> z1 = std::polar(1.0, -2.0 * kPi * hz / rate);
    return 20.0 * std::log10(std::abs((c.b0 + c.b1 * z1 + c.b2 * z1 * z1) / (1.0 + c.a1 * z1 + c.a2 * z1 * z1)));
}

/** [signal] through two band-pass sections in series (Audio EQ Cookbook, 0 dB at the centre). */
std::vector<double> bandPassed(const std::vector<double>& signal, double hz, double q) {
    const double w0 = 2.0 * kPi * hz / kRate;
    const double alpha = std::sin(w0) / (2.0 * q);
    const double a0 = 1.0 + alpha;
    const double b0 = alpha / a0;
    const double b2 = -alpha / a0;
    const double a1 = -2.0 * std::cos(w0) / a0;
    const double a2 = (1.0 - alpha) / a0;
    std::vector<double> out = signal;
    for (int section = 0; section < 2; ++section) {
        double z1 = 0.0;
        double z2 = 0.0;
        for (double& sample : out) {
            const double in = sample;
            const double y = b0 * in + z1;
            z1 = -a1 * y + z2;
            z2 = b2 * in - a2 * y;
            sample = y;
        }
    }
    return out;
}

constexpr double kOctaveQ = 1.41421356;     // centre / width for a band an octave wide
constexpr double kThirdOctaveQ = 4.31846;   // and for a third of an octave

/**
 * The time the two sides' energy in the band takes to fall by 60 dB: a line fitted to the backward-summed energy
 * between -5 and -35 dB, extended to -60 dB (the file comment).
 */
double fallSeconds(const Sides& ring, double hz, double q) {
    const std::vector<double> left = bandPassed(ring.left, hz, q);
    const std::vector<double> right = bandPassed(ring.right, hz, q);
    const size_t frames = left.size();
    std::vector<double> decay(frames);
    double sum = 0.0;
    for (size_t i = frames; i-- > 0;) {
        sum += left[i] * left[i] + right[i] * right[i];
        decay[i] = sum;
    }
    REQUIRE(sum > 0.0);
    double n = 0.0;
    double sumT = 0.0;
    double sumDb = 0.0;
    double sumTT = 0.0;
    double sumTDb = 0.0;
    bool reachedEnd = false;
    for (size_t i = 0; i < frames; ++i) {
        if (decay[i] <= 0.0) break;
        const double db = 10.0 * std::log10(decay[i] / sum);
        if (db > -5.0) continue;
        if (db < -35.0) {
            reachedEnd = true;
            break;
        }
        const double t = static_cast<double>(i) / kRate;
        n += 1.0;
        sumT += t;
        sumDb += db;
        sumTT += t * t;
        sumTDb += t * db;
    }
    REQUIRE(reachedEnd);  // the render was long enough to hold the whole fitted range
    REQUIRE(n > 16.0);
    const double slope = (n * sumTDb - sumT * sumDb) / (n * sumTT - sumT * sumT);  // dB per second
    REQUIRE(slope < 0.0);
    return -60.0 / slope;
}

/** The first frame at which either side of [ring] is not silent. */
size_t firstWetFrame(const Sides& ring) {
    for (size_t i = 0; i < ring.left.size(); ++i) {
        if (std::fabs(ring.left[i]) > 1e-7 || std::fabs(ring.right[i]) > 1e-7) return i;
    }
    return ring.left.size();
}

double correlation(const Sides& ring) {
    double lr = 0.0;
    double ll = 0.0;
    double rr = 0.0;
    for (size_t i = 0; i < ring.left.size(); ++i) {
        lr += ring.left[i] * ring.right[i];
        ll += ring.left[i] * ring.left[i];
        rr += ring.right[i] * ring.right[i];
    }
    REQUIRE(ll > 0.0);
    REQUIRE(rr > 0.0);
    return lr / std::sqrt(ll * rr);
}

double energyOf(const std::vector<double>& signal) {
    double sum = 0.0;
    for (const double sample : signal) sum += sample * sample;
    return sum;
}

/** The largest difference between one sample and the next, on either side, over frames [from, to). */
double largestStep(const std::vector<float>& stereo, size_t from, size_t to) {
    double largest = 0.0;
    for (size_t i = std::max<size_t>(from, 1); i < to; ++i) {
        largest = std::max(largest, std::fabs(static_cast<double>(stereo[2 * i]) - static_cast<double>(stereo[2 * i - 2])));
        largest = std::max(largest, std::fabs(static_cast<double>(stereo[2 * i + 1]) - static_cast<double>(stereo[2 * i - 1])));
    }
    return largest;
}

/**
 * The largest bend, |x[n+1] - 2 x[n] + x[n-1]|, on either side over frames [from, to). A low tone bends little (its
 * amplitude times the square of its angular step), whatever a ringing network makes of its level and pitch; a setting
 * that steps instead of gliding breaks the wave, and the break is a bend as large as the step.
 */
double largestBend(const std::vector<float>& stereo, size_t from, size_t to) {
    double largest = 0.0;
    for (size_t i = std::max<size_t>(from, 1); i + 1 < to; ++i) {
        for (size_t side = 0; side < 2; ++side) {
            const double before = static_cast<double>(stereo[2 * (i - 1) + side]);
            const double here = static_cast<double>(stereo[2 * i + side]);
            const double after = static_cast<double>(stereo[2 * (i + 1) + side]);
            largest = std::max(largest, std::fabs(after - 2.0 * here + before));
        }
    }
    return largest;
}

bool sameBits(const std::vector<float>& a, const std::vector<float>& b) {
    return a.size() == b.size() && std::memcmp(a.data(), b.data(), a.size() * sizeof(float)) == 0;
}

bool coprime(uint32_t a, uint32_t b) { return std::gcd(a, b) == 1u; }

}  // namespace

TEST_CASE("the 1 kHz octave band of the ring falls by 60 dB within 15 % of Decay", "[effects][reverb]") {
    for (const std::string_view name : {"Decay 0.2 s", "Default", "Decay 10 s"}) {
        const ReverbCase& fixture = caseNamed(name);
        const double decay = fixture.ringEnd - fixture.ringStart;
        const Sides ring = ringOf(fixture, fixture.ringEnd * 1.05 + 0.1);
        const double measured = fallSeconds(ring, 1000.0, kOctaveQ);
        INFO(std::string(name) << ": Decay " << decay << " s, the 1 kHz octave band fell by 60 dB in " << measured << " s");
        CHECK(std::fabs(measured - decay) <= 0.15 * decay);
    }
}

TEST_CASE("the 1 kHz band keeps Decay's time at every Damping, and the 6 kHz band falls in the highs' time", "[effects][reverb]") {
    // T174 (SC-003 as the owner read it on 2026-11-24): Damping shortens the high pitches only. The one-pole low-pass
    // each line carried until then gave the highs' decay at 6 kHz and took the 1 kHz band with it: measured by this
    // case 49 % short of Decay at Decay 0.5 s and Damping 1, 28 % at 1.8 s, 16 % at 10 s. The second-order shelf
    // leaves 1 kHz at Decay's rate.
    //
    // One setting of the nine has its highs' decay at the floor of 0.1 s (Decay 0.5 s, Damping 1). The lines, 29 to
    // 56 ms long, come round twice in that time: what the fit finds there is the diffusers' burst and one pass, not
    // a slope the absorption sets, and it reads 16 % long (15 % with the one-pole). It is held to 20 %; the next
    // case holds the absorption itself at that setting, a pass at a time.
    struct Setting {
        std::string name;
        Settings values;
    };
    std::vector<Setting> settings;
    for (const float decay : {0.5f, 1.8f, 10.0f}) {
        for (const float damping : {0.0f, 0.4f, 1.0f}) {
            settings.push_back({"Decay " + std::to_string(decay) + " s, Damping " + std::to_string(damping), {decay, 20.0f, damping, 1.0f}});
        }
    }
    for (const auto& preset : kReverbPresets) {
        if (preset.name != "Default") settings.push_back({std::string(preset.name), preset.values});
    }
    REQUIRE(settings.size() == 13);

    double worstMids = 0.0;
    double worstHighs = 0.0;
    double highsAtFloor = 0.0;
    std::string worstMidsAt;
    std::string worstHighsAt;
    for (const Setting& setting : settings) {
        const double decay = static_cast<double>(setting.values[tembra::fx::reverb::kDecaySeconds]);
        const double damping = static_cast<double>(setting.values[tembra::fx::reverb::kDamping]);
        const double preDelay = 0.001 * static_cast<double>(setting.values[tembra::fx::reverb::kPreDelayMs]);
        const double highs = highsOf(decay, damping);
        const Sides ring = ringOf(setting.values, preDelay + decay * 1.05 + 0.1);
        const double mids = fallSeconds(ring, 1000.0, kOctaveQ);
        const double measuredHighs = fallSeconds(ring, 6000.0, kThirdOctaveQ);
        INFO(setting.name << ": the 1 kHz octave band fell by 60 dB in " << mids << " s (Decay " << decay << " s), the 6 kHz band in "
                          << measuredHighs << " s (the highs' decay " << highs << " s)");
        CHECK(std::fabs(mids - decay) <= 0.15 * decay);
        const bool atFloor = highs < 0.2;
        CHECK(std::fabs(measuredHighs - highs) <= (atFloor ? 0.20 : 0.15) * highs);
        if (std::fabs(mids / decay - 1.0) > std::fabs(worstMids)) {
            worstMids = mids / decay - 1.0;
            worstMidsAt = setting.name;
        }
        if (atFloor) {
            highsAtFloor = measuredHighs / highs - 1.0;
        } else if (std::fabs(measuredHighs / highs - 1.0) > std::fabs(worstHighs)) {
            worstHighs = measuredHighs / highs - 1.0;
            worstHighsAt = setting.name;
        }
    }
    WARN("reverb, the measured 60 dB fall over 9 settings and 4 presets: the 1 kHz octave band is at worst " << worstMids * 100.0
         << " % from Decay (" << worstMidsAt << "), the 6 kHz band " << worstHighs * 100.0 << " % from the highs' decay (" << worstHighsAt
         << "), bound 15 %; where the highs' decay is at its floor of 0.1 s the 6 kHz band reads " << highsAtFloor * 100.0
         << " %, bound 20 %");
}

TEST_CASE("one pass of a line costs Decay's level at 0 Hz and at 1 kHz and the highs' at 6 kHz, at every Decay and Damping",
          "[effects][reverb]") {
    // The absorption filter of every line over the whole of both ranges (61 Decays from 0.2 to 10 s by equal ratios,
    // 41 Dampings from 0 to 1), at three rates: a line of d frames costs -60·d/(rate·decay) dB at 0 Hz and at 1 kHz
    // and -60·d/(rate·decayHigh) dB at 6 kHz, to the last digits; it is stable; it is under unity at every pitch (the
    // network's mixing keeps the energy, so the ring falls everywhere); above 6 kHz it never costs less than at 6 kHz
    // and at most 15 % more (the highs share one decay), and a sixth of an octave under 6 kHz at most 6 % less; and
    // the little it costs LESS than Decay's level somewhere under 1 kHz (the shelf's shoulder, at about 700 Hz)
    // stays inside SC-003's 15 %.
    double worstMids = 0.0;
    double worstHighs = 0.0;
    double worstShoulder = 0.0;
    std::string worstShoulderAt;
    double worstAbove = 0.0;
    double worstUnder = 0.0;
    double deepestCutDb = 0.0;
    double deepestFloorDb = 0.0;
    double leastHeadroomDb = 1e9;
    for (const double rate : {44100.0, 48000.0, 96000.0}) {
        ReverbEffect reverb;
        reverb.prepare(rate);
        std::vector<double> pitches;
        for (int i = 0; i <= 120; ++i) pitches.push_back(20.0 * std::pow(0.49 * rate / 20.0, static_cast<double>(i) / 120.0));
        for (int d = 0; d <= 60; ++d) {
            const double decay = 0.2 * std::pow(50.0, static_cast<double>(d) / 60.0);
            for (int k = 0; k <= 40; ++k) {
                const double damping = static_cast<double>(k) / 40.0;
                const double highs = highsOf(decay, damping);
                for (uint32_t line = 0; line < ReverbEffect::kLines; ++line) {
                    const double passSeconds = static_cast<double>(reverb.lineFrames(line)) / rate;
                    const double lowDb = -60.0 * passSeconds / decay;
                    const double highDb = -60.0 * passSeconds / highs;
                    const tembra::fx::BiquadCoefficients filter = reverb.absorption(line, decay, damping);
                    INFO("rate " << rate << ", Decay " << decay << " s, Damping " << damping << ", line " << line << " of "
                                 << reverb.lineFrames(line) << " frames: " << lowDb << " dB a pass, " << highDb << " dB at 6 kHz");
                    REQUIRE(filter.stable());
                    const double atZero = levelDb(filter, 0.0, rate);
                    const double atMids = levelDb(filter, 1000.0, rate);
                    const double atHighs = levelDb(filter, 6000.0, rate);
                    REQUIRE(std::fabs(atZero - lowDb) <= 1e-6 * std::fabs(lowDb));
                    REQUIRE(std::fabs(atMids - lowDb) <= 1e-6 * std::fabs(lowDb));
                    REQUIRE(std::fabs(atHighs - highDb) <= 1e-6 * std::fabs(highDb));
                    double top = -1e9;
                    double bottom = 0.0;
                    for (const double hz : pitches) {
                        const double level = levelDb(filter, hz, rate);
                        top = std::max(top, level);
                        bottom = std::min(bottom, level);
                        if (hz > 6000.0) {
                            REQUIRE(level <= highDb + 1e-9);
                            REQUIRE(level >= 1.15 * highDb);
                            worstAbove = std::max(worstAbove, level / highDb - 1.0);
                        }
                    }
                    REQUIRE(top < 0.0);
                    const double shoulder = (top - lowDb) / -lowDb;  // the part of a pass's cost the slowest pitch is spared
                    REQUIRE(shoulder <= 0.12);
                    const double under = levelDb(filter, 6000.0 * std::pow(2.0, -1.0 / 6.0), rate);
                    REQUIRE(under <= 0.94 * highDb + 1e-9);
                    worstUnder = std::max(worstUnder, 1.0 - under / highDb);
                    worstMids = std::max(worstMids, std::fabs(atMids - lowDb) / -lowDb);
                    worstHighs = std::max(worstHighs, std::fabs(atHighs - highDb) / -highDb);
                    leastHeadroomDb = std::min(leastHeadroomDb, -top);
                    deepestCutDb = std::min(deepestCutDb, highDb - lowDb);
                    deepestFloorDb = std::min(deepestFloorDb, bottom - lowDb);
                    if (shoulder > worstShoulder) {
                        worstShoulder = shoulder;
                        worstShoulderAt = "Decay " + std::to_string(decay) + " s, Damping " + std::to_string(damping) + ", the line of " +
                                          std::to_string(reverb.lineFrames(line)) + " frames at " + std::to_string(static_cast<int>(rate)) + " Hz";
                    }
                }
            }
        }
    }
    WARN("reverb, the absorption a pass over 61 Decays x 41 Dampings x 8 lines x 3 rates: 1 kHz is off Decay's level by at most "
         << worstMids * 100.0 << " %, 6 kHz off the highs' by at most " << worstHighs * 100.0 << " %; the shoulder under 1 kHz spares at most "
         << worstShoulder * 100.0 << " % of a pass's cost (" << worstShoulderAt << "); above 6 kHz a pass costs at most " << worstAbove * 100.0
         << " % more than at 6 kHz, a sixth of an octave under it at most " << worstUnder * 100.0 << " % less; the deepest cut at 6 kHz is "
         << deepestCutDb << " dB a pass and the deepest anywhere " << deepestFloorDb << " dB; the least any pitch loses a pass is "
         << leastHeadroomDb << " dB");
}

TEST_CASE("the 6 kHz band falls sooner as Damping grows and at the ring's own rate at Damping 0", "[effects][reverb]") {
    const ReverbCase& none = caseNamed("Damping 0");
    const ReverbCase& some = caseNamed("Default");
    const ReverbCase& full = caseNamed("Damping 1");
    const double seconds = none.ringEnd * 1.05 + 0.1;
    const Sides plain = ringOf(none, seconds);
    const double highsAtNone = fallSeconds(plain, 6000.0, kThirdOctaveQ);
    const double midsAtNone = fallSeconds(plain, 1000.0, kOctaveQ);
    const double highsAtSome = fallSeconds(ringOf(some, seconds), 6000.0, kThirdOctaveQ);
    const double highsAtFull = fallSeconds(ringOf(full, seconds), 6000.0, kThirdOctaveQ);
    INFO("6 kHz: " << highsAtNone << " s at Damping 0 (1 kHz: " << midsAtNone << " s), " << highsAtSome << " s at 0.4, "
                   << highsAtFull << " s at 1; the oracle's highs: " << none.decayHigh << ", " << some.decayHigh << ", "
                   << full.decayHigh);

    // Damping 0: the highs lie on the ring (FR-032) ...
    CHECK(std::fabs(highsAtNone - midsAtNone) <= 0.10 * midsAtNone);
    CHECK(std::fabs(highsAtNone - none.decayHigh) <= 0.15 * none.decayHigh);
    // ... and end sooner as Damping grows, where the oracle's second curve ends.
    CHECK(highsAtSome < 0.85 * highsAtNone);
    CHECK(highsAtFull < 0.5 * highsAtSome);
    CHECK(std::fabs(highsAtSome - some.decayHigh) <= 0.15 * some.decayHigh);
    CHECK(std::fabs(highsAtFull - full.decayHigh) <= 0.15 * full.decayHigh);
}

TEST_CASE("the first wet frame is within 2 ms of the pre-delay", "[effects][reverb]") {
    for (const std::string_view name : {"Pre-delay 0 ms", "Default", "Pre-delay 200 ms"}) {
        const ReverbCase& fixture = caseNamed(name);
        const Sides ring = ringOf(fixture, fixture.ringStart + 0.25);
        const double first = static_cast<double>(firstWetFrame(ring)) / kRate;
        INFO(std::string(name) << ": the ring begins at " << first * 1000.0 << " ms, the pre-delay is "
                               << fixture.ringStart * 1000.0 << " ms");
        CHECK(std::fabs(first - fixture.ringStart) <= 0.002);
        // The ring does not creep in from far below: that first frame already carries a hundredth of the ring's peak.
        const size_t frame = firstWetFrame(ring);
        REQUIRE(frame < ring.left.size());
        double peak = 0.0;
        for (const double sample : ring.left) peak = std::max(peak, std::fabs(sample));
        CHECK(std::fabs(ring.left[frame]) >= 0.01 * peak);
    }
}

TEST_CASE("a sound in the middle rings differently on the left and on the right", "[effects][reverb]") {
    for (const ReverbCase& fixture : kReverbCases) {
        if (fixture.values[tembra::fx::reverb::kMix] == 0.0f) continue;
        const Sides ring = ringOf(fixture, std::min(fixture.ringEnd, 3.0) + 0.1);
        const double rho = correlation(ring);
        const double balanceDb = 10.0 * std::log10(energyOf(ring.left) / energyOf(ring.right));
        INFO(std::string(fixture.name) << ": correlation " << rho << ", left over right " << balanceDb << " dB");
        CHECK(std::fabs(rho) < 0.9);
        CHECK(std::fabs(balanceDb) < 1.5);  // spread, not thrown to one side
    }
}

TEST_CASE("a reverb at Mix 0 is the dry signal, bit for bit", "[effects][reverb]") {
    const ReverbCase& fixture = caseNamed("Mix 0");
    std::vector<float> dry = stereoNoise(framesOf(1.0), 0.9, 11u);
    dry[100] = -0.0f;  // a negative zero stays one
    dry[101] = 0.0f;
    for (const uint32_t block : {1u, 37u, 512u, 4096u}) {
        ReverbEffect reverb;
        reverb.prepare(kRate);
        applyTo(reverb, fixture.values);
        std::vector<float> out = dry;
        render(reverb, out, block);
        INFO("blocks of " << block);
        CHECK(sameBits(out, dry));
    }

    // And once Mix has been turned down to 0 from the default, what leaves is the dry signal again.
    ReverbEffect reverb;
    reverb.prepare(kRate);
    applyTo(reverb, caseNamed("Default").values);
    std::vector<float> lead = stereoNoise(framesOf(0.5), 0.9, 12u);
    render(reverb, lead);
    applyTo(reverb, fixture.values);
    std::vector<float> turning = stereoNoise(framesOf(0.25), 0.9, 13u);  // 250 ms: fifty times the smoothing time
    render(reverb, turning);
    std::vector<float> out = dry;
    render(reverb, out);
    CHECK(sameBits(out, dry));
}

TEST_CASE("the reverb's ring time is the pre-delay plus Decay, the end of the oracle's ring", "[effects][reverb]") {
    for (const ReverbCase& fixture : kReverbCases) {
        ReverbEffect reverb;
        reverb.prepare(kRate);
        applyTo(reverb, fixture.values);
        INFO(std::string(fixture.name));
        CHECK(std::fabs(reverb.ringSeconds() - fixture.ringEnd) <= 1e-6 * std::max(1.0, fixture.ringEnd));
    }
}

TEST_CASE("after the ring time the ring is 60 dB down and falling", "[effects][reverb]") {
    // What the idle gate relies on (FR-055): ringSeconds() after the sound, the output is a thousandth of its start.
    for (const std::string_view name : {"Decay 0.2 s", "Default", "Small Room", "Plate"}) {
        const ReverbCase& fixture = caseNamed(name);
        const Sides ring = ringOf(fixture, fixture.ringEnd + 0.3);
        const size_t start = framesOf(fixture.ringStart);
        const size_t window = framesOf(0.03);
        double early = 0.0;
        for (size_t i = start; i < start + window; ++i) early += ring.left[i] * ring.left[i] + ring.right[i] * ring.right[i];
        const size_t end = framesOf(fixture.ringEnd);
        double late = 0.0;
        for (size_t i = end; i < end + window; ++i) late += ring.left[i] * ring.left[i] + ring.right[i] * ring.right[i];
        REQUIRE(early > 0.0);
        const double fallDb = 10.0 * std::log10(std::max(late, 1e-300) / early);
        INFO(std::string(name) << ": " << fallDb << " dB from the ring's first 30 ms to the 30 ms after its end");
        CHECK(fallDb < -50.0);
    }
}

TEST_CASE("every reverb preset renders loud noise without a value that is not a number or a sample above 4.0",
          "[effects][reverb]") {
    for (const auto& preset : kReverbPresets) {
        ReverbEffect reverb;
        reverb.prepare(kRate);
        applyTo(reverb, preset.values);
        std::vector<float> out = stereoNoise(framesOf(6.0), 1.0, 21u);
        render(reverb, out);
        float peak = 0.0f;
        bool finite = true;
        for (const float sample : out) {
            finite = finite && std::isfinite(sample);
            peak = std::max(peak, std::fabs(sample));
        }
        INFO(std::string(preset.name) << ": peak " << peak);
        CHECK(finite);
        CHECK(peak <= 4.0f);
        CHECK(peak > 0.0f);
    }
}

TEST_CASE("cutting the reverb's blocks anywhere changes no sample", "[effects][reverb]") {
    const std::vector<float> dry = stereoNoise(framesOf(0.6), 0.5, 31u);
    const size_t change = framesOf(0.3);  // a settings change in mid-ring, at the same frame in every run
    std::vector<float> reference;
    for (const uint32_t block : {4096u, 1u, 7u, 100u, 333u}) {
        ReverbEffect reverb;
        reverb.prepare(kRate);
        applyTo(reverb, caseNamed("Default").values);
        std::vector<float> first(dry.begin(), dry.begin() + static_cast<std::ptrdiff_t>(2 * change));
        std::vector<float> second(dry.begin() + static_cast<std::ptrdiff_t>(2 * change), dry.end());
        render(reverb, first, block);
        applyTo(reverb, caseNamed("Dreamy Space").values);
        render(reverb, second, block);
        first.insert(first.end(), second.begin(), second.end());
        if (reference.empty()) {
            reference = first;
            continue;
        }
        INFO("blocks of " << block);
        CHECK(sameBits(first, reference));
    }
}

TEST_CASE("reset() forgets the ring and keeps the settings", "[effects][reverb]") {
    const ReverbCase& fixture = caseNamed("Large Hall");
    ReverbEffect used;
    used.prepare(kRate);
    applyTo(used, fixture.values);
    std::vector<float> noise = stereoNoise(framesOf(1.0), 0.8, 41u);
    render(used, noise);
    used.reset();

    // Nothing of before: silence in, exact silence out.
    std::vector<float> quiet(framesOf(0.5) * 2, 0.0f);
    render(used, quiet);
    CHECK(std::all_of(quiet.begin(), quiet.end(), [](float sample) { return sample == 0.0f; }));

    // The settings are the ones it had: it now answers an impulse exactly as a new reverb with those settings does.
    used.reset();
    ReverbEffect fresh;
    fresh.prepare(kRate);
    applyTo(fresh, fixture.values);
    CHECK(std::fabs(used.ringSeconds() - fixture.ringEnd) <= 1e-6 * fixture.ringEnd);
    std::vector<float> fromUsed = impulse(framesOf(1.0));
    std::vector<float> fromFresh = fromUsed;
    render(used, fromUsed);
    render(fresh, fromFresh);
    CHECK(sameBits(fromUsed, fromFresh));
    CHECK(largestStep(fromUsed, framesOf(fixture.ringStart), framesOf(1.0)) > 0.0);  // and it does ring
}

TEST_CASE("a change of Decay and of Damping while the reverb rings adds no step", "[effects][reverb]") {
    // A low tone held until the ring is steady, all wet, so that the output is the ring alone. The ring's level at one
    // pitch moves with Decay, so the measure is the bend (largestBend): a glide leaves the tone's own, a step does not.
    const size_t lead = framesOf(4.0);
    const size_t turn = framesOf(1.0);
    struct Change {
        Settings from;
        Settings to;
    };
    const Change changes[] = {
        {{1.8f, 20.0f, 0.4f, 1.0f}, {0.5f, 20.0f, 0.4f, 1.0f}},   // Decay down
        {{0.5f, 20.0f, 0.4f, 1.0f}, {3.0f, 20.0f, 0.4f, 1.0f}},   // Decay up
        {{0.2f, 20.0f, 0.4f, 1.0f}, {10.0f, 20.0f, 0.4f, 1.0f}},  // from one end to the other
        {{1.8f, 20.0f, 0.0f, 1.0f}, {1.8f, 20.0f, 1.0f, 1.0f}},   // Damping up
        {{2.4f, 20.0f, 1.0f, 1.0f}, {0.3f, 20.0f, 0.0f, 1.0f}},   // both at once
    };
    for (const Change& change : changes) {
        ReverbEffect reverb;
        reverb.prepare(kRate);
        applyTo(reverb, change.from);
        std::vector<float> before = monoSine(110.0, 0.5, lead);
        render(reverb, before);
        applyTo(reverb, change.to);
        std::vector<float> after = monoSine(110.0, 0.5, turn, lead);
        render(reverb, after);

        const double own = largestBend(before, lead - framesOf(0.5), lead);
        // The seam between the two renders is part of the same tone.
        std::vector<float> seam(before.end() - 4, before.end());
        seam.insert(seam.end(), after.begin(), after.end());
        const double during = largestBend(seam, 0, seam.size() / 2);
        INFO("decay " << change.from[0] << " -> " << change.to[0] << ", damping " << change.from[2] << " -> " << change.to[2]
                      << ": largest bend " << during << " while it changes, " << own << " steady, largest step "
                      << largestStep(seam, 0, seam.size() / 2));
        REQUIRE(largestStep(before, lead - framesOf(0.5), lead) > 1e-3);  // the ring sounds
        CHECK(during <= own + 1e-3);
    }
}

TEST_CASE("a change of the pre-delay slides the ring instead of stepping", "[effects][reverb]") {
    // All wet; the read position of the pre-delay line glides, so the tone is played a little faster or slower and
    // never broken.
    for (const float target : {28.0f, 200.0f, 0.0f}) {
        ReverbEffect reverb;
        reverb.prepare(kRate);
        applyTo(reverb, {1.8f, 20.0f, 0.4f, 1.0f});
        const size_t lead = framesOf(4.0);
        const size_t turn = framesOf(0.5);
        std::vector<float> before = monoSine(110.0, 0.5, lead);
        render(reverb, before);
        const double own = largestBend(before, lead - framesOf(0.5), lead);
        applyTo(reverb, {1.8f, target, 0.4f, 1.0f});
        std::vector<float> after = monoSine(110.0, 0.5, turn, lead);
        render(reverb, after);
        std::vector<float> seam(before.end() - 4, before.end());
        seam.insert(seam.end(), after.begin(), after.end());
        const double during = largestBend(seam, 0, seam.size() / 2);
        INFO("pre-delay 20 -> " << target << " ms: largest bend " << during << " while it moves, " << own << " steady");
        REQUIRE(largestStep(before, lead - framesOf(0.5), lead) > 1e-3);
        CHECK(during <= own + 1e-3);
        CHECK(std::fabs(reverb.ringSeconds() - (1.8 + 0.001 * static_cast<double>(target))) <= 1e-6);
    }
}

TEST_CASE("the reverb's eight lines are mutually prime and between 29 and 56 ms at the transport's rate", "[effects][reverb]") {
    for (const double rate : {44100.0, 48000.0, 96000.0}) {
        ReverbEffect reverb;
        reverb.prepare(rate);
        std::array<uint32_t, ReverbEffect::kLines> frames{};
        for (uint32_t i = 0; i < ReverbEffect::kLines; ++i) {
            frames[i] = reverb.lineFrames(i);
            const double ms = 1000.0 * static_cast<double>(frames[i]) / rate;
            INFO("rate " << rate << ", line " << i << ": " << frames[i] << " frames, " << ms << " ms");
            CHECK(ms >= 29.0);
            CHECK(ms <= 56.0);
        }
        for (uint32_t i = 0; i < ReverbEffect::kLines; ++i) {
            for (uint32_t j = i + 1; j < ReverbEffect::kLines; ++j) {
                INFO("rate " << rate << ": " << frames[i] << " and " << frames[j]);
                CHECK(coprime(frames[i], frames[j]));
            }
        }
    }
}

TEST_CASE("the reverb holds its times at another rate", "[effects][reverb]") {
    // The device's rate wins (contracts/effect-dsp.md "Format"): at 44.1 kHz the ring still begins at the pre-delay.
    const ReverbCase& fixture = caseNamed("Default");
    const double rate = 44100.0;
    const Sides ring = ringOf(fixture, 0.3, rate);
    const double first = static_cast<double>(firstWetFrame(ring)) / rate;
    CHECK(std::fabs(first - fixture.ringStart) <= 0.002);
}
