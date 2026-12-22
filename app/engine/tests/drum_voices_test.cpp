// The drum voices (feature 014; contracts/engine-c-abi-v12.md rules 5 to 8 and 11; contracts/drum-sounds-and-timing.md
// §4). The first cases drive one track's DrumVoices directly: the three levels, the re-hit's 3 ms release, the hats,
// the two 10 ms ramps of a sound, the sixteen voices. The last ones drive the renderer through the harness of
// transport_renderer_test: a kit change under a ringing voice, pause, resume and seek.
#include <catch2/catch_approx.hpp>
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <memory>
#include <vector>

#include "drum_fixtures.h"
#include "drum_harness.h"
#include "drums/drum_voices.h"

using namespace tembra::drumfx;
using Catch::Approx;

namespace {

constexpr double kPi = 3.14159265358979323846;

std::vector<float> sine(uint32_t frames, double hz, float amplitude, uint32_t rate = 48000) {
    std::vector<float> out(frames);
    for (uint32_t i = 0; i < frames; ++i) out[i] = amplitude * static_cast<float>(std::sin(2.0 * kPi * hz * i / rate));
    return out;
}

std::vector<float> flat(uint32_t frames, float value) { return std::vector<float>(frames, value); }

std::vector<float> render(tembra::DrumVoices& voices, uint32_t frames, uint32_t block = 256) {
    std::vector<float> out(frames, 99.0f);
    for (uint32_t done = 0; done < frames;) {
        const uint32_t n = std::min(block, frames - done);
        voices.render(out.data() + done, n);
        done += n;
    }
    return out;
}

double rms(const float* samples, size_t count) {
    double sum = 0.0;
    for (size_t i = 0; i < count; ++i) sum += static_cast<double>(samples[i]) * samples[i];
    return std::sqrt(sum / static_cast<double>(count));
}

double decibels(double ratio) { return 20.0 * std::log10(ratio); }

/** The release's gain at its k-th frame of [frames]: a raised cosine from 1 (k = 0) to 0 (k = frames). */
double release(uint32_t k, uint32_t frames) { return 0.5 * (1.0 + std::cos(kPi * k / frames)); }

float largestStep(const std::vector<float>& samples, size_t from, size_t to) {
    float largest = 0.0f;
    for (size_t i = std::max<size_t>(from, 1); i < to; ++i) largest = std::max(largest, std::fabs(samples[i] - samples[i - 1]));
    return largest;
}

const float kUnity[8] = {1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f};

}  // namespace

TEST_CASE("Accent, Normal and Soft are 0, -4 and -12 dB of the sound's level", "[drums][voices]") {
    const std::vector<float> sample = sine(4800, 480.0, 0.5f);
    const double reference = rms(sample.data(), sample.size());
    struct Row {
        uint32_t level;
        double db;
    };
    for (const Row row : {Row{TEMBRA_DRUM_ACCENT, 0.0}, Row{TEMBRA_DRUM_NORMAL, -4.0}, Row{TEMBRA_DRUM_SOFT, -12.0}}) {
        INFO("level " << row.level);
        tembra::DrumVoices voices;
        voices.start(kSnare, row.level, sample.data(), 4800, false);
        REQUIRE(voices.active());
        const std::vector<float> out = render(voices, 6000);
        CHECK(decibels(rms(out.data(), 4800) / reference) == Approx(row.db).margin(0.5));
        CHECK(decibels(rms(out.data(), 4800) / reference) == Approx(row.db).margin(0.02));  // the gains are -4.0 and -12.0 to a hundredth
        // The voice is the sample, scaled: it begins at its first frame and ends with its last.
        const float gain = tembra::DrumVoices::levelGain(row.level);
        for (uint32_t i = 0; i < 4800; i += 37) CHECK(out[i] == Approx(sample[i] * gain).margin(1e-6));
        CHECK_FALSE(voices.active());
        for (uint32_t i = 4800; i < 6000; ++i) REQUIRE(out[i] == 0.0f);
    }
    // The sound's own level multiplies in: silence to +6 dB.
    float gains[8] = {1.0f, 2.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f};
    tembra::DrumVoices voices;
    voices.setSettings(gains, 0xff);
    voices.start(kSnare, TEMBRA_DRUM_NORMAL, sample.data(), 4800, false);
    const std::vector<float> out = render(voices, 4800, 96);
    CHECK(decibels(rms(out.data(), 4800) / reference) == Approx(-4.0 + 6.02).margin(0.05));
    CHECK(tembra::DrumVoices::levelGain(0) == 0.0f);
    CHECK(tembra::DrumVoices::levelGain(4) == 0.0f);
}

