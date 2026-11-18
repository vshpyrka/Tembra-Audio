// The delay (feature 013, T019; contracts/effect-dsp.md "Delay"; SC-003, FR-036): echo times free and in time with the
// project, the echo-to-echo drop, ping-pong, a change of time and of tempo without a step, the feedback's clamp.
//
// The settings, the tempos and the expected echoes are the oracle's (fixtures/effect_fixtures.h). A fixture case
// writes its note value in quarter notes; the engine takes it in the project's beats (the case's `beats`) and is told
// the tempo as frames per beat before every block, as the rack does.
//
// How "no step" is measured. A 220 Hz tone is held until its echoes are steady, at a delay time that is a whole number
// of the tone's periods, so that the plain sound and every echo are in step and the output's largest sample step is as
// large as the tone can make it through this delay. A glide that only ever plays the line slower than the sound runs
// (a time that grows by less than twice the glide's 60 ms) cannot exceed that step; one that stepped would. A time
// that shrinks plays the echo faster, by at most 1 + change / 60 ms: that case is held to the tone's step times that
// factor, with a single echo so that the factor is exact.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <string>
#include <string_view>
#include <vector>

#include "effects/delay_effect.h"
#include "effects/effect_kinds.h"
#include "effects/flush_denormals.h"
#include "fixtures/effect_fixtures.h"
#include "signal_fixtures.h"

using tembra::fixtures::DelayCase;
using tembra::fixtures::kDelayCases;
using tembra::fixtures::kDelayPresets;
using tembra::fx::DelayEffect;

