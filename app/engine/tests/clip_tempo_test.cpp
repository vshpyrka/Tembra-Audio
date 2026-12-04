// Clips that follow the tempo through the renderer (contracts/clip-tempo.md): the pad of the demo project, cut in two,
// at 124 and at 160 BPM; the beat position over a tempo change; the clips that keep their own speed.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <vector>

#include "renderer_harness.h"

using namespace tembra::harness;

namespace {

constexpr int64_t kHalf = 743226;  // DemoProject.PAD_SPLIT_FRAMES: 32 beats at 124 BPM

float loudest(const std::vector<float>& left, size_t from, size_t to) {
    float peak = 0.0f;
    for (size_t i = from; i < std::min(to, left.size()); ++i) peak = std::max(peak, std::abs(left[i]));
    return peak;
}

}  // namespace

TEST_CASE("a clip keeps its beats at every tempo: the demo's two pad halves meet at beat 32", "[transport][tempo]") {
    for (const double bpm : {90.0, 124.0, 160.0}) {
        INFO("bpm " << bpm);
        tembra::ClipState first;
        first.startBeats = 0.0;
        first.offsetFrames = 0;
        first.lengthFrames = first.outLength = kHalf;
        first.sourceRate = kRate;
        first.tempoBpm = 124;
        tembra::ClipState second = first;
        second.startBeats = 32.0;
        second.offsetFrames = second.outOffset = kHalf;
        const tembra::TempoMap tempo = tempoOf(bpm);
        const tembra::ClipPlacement a = tembra::placeClip(first, tempo);
        const tembra::ClipPlacement b = tembra::placeClip(second, tempo);
        CHECK(a.start == 0);
        CHECK(std::abs(a.start + a.length - b.start) <= 1);
        CHECK(std::abs(b.start + b.length - tempo.beatsToFrame(64.0)) <= 1);
        CHECK(std::abs(a.offset + a.length - b.offset) <= 1);  // one read of the source flows over the join
        CHECK(a.speed == bpm / 124.0);
        first.tempoBpm = 0;  // the switch is off: its own speed, as before
        const tembra::ClipPlacement own = tembra::placeClip(first, tempo);
        CHECK(own.length == kHalf);
        CHECK(own.speed == 1.0);
    }
}

TEST_CASE("a split anywhere, at any tempo, joins within the frames a source continues over", "[transport][tempo]") {
    for (const uint32_t sourceRate : {44100u, 48000u}) {
        for (int bpm = 40; bpm <= 240; bpm += 7) {
            for (int64_t cut = 10007; cut < 400000; cut += 37199) {
                tembra::ClipState first;
                first.startBeats = 3.7;
                first.offsetFrames = 1234;
                first.lengthFrames = cut;
                first.sourceRate = sourceRate;
                first.tempoBpm = 97;
                const auto scaled = [&](int64_t frames) { return std::llround(static_cast<double>(frames) * kRate / sourceRate); };
                first.outOffset = scaled(first.offsetFrames);
                first.outLength = scaled(first.lengthFrames);
                tembra::ClipState second = first;
                second.startBeats = 3.7 + static_cast<double>(cut) / sourceRate * 97.0 / 60.0;
                second.offsetFrames = 1234 + cut;
                second.outOffset = scaled(second.offsetFrames);
                const tembra::TempoMap tempo = tempoOf(bpm);
                const tembra::ClipPlacement a = tembra::placeClip(first, tempo);
                const tembra::ClipPlacement b = tembra::placeClip(second, tempo);
                REQUIRE(std::abs(a.offset + (b.start - a.start) - b.offset) <= tembra::ClipSource::kSlipFrames);
            }
        }
    }
}

TEST_CASE("at the clip's own tempo a following clip is bit-identical to its source", "[transport][tempo]") {
    const auto renderWith = [](uint32_t clipTempo) {
        Harness h;
        tembra::ClipSource* source = h.addSource(kLongSource, offsetRamp(0.2f));
        h.arrange({{0, source, 0.0, 0, kLongSource, clipTempo}});
        h.play();
        return h.render(48000, 256);
    };
    REQUIRE(renderWith(124) == renderWith(0));
}

TEST_CASE("the split pad plays through its join at another tempo without a gap or a starved source", "[transport][tempo]") {
    for (const uint32_t block : kBlocks) {
        INFO("block " << block);
        Harness h;
        tembra::ClipSource* source = h.addSource(kHalf * 2, [](int64_t frame, uint32_t) {
            return 0.5f * static_cast<float>(std::sin(2.0 * 3.14159265358979 * 440.0 * static_cast<double>(frame) / kRate));
        });
        const tembra::TempoMap tempo = tempoOf(160.0);
        h.renderer().setTempo(tempo);
        h.arrange({{0, source, 0.0, 0, kHalf, 124}, {0, source, 32.0, kHalf, kHalf, 124}});
        h.play(tempo);
        const int64_t join = tempo.beatsToFrame(32.0);
        const auto left = h.render(static_cast<uint32_t>(join) + 48000, block);
        CHECK(h.renderer().starvation() == 0);
        for (int64_t at = join - 4800; at < join + 4800; at += 480) {
            CHECK(loudest(left, static_cast<size_t>(at), static_cast<size_t>(at + 480)) > 0.35f);
        }
    }
}

TEST_CASE("a tempo change keeps the playhead on its beat, playing and stopped", "[transport][tempo]") {
    Harness h;
    h.renderer().setTempo(tempoOf(120.0));
    tembra::ClipSource* source = h.addSource(kLongSource, constant(0.3f));
    h.arrange({{0, source, 0.0, 0, kLongSource, 120}});
    h.play(tempoOf(120.0));
    h.render(96000, 1024);  // beat 4
    h.renderer().setTempo(tempoOf(160.0));
    h.render(1024, 1024);
    const tembra::TransportRecord record = h.renderer().record();
    CHECK(std::abs(record.frame - tempoOf(160.0).beatsToFrame(4.0)) <= 1);
    h.renderer().pause();
    h.render(2048, 1024);
    const double beats = tempoOf(160.0).frameToBeats(h.renderer().record().frame);
    h.renderer().setTempo(tempoOf(90.0));
    h.render(1024, 1024);
    CHECK(std::abs(tempoOf(90.0).frameToBeats(h.renderer().record().frame) - beats) < 1e-3);
}

TEST_CASE("a tempo change while playing brings the clips back at the new speed within 100 ms", "[transport][tempo]") {
    Harness h;
    tembra::ClipSource* source = h.addSource(kLongSource, [](int64_t frame, uint32_t) {
        return 0.5f * static_cast<float>(std::sin(2.0 * 3.14159265358979 * 440.0 * static_cast<double>(frame) / kRate));
    });
    h.arrange({{0, source, 0.0, 0, kLongSource, 124}});
    h.play();
    h.render(48000, 256);
    h.renderer().setTempo(tempoOf(160.0));
    const auto left = h.render(48000, 256);
    CHECK(loudest(left, 4800, 9600) > 0.35f);
    const uint32_t after = h.renderer().starvation();
    h.render(96000, 256);
    CHECK(h.renderer().starvation() == after);
}