TEST_CASE("a hit that is not one is not started, and a voice ends with its sample", "[drums][voices]") {
    const std::vector<float> sample = flat(100, 0.25f);
    tembra::DrumVoices voices;
    voices.start(kKick, 0, sample.data(), 100, false);      // an empty step's level
    voices.start(kKick, 4, sample.data(), 100, false);
    voices.start(8, TEMBRA_DRUM_ACCENT, sample.data(), 100, false);  // no such sound
    voices.start(kKick, TEMBRA_DRUM_ACCENT, nullptr, 100, false);    // no sample
    voices.start(kKick, TEMBRA_DRUM_ACCENT, sample.data(), 0, false);
    CHECK_FALSE(voices.active());
    voices.start(kKick, TEMBRA_DRUM_ACCENT, sample.data(), 100, false);
    CHECK(voices.activeCount() == 1);
    std::vector<float> out(256, 9.0f);
    CHECK(voices.render(out.data(), 64) == 1);  // the voices that sounded in the stretch
    CHECK(voices.active());
    CHECK(voices.render(out.data() + 64, 64) == 1);
    CHECK_FALSE(voices.active());
    CHECK(voices.render(out.data() + 128, 128) == 0);
    for (uint32_t i = 0; i < 256; ++i) REQUIRE(out[i] == (i < 100 ? 0.25f : 0.0f));
}

TEST_CASE("a re-hit releases the ringing instance in 3 ms and makes no step above the release's own", "[drums][voices]") {
    // 480 Hz at half scale: a period is 100 frames, so at frame 4 825 the ringing instance stands at its peak, where a
    // cut would be a step of 0.5.
    const std::vector<float> sample = sine(24000, 480.0, 0.5f);
    tembra::DrumVoices voices;
    const uint32_t n = voices.releaseFrames();
    REQUIRE(n == 144);
    voices.start(kSnare, TEMBRA_DRUM_ACCENT, sample.data(), 24000, false);
    std::vector<float> out = render(voices, 4825, 96);
    REQUIRE(out[4824] == Approx(sample[4824]).margin(1e-6));
    voices.start(kSnare, TEMBRA_DRUM_ACCENT, sample.data(), 24000, false);
    CHECK(voices.activeCount() == 2);
    const std::vector<float> after = render(voices, 2000, 96);
    out.insert(out.end(), after.begin(), after.end());

    // The new instance from its first frame, the old one under a raised cosine that reaches zero after 3 ms.
    for (uint32_t k = 0; k < 2000; ++k) {
        const double old = k + 1 < n ? sample[4825 + k] * release(k + 1, n) : 0.0;
        REQUIRE(out[4825 + k] == Approx(sample[k] + old).margin(2e-6));
    }
    CHECK(voices.activeCount() == 1);
    // No doubling after the release: one instance sounds.
    CHECK(rms(out.data() + 4825 + n, 1000) == Approx(rms(sample.data() + n, 1000)).margin(1e-6));
    // The largest step around the re-hit is what two sines and the release's own slope make, far from the cut's 0.5.
    const double sineStep = 0.5 * 2.0 * std::sin(kPi * 480.0 / 48000.0);
    const double releaseStep = 0.5 * (release(n / 2, n) - release(n / 2 + 1, n));  // the raised cosine's steepest frame at the peak's height
    CHECK(largestStep(out, 4800, 4825 + 2 * n) <= 2.0 * sineStep + releaseStep + 1e-6);
    CHECK(largestStep(out, 4800, 4825 + 2 * n) < 0.07f);

    SECTION("a third hit inside the release ends what was releasing and releases what was sounding") {
        tembra::DrumVoices fast;
        const std::vector<float> one = flat(4800, 0.1f);
        fast.start(kKick, TEMBRA_DRUM_ACCENT, one.data(), 4800, false);
        std::vector<float> head = render(fast, 48, 48);
        fast.start(kKick, TEMBRA_DRUM_ACCENT, one.data(), 4800, false);
        head = render(fast, 48, 48);
        CHECK(head[0] == Approx(0.1 + 0.1 * release(1, n)).margin(1e-6));
        fast.start(kKick, TEMBRA_DRUM_ACCENT, one.data(), 4800, false);
        CHECK(fast.activeCount() == 2);  // never three of one sound
        head = render(fast, 200, 48);
        CHECK(head[0] == Approx(0.1 + 0.1 * release(1, n)).margin(1e-6));
        CHECK(head[199] == Approx(0.1).margin(1e-6));
    }
}