namespace {

constexpr double kRate = tembra::fixtures::kEffectSampleRate;
constexpr double kPi = tembra::fixtures::kPi;
/** The glide's time constant (contract "Delay": one-pole, 60 ms). */
constexpr double kGlideSeconds = DelayEffect::kGlideSeconds;

using Settings = std::array<float, 7>;

/** Sync, free time (ms), note value (beats), feedback, damping, ping-pong, mix. */
Settings settings(bool sync, float ms, float beats, float feedback, float damping, bool pingPong, float mix) {
    return {sync ? 1.0f : 0.0f, ms, beats, feedback, damping, pingPong ? 1.0f : 0.0f, mix};
}

void applyTo(DelayEffect& delay, const Settings& values) {
    std::array<float, tembra::fx::kMaxParams> block{};
    std::copy(values.begin(), values.end(), block.begin());
    delay.apply(block.data());
}

double framesPerBeat(double bpm, double rate = kRate) { return rate * 60.0 / bpm; }

/** The settings of a fixture case as the engine takes them: the note value in the project's beats. */
Settings engineValues(const DelayCase& fixture) {
    Settings values = fixture.values;
    values[tembra::fx::delay::kTimeBeats] = static_cast<float>(fixture.beats);
    return values;
}

const DelayCase& caseNamed(std::string_view name) {
    for (const DelayCase& candidate : kDelayCases) {
        if (candidate.name == name) return candidate;
    }
    FAIL("no delay fixture case named " << std::string(name));
    return kDelayCases[0];
}

size_t framesOf(double seconds) { return static_cast<size_t>(std::llround(seconds * kRate)); }

/**
 * Runs [stereo] (interleaved) through [delay] in place, [block] frames at a time; before every block the delay is told
 * the tempo, as the rack tells it.
 */
void render(DelayEffect& delay, std::vector<float>& stereo, double beatFrames, uint32_t block = 512) {
    const tembra::fx::FlushDenormals flush;
    size_t done = 0;
    const size_t frames = stereo.size() / 2;
    while (done < frames) {
        const uint32_t n = static_cast<uint32_t>(std::min<size_t>(block, frames - done));
        delay.setFramesPerBeat(beatFrames);
        delay.process(stereo.data() + 2 * done, n);
        done += n;
    }
}

/** [frames] of silence with one sample of [left] and [right] at frame 0. */
std::vector<float> impulse(size_t frames, float left = 1.0f, float right = 1.0f) {
    std::vector<float> stereo(frames * 2, 0.0f);
    stereo[0] = left;
    stereo[1] = right;
    return stereo;
}

/** The same sine on both sides, continuing from [firstFrame]. */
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

std::vector<float> stereoNoise(size_t frames, double peak, uint32_t seed) {
    const double seconds = static_cast<double>(frames) / kRate + 1.0;
    const std::vector<float> left = tembra::fixtures::whiteNoise(20.0 * std::log10(peak), seed, kRate, seconds);
    const std::vector<float> right = tembra::fixtures::whiteNoise(20.0 * std::log10(peak), seed * 7919u + 13u, kRate, seconds);
    std::vector<float> stereo(frames * 2);
    for (size_t i = 0; i < frames; ++i) {
        stereo[2 * i] = left[i];
        stereo[2 * i + 1] = right[i];
    }
    return stereo;
}

struct Peak {
    size_t frame = 0;
    double left = 0.0;   // the left sample at the peak
    double right = 0.0;  // the right sample at the peak
    double height = 0.0; // the larger of the two magnitudes
};

/** The loudest frame of [stereo] in frames [from, to). */
Peak peakIn(const std::vector<float>& stereo, size_t from, size_t to) {
    Peak peak;
    to = std::min(to, stereo.size() / 2);
    for (size_t i = from; i < to; ++i) {
        const double height = std::max(std::fabs(static_cast<double>(stereo[2 * i])), std::fabs(static_cast<double>(stereo[2 * i + 1])));
        if (height > peak.height) {
            peak = {i, static_cast<double>(stereo[2 * i]), static_cast<double>(stereo[2 * i + 1]), height};
        }
    }
    return peak;
}

/** The echo nearest to [seconds]: the loudest frame within half of [spacing] of it. */
Peak echoNear(const std::vector<float>& stereo, double seconds, double spacing) {
    const double half = std::max(1.0, std::floor(0.5 * spacing * kRate) - 1.0);
    const double centre = seconds * kRate;
    return peakIn(stereo, static_cast<size_t>(std::max(1.0, centre - half)), static_cast<size_t>(centre + half) + 1);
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

/** [before] and [after] as one signal from [keep] frames before the join. */
std::vector<float> joined(const std::vector<float>& before, const std::vector<float>& after, size_t keep) {
    std::vector<float> seam(before.end() - static_cast<std::ptrdiff_t>(2 * keep), before.end());
    seam.insert(seam.end(), after.begin(), after.end());
    return seam;
}

bool sameBits(const std::vector<float>& a, const std::vector<float>& b) {
    return a.size() == b.size() && std::memcmp(a.data(), b.data(), a.size() * sizeof(float)) == 0;
}

double decibels(double ratio) { return 20.0 * std::log10(ratio); }

/** The root mean square of the left side over frames [from, to). */
double levelOf(const std::vector<float>& stereo, size_t from, size_t to) {
    double sum = 0.0;
    for (size_t i = from; i < to; ++i) sum += static_cast<double>(stereo[2 * i]) * static_cast<double>(stereo[2 * i]);
    return std::sqrt(sum / static_cast<double>(to - from));
}

/**
 * One fixture case after an impulse: the plain sound at frame 0, silence until the first echo, every echo the oracle
 * draws within 1 ms of its time, the first at the height Mix gives, and at Damping 0 each lower than the one before by
 * the feedback within 0.5 dB (SC-003).
 */
void checkEchoes(const DelayCase& fixture) {
    INFO(std::string(fixture.name));
    DelayEffect delay;
    delay.prepare(kRate);
    applyTo(delay, engineValues(fixture));
    const double spacing = fixture.timeMs / 1000.0;
    const double mix = static_cast<double>(fixture.values[tembra::fx::delay::kMix]);
    const double feedback = static_cast<double>(fixture.values[tembra::fx::delay::kFeedback]);
    const bool damped = fixture.values[tembra::fx::delay::kDamping] != 0.0f;
    std::vector<float> out = impulse(framesOf((static_cast<double>(fixture.echoCount) + 0.75) * spacing + 0.05));
    render(delay, out, framesPerBeat(fixture.tempoBpm));

    CHECK(std::fabs(static_cast<double>(out[0]) - (1.0 - mix)) <= 1e-6);
    CHECK(std::fabs(static_cast<double>(out[1]) - (1.0 - mix)) <= 1e-6);
    if (fixture.echoCount == 0) {
        CHECK(peakIn(out, 1, out.size() / 2).height == 0.0);
        return;
    }
    // Nothing between the sound and its first echo.
    const size_t firstEcho = framesOf(spacing);
    REQUIRE(firstEcho > 3);
    CHECK(peakIn(out, 1, firstEcho - 2).height == 0.0);

    double previous = 0.0;
    for (int n = 1; n <= fixture.echoCount; ++n) {
        const double expectedMs = fixture.echoMs[static_cast<size_t>(n - 1)];
        const Peak echo = echoNear(out, expectedMs / 1000.0, spacing);
        const double atMs = 1000.0 * static_cast<double>(echo.frame) / kRate;
        INFO("echo " << n << " at " << atMs << " ms (the oracle: " << expectedMs << " ms), height " << echo.height
                     << " (the plot's: " << fixture.echoHeight[static_cast<size_t>(n - 1)] << ")");
        REQUIRE(echo.height > 0.0);
        CHECK(std::fabs(atMs - expectedMs) <= 1.0);
        if (n == 1) {
            // The first echo has passed no filter: it stands at the height Mix gives.
            CHECK(std::fabs(echo.height - fixture.echoHeight[0]) <= 1e-3 * fixture.echoHeight[0]);
        } else if (!damped) {
            const double dropDb = decibels(echo.height / previous);
            INFO("drop " << dropDb << " dB, the feedback: " << decibels(feedback) << " dB");
            CHECK(std::fabs(dropDb - decibels(feedback)) <= 0.5);
            CHECK(std::fabs(echo.height - fixture.echoHeight[static_cast<size_t>(n - 1)])
                  <= 0.01 * fixture.echoHeight[static_cast<size_t>(n - 1)]);
        } else {
            CHECK(echo.height < previous);  // duller and lower, never higher
        }
        previous = echo.height;
    }
}

struct Glide {
    double own = 0.0;     // the output's largest step while the echoes are steady
    double during = 0.0;  // and from the change on
};

/**
 * Holds a 220 Hz tone through [delay] for [leadSeconds] at [tempoBefore], makes [change] and holds it for 1.5 s more
 * at [tempoAfter] (the file comment).
 */
template <typename Change>
Glide glide(DelayEffect& delay, double leadSeconds, double tempoBefore, double tempoAfter, Change change) {
    const size_t lead = framesOf(leadSeconds);
    const size_t turn = framesOf(1.5);
    std::vector<float> before = monoSine(220.0, 0.5, lead);
    render(delay, before, framesPerBeat(tempoBefore));
    change();
    std::vector<float> after = monoSine(220.0, 0.5, turn, lead);
    render(delay, after, framesPerBeat(tempoAfter));
    const std::vector<float> seam = joined(before, after, 2);
    return {largestStep(before, lead - framesOf(0.5), lead), largestStep(seam, 0, seam.size() / 2)};
}

/** The largest step of the 220 Hz tone of amplitude 0.5 itself. */
double toneStep() { return 2.0 * 0.5 * std::sin(kPi * 220.0 / kRate); }

}  // namespace

TEST_CASE("the echoes of a free time and of a note value at the project's tempo are within 1 ms of their time",
          "[effects][delay]") {
    struct Named {
        std::string_view name;
        double timeMs;
        double beats;  // 0 for a free time
        double bpm;
    };
    const Named cases[] = {
        {"Free 110 ms", 110.0, 0.0, 120.0},
        {"Free 350 ms", 350.0, 0.0, 120.0},
        {"Free 2000 ms", 2000.0, 0.0, 120.0},
        {"1/16 at 120 BPM in 4/4", 125.0, 0.25, 120.0},
        {"1/4 at 120 BPM in 4/4", 500.0, 1.0, 120.0},
        {"1/2 at 120 BPM in 4/4", 1000.0, 2.0, 120.0},
        {"1/2 at 40 BPM in 6/8, the longest time", 6000.0, 4.0, 40.0},
    };
    for (const Named& named : cases) {
        const DelayCase& fixture = caseNamed(named.name);
        REQUIRE(fixture.timeMs == named.timeMs);
        REQUIRE(fixture.tempoBpm == named.bpm);
        if (named.beats > 0.0) {
            REQUIRE(fixture.values[tembra::fx::delay::kSync] == 1.0f);
            REQUIRE(fixture.beats == named.beats);
        } else {
            REQUIRE(fixture.values[tembra::fx::delay::kSync] == 0.0f);
        }
        checkEchoes(fixture);
    }
}

TEST_CASE("every delay fixture case echoes where the oracle draws it", "[effects][delay]") {
    for (const DelayCase& fixture : kDelayCases) checkEchoes(fixture);
}

TEST_CASE("at Damping 0 each echo is lower than the one before by the feedback within 0.5 dB", "[effects][delay]") {
    for (const std::string_view name : {"Feedback 0.35, damping 0", "Feedback 0.95, damping 0, mix 1"}) {
        const DelayCase& fixture = caseNamed(name);
        REQUIRE(fixture.values[tembra::fx::delay::kDamping] == 0.0f);
        const double feedback = static_cast<double>(fixture.values[tembra::fx::delay::kFeedback]);
        const double spacing = fixture.timeMs / 1000.0;
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, engineValues(fixture));
        const int echoes = 12;
        std::vector<float> out = impulse(framesOf((echoes + 0.75) * spacing));
        render(delay, out, framesPerBeat(fixture.tempoBpm));
        double previous = 0.0;
        double worstDb = 0.0;
        for (int n = 1; n <= echoes; ++n) {
            const Peak echo = echoNear(out, n * spacing, spacing);
            REQUIRE(echo.height > 0.0);
            if (n > 1) {
                const double offDb = decibels(echo.height / previous) - decibels(feedback);
                worstDb = std::max(worstDb, std::fabs(offDb));
                INFO(std::string(name) << ": echo " << n << " is " << decibels(echo.height / previous) << " dB under echo "
                                       << n - 1 << ", the feedback is " << decibels(feedback) << " dB");
                CHECK(std::fabs(offDb) <= 0.5);
            }
            previous = echo.height;
        }
        // Far inside the tolerance: a feedback of 0.95 must not pass for one of 1.
        CHECK(worstDb <= 0.01);
    }
}

