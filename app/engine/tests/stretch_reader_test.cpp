// Clips that follow the tempo (contracts/clip-tempo.md): reading a decoder at another speed with the pitch kept.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <memory>
#include <vector>

#include "fake_decoder.h"
#include "timeline/stretch_reader.h"

namespace {

constexpr uint32_t kRate = 48000;
constexpr double kPi = 3.14159265358979323846;

tembra::FakeDecoder::Sample sine(double hz, float gain = 0.5f) {
    return [=](int64_t frame, uint32_t) { return gain * static_cast<float>(std::sin(2.0 * kPi * hz * static_cast<double>(frame) / kRate)); };
}

/** A 5 ms burst of 2 kHz every [every] frames: where it lands says where the reader is. */
tembra::FakeDecoder::Sample bursts(int64_t every) {
    return [=](int64_t frame, uint32_t) {
        const int64_t at = frame % every;
        return at < 240 ? 0.8f * static_cast<float>(std::sin(2.0 * kPi * 2000.0 * static_cast<double>(at) / kRate)) : 0.0f;
    };
}

std::vector<float> readAll(tembra::StretchReader& reader, tembra::Decoder& decoder, size_t limit = SIZE_MAX) {
    std::vector<float> out;
    std::vector<float> block(1000 * decoder.channels());
    while (out.size() / decoder.channels() < limit) {
        const size_t got = reader.read(decoder, block.data(), 1000);
        out.insert(out.end(), block.begin(), block.begin() + static_cast<std::ptrdiff_t>(got * decoder.channels()));
        if (got < 1000) break;
    }
    return out;
}

double crossingsPerSecond(const std::vector<float>& mono, size_t from, size_t to) {
    size_t crossings = 0;
    for (size_t i = from + 1; i < to; ++i) if (mono[i - 1] < 0.0f && mono[i] >= 0.0f) ++crossings;
    return static_cast<double>(crossings) * kRate / static_cast<double>(to - from);
}

/** The energy-weighted centre of [mono] over [from, to). */
double centre(const std::vector<float>& mono, int64_t from, int64_t to) {
    double energy = 0.0, weighted = 0.0;
    for (int64_t i = std::max<int64_t>(0, from); i < std::min<int64_t>(to, static_cast<int64_t>(mono.size())); ++i) {
        const double e = static_cast<double>(mono[static_cast<size_t>(i)]) * mono[static_cast<size_t>(i)];
        energy += e;
        weighted += e * static_cast<double>(i);
    }
    return energy > 0.0 ? weighted / energy : -1.0;
}

}  // namespace

TEST_CASE("the length follows the speed exactly and the pitch stays", "[timeline][stretch]") {
    for (const double speed : {160.0 / 124.0, 90.0 / 124.0, 2.0, 0.5}) {
        INFO("speed " << speed);
        tembra::FakeDecoder decoder(kRate * 4, 1, kRate, sine(440.0));
        tembra::StretchReader reader(1, kRate);
        REQUIRE(reader.seek(decoder, 0, speed));
        const auto out = readAll(reader, decoder);
        REQUIRE(static_cast<int64_t>(out.size()) == std::llround(kRate * 4 / speed));
        const double hz = crossingsPerSecond(out, out.size() / 4, out.size() * 3 / 4);
        CHECK(std::abs(hz - 440.0) < 4.0);
        float peak = 0.0f;
        for (size_t i = out.size() / 4; i < out.size() * 3 / 4; ++i) peak = std::max(peak, std::abs(out[i]));
        CHECK(peak > 0.4f);
        CHECK(peak < 0.6f);
    }
}

TEST_CASE("a beat in the audio lands on the same beat at every speed", "[timeline][stretch]") {
    const int64_t every = 24000;
    for (const double speed : {160.0 / 124.0, 90.0 / 124.0}) {
        INFO("speed " << speed);
        tembra::FakeDecoder decoder(every * 12, 1, kRate, bursts(every));
        tembra::StretchReader reader(1, kRate);
        REQUIRE(reader.seek(decoder, 0, speed));
        const auto out = readAll(reader, decoder);
        for (int64_t beat = 1; beat < 11; ++beat) {
            const double expected = (static_cast<double>(beat * every) + 120.0) / speed;
            const double at = centre(out, std::llround(expected) - 4000, std::llround(expected) + 4000);
            CHECK(std::abs(at - expected) < 480.0);  // 10 ms
        }
    }
}

TEST_CASE("a seek lands where a read from the start would be, at full level from its first frame", "[timeline][stretch]") {
    const double speed = 160.0 / 124.0;
    const int64_t every = 24000;
    const int64_t target = 60000;
    tembra::FakeDecoder decoder(every * 12, 1, kRate, bursts(every));
    tembra::StretchReader reader(1, kRate);
    REQUIRE(reader.seek(decoder, target, speed));
    const auto out = readAll(reader, decoder, 60000);
    const int64_t beat = static_cast<int64_t>(std::ceil(target * speed / every));
    const double expected = (static_cast<double>(beat * every) + 120.0) / speed - target;
    CHECK(std::abs(centre(out, std::llround(expected) - 4000, std::llround(expected) + 4000) - expected) < 480.0);

    tembra::FakeDecoder tone(kRate * 8, 1, kRate, sine(440.0));
    REQUIRE(reader.seek(tone, 96000, speed));
    const auto steady = readAll(reader, tone, 4000);
    float early = 0.0f;
    for (size_t i = 0; i < 480; ++i) early = std::max(early, std::abs(steady[i]));
    CHECK(early > 0.4f);  // no fade-in after a seek
}

TEST_CASE("stereo channels stay apart and a position past the end reads nothing", "[timeline][stretch]") {
    tembra::FakeDecoder decoder(kRate * 2, 2, kRate, [](int64_t frame, uint32_t channel) {
        return channel == 0 ? 0.5f * static_cast<float>(std::sin(2.0 * kPi * 440.0 * static_cast<double>(frame) / kRate)) : 0.0f;
    });
    tembra::StretchReader reader(2, kRate);
    REQUIRE(reader.seek(decoder, 0, 1.25));
    const auto out = readAll(reader, decoder);
    float right = 0.0f;
    for (size_t i = 1; i < out.size(); i += 2) right = std::max(right, std::abs(out[i]));
    CHECK(right < 0.01f);
    REQUIRE_FALSE(reader.seek(decoder, kRate * 2, 1.25));
    std::vector<float> none(200);
    REQUIRE(reader.read(decoder, none.data(), 100) == 0);
}