TEST_CASE("a Closed Hat releases the Open Hat of its track and nothing else is ever cut", "[drums][voices]") {
    // Each sound a flat sample of its own height, so the sum names the instances that sound.
    std::vector<std::vector<float>> samples;
    for (uint32_t sound = 0; sound < 8; ++sound) samples.push_back(flat(48000, 0.01f * static_cast<float>(sound + 1)));
    tembra::DrumVoices voices;
    tembra::DrumVoices other;  // another track
    const uint32_t n = voices.releaseFrames();
    for (uint32_t sound = 0; sound < 8; ++sound) voices.start(sound, TEMBRA_DRUM_ACCENT, samples[sound].data(), 48000, false);
    other.start(kOpenHat, TEMBRA_DRUM_ACCENT, samples[kOpenHat].data(), 48000, false);
    REQUIRE(voices.activeCount() == 8);  // the Open Hat started after the Closed Hat of the same frame: it sounds
    std::vector<float> out = render(voices, 1000);
    CHECK(out[999] == Approx(0.36).margin(1e-6));

    voices.start(kClosedHat, TEMBRA_DRUM_ACCENT, samples[kClosedHat].data(), 48000, false);
    out = render(voices, 1000);
    // The Open Hat (0.05) and the Closed Hat's own old instance (0.04) fade under the raised cosine; six sounds, and
    // the new Closed Hat, stand.
    for (uint32_t k = 0; k < 1000; ++k) {
        const double fading = k + 1 < n ? 0.09 * release(k + 1, n) : 0.0;
        REQUIRE(out[k] == Approx(0.31 + fading).margin(2e-6));
    }
    CHECK(voices.activeCount() == 7);
    CHECK(render(other, 1000)[999] == Approx(0.05).margin(1e-6));  // another track's Open Hat rings on

    // No other sound ends another: a re-hit releases its own old instance only, and an Open Hat releases no Closed Hat.
    for (const uint32_t sound : {static_cast<uint32_t>(kKick), static_cast<uint32_t>(kSnare), static_cast<uint32_t>(kClap), static_cast<uint32_t>(kLowTom), static_cast<uint32_t>(kHighTom), static_cast<uint32_t>(kCrash)}) {
        INFO("sound " << sound);
        voices.start(sound, TEMBRA_DRUM_ACCENT, samples[sound].data(), 48000, false);
        out = render(voices, 400);
        CHECK(out[0] == Approx(0.31 + 0.01 * (sound + 1) * release(1, n)).margin(2e-6));
        CHECK(out[399] == Approx(0.31).margin(2e-6));
        CHECK(voices.activeCount() == 7);
    }
    voices.start(kOpenHat, TEMBRA_DRUM_ACCENT, samples[kOpenHat].data(), 48000, false);
    out = render(voices, 400);
    CHECK(out[0] == Approx(0.36).margin(2e-6));
    CHECK(out[399] == Approx(0.36).margin(2e-6));
    CHECK(voices.activeCount() == 8);

    // A tapped Closed Hat does the same (rule 6: from a pattern or a tap).
    voices.start(kClosedHat, TEMBRA_DRUM_SOFT, samples[kClosedHat].data(), 48000, true);
    out = render(voices, 400);
    CHECK(out[399] == Approx(0.31 - 0.04 + 0.04 * 0.251).margin(2e-6));
}