TEST_CASE("Damping makes each echo duller and leaves the first as it is", "[effects][delay]") {
    // A burst at the pitch Damping is measured at: the first echo has passed no filter; the second is lower than the
    // first by the feedback and by Damping's share of kDampingDb. The level is taken over the middle of the burst.
    const size_t burst = framesOf(0.04);
    const size_t edge = framesOf(0.01);
    const float feedback = 0.5f;
    double lastSecond = 1.0;
    for (const float damping : {0.0f, 0.3f, 0.65f, 1.0f}) {
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, settings(false, 250.0f, 1.0f, feedback, damping, false, 1.0f));
        std::vector<float> out(framesOf(0.9) * 2, 0.0f);
        for (size_t i = 0; i < burst; ++i) {
            const float sample = static_cast<float>(0.5 * std::sin(2.0 * kPi * DelayEffect::kDampingHz * static_cast<double>(i) / kRate));
            out[2 * i] = sample;
            out[2 * i + 1] = sample;
        }
        const double sent = levelOf(out, edge, burst - edge);
        render(delay, out, framesPerBeat(120.0));
        const double first = levelOf(out, framesOf(0.25) + edge, framesOf(0.25) + burst - edge);
        const double second = levelOf(out, framesOf(0.5) + edge, framesOf(0.5) + burst - edge);
        const double expectedDb = decibels(static_cast<double>(feedback)) - DelayEffect::kDampingDb * static_cast<double>(damping);
        INFO("Damping " << damping << ": the first echo " << decibels(first / sent) << " dB under the burst, the second "
                        << decibels(second / first) << " dB under the first (expected " << expectedDb << " dB)");
        CHECK(std::fabs(decibels(first / sent)) <= 0.01);
        CHECK(std::fabs(decibels(second / first) - expectedDb) <= 0.2);
        CHECK(second < lastSecond);
        lastSecond = second;
    }
}