TEST_CASE("a sound's level and its audibility each ramp over 10 ms, and a sound that is not audible keeps running", "[drums][voices]") {
    const std::vector<float> sample = flat(48000, 0.5f);
    tembra::DrumVoices voices;
    voices.start(kSnare, TEMBRA_DRUM_ACCENT, sample.data(), 48000, false);
    std::vector<float> out = render(voices, 480);
    CHECK(out[479] == 0.5f);

    float gains[8] = {1.0f, 0.25f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f};
    voices.setSettings(gains, 0xff);
    out = render(voices, 240, 96);
    for (uint32_t k = 0; k < 240; ++k) REQUIRE(out[k] == Approx(0.5 * (1.0 - 0.75 * (k + 1) / 480.0)).margin(1e-5));
    voices.setSettings(gains, 0xff);  // the same targets again (another edit's table): the ramp goes on, it does not begin again
    out = render(voices, 480, 96);
    for (uint32_t k = 0; k < 240; ++k) REQUIRE(out[k] == Approx(0.5 * (1.0 - 0.75 * (k + 241) / 480.0)).margin(1e-5));
    for (uint32_t k = 240; k < 480; ++k) REQUIRE(out[k] == 0.125f);
    // 10 ms, no click: no step above the ramp's own (its last one lands on the target and carries the float rounding of the way).
    CHECK(largestStep(out, 0, 480) <= 0.5f * 0.75f / 480.0f + 1e-5f);

    // Muted (or silenced by another sound's solo): to zero in 10 ms, and the voice runs on.
    voices.setSettings(gains, 0xffu & ~(1u << kSnare));
    out = render(voices, 960, 256);
    for (uint32_t k = 0; k < 480; ++k) REQUIRE(out[k] == Approx(0.125 * (1.0 - (k + 1) / 480.0)).margin(1e-5));
    for (uint32_t k = 480; k < 960; ++k) REQUIRE(out[k] == 0.0f);
    CHECK(voices.active());
    // Unmuted: heard again from where the sample now stands, without a jump.
    voices.setSettings(gains, 0xff);
    out = render(voices, 960, 256);
    for (uint32_t k = 0; k < 480; ++k) REQUIRE(out[k] == Approx(0.125 * (k + 1) / 480.0).margin(1e-5));
    CHECK(out[959] == 0.125f);

    SECTION("a sound with no voice in the air takes its settings at once") {
        tembra::DrumVoices fresh;
        float loud[8] = {2.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f};
        fresh.setSettings(loud, 0xff);
        fresh.start(kKick, TEMBRA_DRUM_ACCENT, sample.data(), 480, false);
        out = render(fresh, 600);
        CHECK(out[0] == 1.0f);
        CHECK(out[479] == 1.0f);
        // A level set after the voice ended, mid-ramp or not, is there at the next hit's first frame.
        float quiet[8] = {0.5f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f};
        fresh.start(kKick, TEMBRA_DRUM_ACCENT, sample.data(), 100, false);
        fresh.setSettings(quiet, 0xff);  // ramping while the short voice rings
        out = render(fresh, 300);
        CHECK(out[299] == 0.0f);
        fresh.setSettings(loud, 0xff);
        fresh.start(kKick, TEMBRA_DRUM_ACCENT, sample.data(), 100, false);
        out = render(fresh, 10);
        CHECK(out[0] == 1.0f);
    }
    SECTION("a muted sound is silent from a pattern and heard from a tap") {
        tembra::DrumVoices muted;
        muted.setSettings(kUnity, 0xffu & ~(1u << kClap));
        muted.start(kClap, TEMBRA_DRUM_ACCENT, sample.data(), 2400, false);
        out = render(muted, 480);
        CHECK(muted.active());
        for (uint32_t k = 0; k < 480; ++k) REQUIRE(out[k] == 0.0f);
        muted.start(kClap, TEMBRA_DRUM_NORMAL, sample.data(), 2400, true);  // the tap (rule 9): audible taken as 1
        out = render(muted, 480);
        CHECK(out[200] == Approx(0.5 * 0.631).margin(1e-6));
    }
}

TEST_CASE("a track never has more than sixteen voices, two a sound", "[drums][voices]") {
    std::vector<std::vector<float>> samples;
    for (uint32_t sound = 0; sound < 8; ++sound) samples.push_back(flat(9600, 0.01f));
    tembra::DrumVoices voices;
    const uint32_t n = voices.releaseFrames();
    std::vector<float> out(4096);
    // Closed Hat and Open Hat last, so the hat rule releases an instance that is counted until its 3 ms are over.
    for (uint32_t round = 0; round < 3; ++round) {
        for (uint32_t sound = 0; sound < 8; ++sound) voices.start(sound, TEMBRA_DRUM_ACCENT, samples[sound].data(), 9600, false);
        CHECK(voices.activeCount() == (round == 0 ? 8u : 16u));
        CHECK(voices.render(out.data(), 16) == (round == 0 ? 8u : 16u));
    }
    CHECK(voices.activeCount() == tembra::DrumVoices::kVoices);
    voices.render(out.data(), n);
    CHECK(voices.activeCount() == 8);
}

TEST_CASE("releaseAll lets every voice go in 3 ms, endAll at once, and the release follows the stream's rate", "[drums][voices]") {
    const std::vector<float> sample = flat(48000, 0.2f);
    tembra::DrumVoices voices;
    const uint32_t n = voices.releaseFrames();
    voices.start(kKick, TEMBRA_DRUM_ACCENT, sample.data(), 48000, false);
    voices.start(kCrash, TEMBRA_DRUM_ACCENT, sample.data(), 48000, false);
    std::vector<float> out = render(voices, 100);
    voices.releaseAll();
    voices.releaseAll();  // a second seek inside the release does not begin it again
    out = render(voices, 400, 96);
    for (uint32_t k = 0; k < 400; ++k) REQUIRE(out[k] == Approx(k + 1 < n ? 0.4 * release(k + 1, n) : 0.0).margin(2e-6));
    CHECK_FALSE(voices.active());

    voices.start(kKick, TEMBRA_DRUM_ACCENT, sample.data(), 48000, false);
    voices.start(kKick, TEMBRA_DRUM_ACCENT, sample.data(), 48000, false);
    voices.endAll();
    CHECK(voices.activeCount() == 0);
    out = render(voices, 64);
    for (const float value : out) REQUIRE(value == 0.0f);

    CHECK(tembra::DrumVoices(44100).releaseFrames() == 132);
    CHECK(tembra::DrumVoices(96000).releaseFrames() == 288);
    tembra::DrumVoices slow(44100);
    slow.start(kKick, TEMBRA_DRUM_ACCENT, sample.data(), 48000, false);
    float gains[8] = {0.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f};
    slow.setSettings(gains, 0xff);
    out = render(slow, 500);
    CHECK(out[439] > 0.0f);  // the ramp is 441 frames at 44.1 kHz
    CHECK(out[441] == 0.0f);
}

TEST_CASE("the voices know the track they belong to by its token", "[drums][voices]") {
    tembra::DrumVoices voices;
    CHECK_FALSE(voices.held());
    CHECK_FALSE(voices.holds(0));
    voices.take(7);
    CHECK(voices.holds(7));
    CHECK_FALSE(voices.holds(8));
    voices.take(0);
    CHECK(voices.holds(0));
    voices.drop();
    CHECK_FALSE(voices.holds(0));
}

// --- Through the renderer -------------------------------------------------------------------------------------------

namespace {

using tembra::harness::tempoOf;

/** One bar in 4/4 on track 0 with a Crash (9 600 frames long) on its first step, repeated for 64 beats. */
std::unique_ptr<tembra_drum_table> crashOnOne(uint32_t version = 1, uint32_t kit = 0) {
    auto table = makeTable(kFourFour, version);
    drumTrack(*table, 0, 1, kit);
    tembra_pattern_clip& clip = addClip(*table, 0, 0.0, 64.0);
    setStep(clip, 0, 0, kCrash, TEMBRA_DRUM_ACCENT);
    return table;
}

}  // namespace

TEST_CASE("a kit change leaves a ringing voice its sample to the end and gives new hits the new kit", "[drums][voices][renderer]") {
    DrumHarness d(1);
    d.publish(*crashOnOne(1, 0));
    d.h.play(tempoOf(120.0));
    std::vector<float> out = d.render(1024);
    const std::vector<float>& crash = d.pcm(0, kCrash);
    REQUIRE(out[0] == Approx(crash[0]).margin(1e-6));

    d.publish(*crashOnOne(2, 1));  // the same track, the next kit
    REQUIRE(d.renderer().triggerDrum(0, kKick, TEMBRA_DRUM_ACCENT));
    out = d.render(9600);
    CHECK(d.renderer().drumState().table_version == 2);
    const std::vector<float>& kick = d.pcm(1, kKick);  // the tap is a new hit: the new kit's Kick
    for (size_t i = 0; i < 9600; ++i) {
        const float ringing = 1024 + i < crash.size() ? crash[1024 + i] : 0.0f;  // no jump, no cut, the old sample to its last frame
        const float tapped = i < kick.size() ? kick[i] : 0.0f;
        REQUIRE(out[i] == Approx(ringing + tapped).margin(2e-6));
    }
    // The pattern's next Crash, a bar later, is the new kit's.
    out = d.render(96000 - 10624 + 256);
    CHECK(out[96000 - 10624] == Approx(d.pcm(1, kCrash)[0]).margin(1e-6));
    CHECK(d.renderer().lateHits() == 0);
}