TEST_CASE("with Ping-pong the echoes alternate sides, the first on the left", "[effects][delay]") {
    const DelayCase& fixture = caseNamed("Ping-Pong");
    REQUIRE(fixture.values[tembra::fx::delay::kPingPong] == 1.0f);
    const double spacing = fixture.timeMs / 1000.0;
    struct Input {
        float left;
        float right;
    };
    // A sound in the middle, and one on either side alone: the input is summed to the left line.
    for (const Input input : {Input{1.0f, 1.0f}, Input{1.0f, 0.0f}, Input{0.0f, 1.0f}}) {
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, engineValues(fixture));
        std::vector<float> out = impulse(framesOf(6.75 * spacing), input.left, input.right);
        render(delay, out, framesPerBeat(fixture.tempoBpm));
        const double sum = 0.5 * static_cast<double>(input.left + input.right);
        for (int n = 1; n <= 6; ++n) {
            const Peak echo = echoNear(out, n * spacing, spacing);
            INFO("input " << input.left << "/" << input.right << ", echo " << n << ": left " << echo.left << ", right " << echo.right);
            REQUIRE(echo.height > 0.0);
            CHECK(std::fabs(1000.0 * static_cast<double>(echo.frame) / kRate - fixture.echoMs[static_cast<size_t>(n - 1)]) <= 1.0);
            if (n % 2 == 1) {
                CHECK(echo.right == 0.0);
                CHECK(std::fabs(echo.left) > 0.0);
            } else {
                CHECK(echo.left == 0.0);
                CHECK(std::fabs(echo.right) > 0.0);
            }
            if (n == 1) CHECK(std::fabs(echo.left - sum * fixture.echoHeight[0]) <= 1e-3 * fixture.echoHeight[0]);
        }
    }

    // Without it a sound on one side echoes on that side only.
    DelayEffect plain;
    plain.prepare(kRate);
    Settings values = engineValues(fixture);
    values[tembra::fx::delay::kPingPong] = 0.0f;
    applyTo(plain, values);
    std::vector<float> out = impulse(framesOf(3.75 * spacing), 0.0f, 1.0f);
    render(plain, out, framesPerBeat(fixture.tempoBpm));
    for (int n = 1; n <= 3; ++n) {
        const Peak echo = echoNear(out, n * spacing, spacing);
        CHECK(echo.left == 0.0);
        CHECK(std::fabs(echo.right) > 0.0);
    }
}

TEST_CASE("a change of the delay's time while echoes sound adds no step above the signal's own", "[effects][delay]") {
    SECTION("a longer time: the echoes are played slower, never broken") {
        // 250 ms and 350 ms are 55 and 77 periods of the tone.
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, settings(false, 250.0f, 1.0f, 0.35f, 0.3f, false, 0.3f));
        const Glide measured = glide(delay, 4.0, 120.0, 120.0, [&] { applyTo(delay, settings(false, 350.0f, 1.0f, 0.35f, 0.3f, false, 0.3f)); });
        INFO("largest step " << measured.during << " during the glide, " << measured.own << " before it; the tone alone: " << toneStep());
        REQUIRE(measured.own > 1.1 * toneStep());  // the echoes sound, in step with the tone
        CHECK(measured.during <= measured.own + 1e-3);
    }
    SECTION("a shorter time: the echo is played faster by at most 1 + change / 60 ms") {
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, settings(false, 350.0f, 1.0f, 0.0f, 0.0f, false, 0.5f));
        const Glide measured = glide(delay, 2.0, 120.0, 120.0, [&] { applyTo(delay, settings(false, 250.0f, 1.0f, 0.0f, 0.0f, false, 0.5f)); });
        const double fastest = 1.0 + 0.100 / kGlideSeconds;
        INFO("largest step " << measured.during << " during the glide, " << measured.own << " before it");
        REQUIRE(measured.own > 0.99 * toneStep());  // half the tone and half its echo, in step
        CHECK(measured.during <= (0.5 + 0.5 * fastest) * measured.own + 1e-3);
        CHECK(measured.during > measured.own);  // and it did slide: the echo was heard at a higher pitch on the way
    }
    SECTION("Sync switched off: from the note value to the free time") {
        // A quarter at 120 BPM is 500 ms, 110 periods; the free time 600 ms is 132.
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, settings(true, 600.0f, 1.0f, 0.35f, 0.3f, false, 0.3f));
        const Glide measured = glide(delay, 6.0, 120.0, 120.0, [&] { applyTo(delay, settings(false, 600.0f, 1.0f, 0.35f, 0.3f, false, 0.3f)); });
        INFO("largest step " << measured.during << " during the glide, " << measured.own << " before it");
        REQUIRE(measured.own > 1.1 * toneStep());
        CHECK(measured.during <= measured.own + 1e-3);
    }
}

TEST_CASE("a change of tempo while a delay in time echoes adds no step above the signal's own", "[effects][delay]") {
    SECTION("a slower tempo, without any call but the tempo itself") {
        // A quarter at 120 BPM is 500 ms and at 100 BPM 600 ms: 110 and 132 periods of the tone.
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, settings(true, 350.0f, 1.0f, 0.35f, 0.3f, false, 0.3f));
        const Glide measured = glide(delay, 6.0, 120.0, 100.0, [] {});
        INFO("largest step " << measured.during << " during the glide, " << measured.own << " before it; the tone alone: " << toneStep());
        REQUIRE(measured.own > 1.1 * toneStep());
        CHECK(measured.during <= measured.own + 1e-3);
    }
    SECTION("a faster tempo: the echo is played faster by at most 1 + change / 60 ms") {
        // 120 to 150 BPM: 500 ms to 400 ms, 110 and 88 periods.
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, settings(true, 350.0f, 1.0f, 0.0f, 0.0f, false, 0.5f));
        const Glide measured = glide(delay, 2.0, 120.0, 150.0, [] {});
        const double fastest = 1.0 + 0.100 / kGlideSeconds;
        INFO("largest step " << measured.during << " during the glide, " << measured.own << " before it");
        REQUIRE(measured.own > 0.99 * toneStep());
        CHECK(measured.during <= (0.5 + 0.5 * fastest) * measured.own + 1e-3);
        CHECK(measured.during > measured.own);
    }
}