TEST_CASE("pause ends every voice after the 5 ms release, and nothing of it returns when playback resumes", "[drums][voices][renderer]") {
    for (const uint32_t block : tembra::harness::kBlocks) {
        INFO("block " << block);
        DrumHarness d(1);
        d.publish(*crashOnOne());
        d.h.play(tempoOf(120.0));
        const uint32_t played = 4800;  // the Crash half way
        d.render(played, block);
        REQUIRE(d.renderer().triggerDrum(0, kOpenHat, TEMBRA_DRUM_ACCENT));  // a tapped voice is a voice like the others
        d.render(block, block);
        const uint32_t at = played + block;
        const std::vector<float>& crash = d.pcm(0, kCrash);
        const std::vector<float>& hat = d.pcm(0, kOpenHat);

        d.renderer().pause();
        std::vector<float> out = d.render(2048, block);
        for (uint32_t i = 0; i < 2048; ++i) {
            const double gain = i < 240 ? static_cast<double>(240 - i) / 240.0 : 0.0;  // the bus's 5 ms release
            REQUIRE(out[i] == Approx((crash[at + i] + hat[block + i]) * gain).margin(2e-6));
        }
        for (uint32_t i = 240; i < 2048; ++i) REQUIRE(out[i] == 0.0f);

        // Resume from the same place: 4 400 frames of the Crash and of the hat were left, and none of them sounds.
        d.h.play(tempoOf(120.0));
        out = d.render(4096, block);
        CHECK(silent(out));
        CHECK(d.renderer().lateHits() == 0);
    }
}

TEST_CASE("play inside the 5 ms of a pause's release still ends every voice", "[drums][voices][renderer]") {
    // Blocks of 96 frames: the release takes three of them, and Play arrives after the first.
    DrumHarness d(1);
    d.publish(*crashOnOne());
    d.h.play(tempoOf(120.0));
    d.render(4800, 96);
    d.renderer().pause();
    const std::vector<float> tail = d.render(96, 96);
    CHECK(tail[0] != 0.0f);
    d.h.play(tempoOf(120.0));
    CHECK(silent(d.render(4800, 96)));  // from frame 4 800 again: 4 800 frames of the Crash were left, and none sounds
}

TEST_CASE("a seek releases every voice in 3 ms, playing and stopped, and nothing of it returns", "[drums][voices][renderer]") {
    const uint32_t n = tembra::DrumVoices(48000).releaseFrames();
    SECTION("playing") {
        DrumHarness d(1);
        d.publish(*crashOnOne());
        d.h.play(tempoOf(120.0));
        d.render(4096);
        const std::vector<float>& crash = d.pcm(0, kCrash);
        d.h.seek(36000);  // a beat and a half in: no hit near it
        const std::vector<float> out = d.render(4096);
        for (uint32_t k = 0; k < 4096; ++k) REQUIRE(out[k] == Approx(k + 1 < n ? crash[4096 + k] * release(k + 1, n) : 0.0).margin(2e-6));
    }
    SECTION("stopped, a tapped voice") {
        DrumHarness d(1);
        d.publish(*crashOnOne());
        d.render(256);
        REQUIRE(d.renderer().triggerDrum(0, kCrash, TEMBRA_DRUM_ACCENT));
        d.render(1024);
        const std::vector<float>& crash = d.pcm(0, kCrash);
        d.h.seek(36000);
        const std::vector<float> out = d.render(2048);
        for (uint32_t k = 0; k < 2048; ++k) REQUIRE(out[k] == Approx(k + 1 < n ? crash[1024 + k] * release(k + 1, n) : 0.0).margin(2e-6));
    }
    SECTION("the hit on the frame playback starts at sounds") {
        DrumHarness d(1);
        d.publish(*crashOnOne());
        d.h.seek(96000);  // the second bar's first step
        d.render(512);
        d.h.play(tempoOf(120.0));
        const std::vector<float> out = d.render(512);
        const std::vector<float>& crash = d.pcm(0, kCrash);
        for (uint32_t k = 0; k < 512; ++k) REQUIRE(out[k] == Approx(crash[k]).margin(1e-6));
    }
}