TEST_CASE("a delay in time follows the tempo it is told before each block", "[effects][delay]") {
    DelayEffect delay;
    delay.prepare(kRate);
    applyTo(delay, settings(true, 350.0f, 1.0f, 0.35f, 0.0f, false, 0.3f));
    std::vector<float> first = impulse(framesOf(0.75));
    render(delay, first, framesPerBeat(120.0));
    CHECK(echoNear(first, 0.5, 0.5).frame == framesOf(0.5));
    CHECK(std::fabs(delay.ringSeconds() - 0.5 * (1.0 + 3.0 / -std::log10(0.35))) <= 1e-3);

    // 90 BPM from here on, with no setting touched: after the glide the quarter is 666.67 ms.
    std::vector<float> settle(framesOf(4.0) * 2, 0.0f);
    render(delay, settle, framesPerBeat(90.0));
    std::vector<float> second = impulse(framesOf(1.0));
    render(delay, second, framesPerBeat(90.0));
    const Peak echo = echoNear(second, 60.0 / 90.0, 60.0 / 90.0);
    INFO("the echo at 90 BPM came after " << 1000.0 * static_cast<double>(echo.frame) / kRate << " ms");
    CHECK(std::fabs(static_cast<double>(echo.frame) / kRate - 60.0 / 90.0) <= 0.001);
    CHECK(std::fabs(echo.height - 0.3) <= 1e-3);
    CHECK(std::fabs(delay.ringSeconds() - (60.0 / 90.0) * (1.0 + 3.0 / -std::log10(0.35))) <= 1e-3);

    // A free time does not hear the tempo.
    DelayEffect freeDelay;
    freeDelay.prepare(kRate);
    applyTo(freeDelay, settings(false, 350.0f, 1.0f, 0.35f, 0.0f, false, 0.3f));
    std::vector<float> third = impulse(framesOf(0.5));
    render(freeDelay, third, framesPerBeat(47.0));
    CHECK(echoNear(third, 0.35, 0.2).frame == framesOf(0.35));
}

TEST_CASE("the delay's time is held to what its lines hold", "[effects][delay]") {
    // Four beats at 20 BPM would be 12 s: the lines hold 6.2 s, and that is where the echo comes.
    DelayEffect delay;
    delay.prepare(kRate);
    applyTo(delay, settings(true, 350.0f, 4.0f, 0.0f, 0.0f, false, 1.0f));
    std::vector<float> out = impulse(framesOf(7.0));
    render(delay, out, framesPerBeat(20.0));
    const Peak echo = peakIn(out, 1, out.size() / 2);
    INFO("the echo came after " << static_cast<double>(echo.frame) / kRate << " s");
    CHECK(std::fabs(static_cast<double>(echo.frame) / kRate - tembra::fx::delay::kLineSeconds) <= 0.001);
    CHECK(std::fabs(echo.height - 1.0) <= 1e-3);
    CHECK(std::fabs(delay.ringSeconds() - tembra::fx::delay::kLineSeconds) <= 0.001);
}

TEST_CASE("a feedback above 0.95 is clamped and the echoes always die away", "[effects][delay]") {
    for (const float asked : {0.95f, 1.0f, 1.5f, 40.0f}) {
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, settings(false, 20.0f, 1.0f, asked, 0.0f, false, 1.0f));
        const int echoes = 150;
        std::vector<float> out = impulse(framesOf((echoes + 0.75) * 0.02));
        render(delay, out, framesPerBeat(120.0));
        double previous = 0.0;
        for (int n = 1; n <= echoes; ++n) {
            const Peak echo = echoNear(out, n * 0.02, 0.02);
            if (n > 1) {
                INFO("feedback asked " << asked << ": echo " << n << " is " << decibels(echo.height / previous) << " dB under the one before");
                REQUIRE(std::fabs(decibels(echo.height / previous) - decibels(0.95)) <= 0.01);
            }
            previous = echo.height;
        }
        CHECK(previous < 1e-3);  // 60 dB down after 150 echoes
        CHECK(std::fabs(delay.ringSeconds() - 0.02 * (1.0 + 3.0 / -std::log10(0.95))) <= 1e-2);
    }
}

TEST_CASE("the delay's ring time is the time its echoes take to fall by 60 dB, at least one echo", "[effects][delay]") {
    const double perEcho035 = 1.0 + 3.0 / -std::log10(0.35);
    {
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, engineValues(caseNamed("Feedback 0")));
        delay.setFramesPerBeat(framesPerBeat(120.0));
        CHECK(std::fabs(delay.ringSeconds() - 0.5) <= 1e-6);  // one echo time
    }
    {
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, settings(false, 350.0f, 1.0f, 0.35f, 0.0f, false, 0.3f));
        CHECK(std::fabs(delay.ringSeconds() - 0.35 * perEcho035) <= 1e-4);
        // After that time no echo is above a thousandth of the first; the one before it still is.
        std::vector<float> out = impulse(framesOf(6.0));
        render(delay, out, framesPerBeat(120.0));
        const double first = echoNear(out, 0.35, 0.35).height;
        const double late = peakIn(out, framesOf(delay.ringSeconds()), out.size() / 2).height;
        INFO("first echo " << first << ", the loudest after " << delay.ringSeconds() << " s: " << late);
        CHECK(late <= 1e-3 * first);
        CHECK(peakIn(out, framesOf(delay.ringSeconds() - 0.36), out.size() / 2).height > 1e-3 * first);
    }
    {
        // The longest: the longest time the lines hold at the highest feedback. Bounded.
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, settings(true, 2000.0f, 4.0f, 0.95f, 0.0f, false, 1.0f));
        delay.setFramesPerBeat(framesPerBeat(20.0));
        const double longest = tembra::fx::delay::kLineSeconds * (1.0 + 3.0 / -std::log10(0.95));
        CHECK(std::fabs(delay.ringSeconds() - longest) <= 0.1);
        CHECK(delay.ringSeconds() < 900.0);
    }
}

TEST_CASE("a delay at Mix 0 is the dry signal, bit for bit", "[effects][delay]") {
    const DelayCase& fixture = caseNamed("Mix 0");
    std::vector<float> dry = stereoNoise(framesOf(1.5), 0.9, 51u);
    dry[100] = -0.0f;
    dry[101] = 0.0f;
    for (const uint32_t block : {1u, 37u, 512u, 4096u}) {
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, engineValues(fixture));
        std::vector<float> out = dry;
        render(delay, out, framesPerBeat(fixture.tempoBpm), block);
        INFO("blocks of " << block);
        CHECK(sameBits(out, dry));
    }
}

TEST_CASE("every delay preset renders loud noise without a value that is not a number or a sample above 4.0",
          "[effects][delay]") {
    for (const auto& preset : kDelayPresets) {
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, preset.values);  // a quarter is one beat in 4/4: the note value is the beats
        std::vector<float> out = stereoNoise(framesOf(6.0), 1.0, 61u);
        render(delay, out, framesPerBeat(120.0));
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

TEST_CASE("cutting the delay's blocks anywhere changes no sample", "[effects][delay]") {
    const std::vector<float> dry = stereoNoise(framesOf(0.9), 0.5, 71u);
    const size_t one = framesOf(0.3);  // a new time, feedback, damping and mix, and Ping-pong on, in mid-echo
    const size_t two = framesOf(0.6);  // then a new tempo
    std::vector<float> reference;
    for (const uint32_t block : {4096u, 1u, 7u, 100u, 333u}) {
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, settings(true, 350.0f, 0.25f, 0.5f, 0.3f, false, 0.3f));
        std::vector<float> a(dry.begin(), dry.begin() + static_cast<std::ptrdiff_t>(2 * one));
        std::vector<float> b(dry.begin() + static_cast<std::ptrdiff_t>(2 * one), dry.begin() + static_cast<std::ptrdiff_t>(2 * two));
        std::vector<float> c(dry.begin() + static_cast<std::ptrdiff_t>(2 * two), dry.end());
        render(delay, a, framesPerBeat(120.0), block);
        applyTo(delay, settings(true, 350.0f, 0.5f, 0.8f, 0.7f, true, 0.6f));
        render(delay, b, framesPerBeat(120.0), block);
        render(delay, c, framesPerBeat(97.0), block);
        a.insert(a.end(), b.begin(), b.end());
        a.insert(a.end(), c.begin(), c.end());
        if (reference.empty()) {
            reference = a;
            continue;
        }
        INFO("blocks of " << block);
        CHECK(sameBits(a, reference));
    }
}

TEST_CASE("reset() forgets the echoes and keeps the settings", "[effects][delay]") {
    const Settings values = settings(false, 120.0f, 1.0f, 0.9f, 0.2f, true, 0.5f);
    DelayEffect used;
    used.prepare(kRate);
    applyTo(used, values);
    std::vector<float> noise = stereoNoise(framesOf(1.0), 0.8, 81u);
    render(used, noise, framesPerBeat(120.0));
    used.reset();

    // Nothing of before: silence in, exact silence out.
    std::vector<float> quiet(framesOf(0.5) * 2, 0.0f);
    render(used, quiet, framesPerBeat(120.0));
    CHECK(std::all_of(quiet.begin(), quiet.end(), [](float sample) { return sample == 0.0f; }));

    // The settings are the ones it had: it answers an impulse exactly as a new delay with those settings does.
    used.reset();
    DelayEffect fresh;
    fresh.prepare(kRate);
    applyTo(fresh, values);
    CHECK(used.ringSeconds() == fresh.ringSeconds());
    std::vector<float> fromUsed = impulse(framesOf(1.0));
    std::vector<float> fromFresh = fromUsed;
    render(used, fromUsed, framesPerBeat(120.0));
    render(fresh, fromFresh, framesPerBeat(120.0));
    CHECK(sameBits(fromUsed, fromFresh));
    CHECK(echoNear(fromUsed, 0.12, 0.12).height > 0.0);
}

TEST_CASE("the Ping-pong chip and the Mix knob change the delay's sound without a step", "[effects][delay]") {
    // The tone in step with its echoes, as in the glide cases (250 ms is 55 periods).
    SECTION("Ping-pong on, then off") {
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, settings(false, 250.0f, 1.0f, 0.35f, 0.0f, false, 0.3f));
        const Glide on = glide(delay, 4.0, 120.0, 120.0, [&] { applyTo(delay, settings(false, 250.0f, 1.0f, 0.35f, 0.0f, true, 0.3f)); });
        INFO("largest step " << on.during << " while Ping-pong comes on, " << on.own << " before");
        REQUIRE(on.own > 1.1 * toneStep());
        CHECK(on.during <= on.own + 1e-3);
        const Glide off = glide(delay, 4.0, 120.0, 120.0, [&] { applyTo(delay, settings(false, 250.0f, 1.0f, 0.35f, 0.0f, false, 0.3f)); });
        INFO("largest step " << off.during << " while Ping-pong goes off, " << off.own << " before; with it off: " << on.own);
        CHECK(off.during <= on.own + 1e-3);
    }
    SECTION("Mix up") {
        DelayEffect delay;
        delay.prepare(kRate);
        applyTo(delay, settings(false, 250.0f, 1.0f, 0.35f, 0.0f, false, 0.1f));
        const Glide up = glide(delay, 4.0, 120.0, 120.0, [&] { applyTo(delay, settings(false, 250.0f, 1.0f, 0.35f, 0.0f, false, 1.0f)); });
        // All wet, the tone's echoes alone: the tone's step over 1 - feedback.
        const double allWet = toneStep() / (1.0 - 0.35);
        INFO("largest step " << up.during << " while Mix rises, " << up.own << " before, " << allWet << " all wet");
        CHECK(up.during <= allWet + 1e-3);
        CHECK(up.during >= 0.99 * allWet);
    }
}

TEST_CASE("the delay holds its times at another rate", "[effects][delay]") {
    // The device's rate wins (contracts/effect-dsp.md "Format"): 350 ms is 15 435 frames at 44.1 kHz.
    const double rate = 44100.0;
    DelayEffect delay;
    delay.prepare(rate);
    applyTo(delay, settings(false, 350.0f, 1.0f, 0.35f, 0.0f, false, 0.3f));
    std::vector<float> out = impulse(static_cast<size_t>(rate));
    render(delay, out, framesPerBeat(120.0, rate));
    const Peak echo = peakIn(out, 1, out.size() / 2);
    CHECK(echo.frame == 15435u);
    CHECK(std::fabs(echo.height - 0.3) <= 1e-3);
}
