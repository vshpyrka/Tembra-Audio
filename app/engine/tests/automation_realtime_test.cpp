// What automation costs the callback (feature 015; contracts/engine-c-abi-v13.md, renderer rules 6, 14 and 15;
// FR-052): nothing is allocated or freed on the render path with a full table of 6 400 entries, across the take of a
// table and a jump of the place (alloc_hook.h), and a flat curve costs what the plain setting costs: no stepped
// strip, no feed at the effects' ticks, and the same samples bit for bit.
#include <catch2/catch_test_macros.hpp>

#include <cmath>
#include <cstdint>
#include <cstring>
#include <memory>
#include <vector>

#include "alloc_hook.h"
#include "automation/automation_curve.h"
#include "automation/automation_table.h"
#include "automation_harness.h"
#include "effects/effect_kinds.h"
#include "effects/effect_pool.h"
#include "renderer_harness.h"
#include "tembra_engine.h"

using namespace tembra::autofx;
using namespace tembra::harness;
using tembra::fx::EffectPool;
using tembra::testfx::AllocationCount;
using tembra::testfx::NoAllocation;

namespace {

/** The defaults of [kind] with [changes] laid over. */
std::vector<float> settingsOf(uint32_t kind, std::initializer_list<std::pair<uint32_t, float>> changes = {}) {
    std::vector<float> values(tembra::fx::paramCount(kind));
    for (uint32_t i = 0; i < values.size(); ++i) values[i] = tembra::fx::paramRange(kind, i).fallback;
    for (const auto& change : changes) values[change.first] = change.second;
    return values;
}

/** Every curve of a table, as tembra_automation_replace takes them: the headers, and their points one after another. */
struct Curves {
    std::vector<tembra_automation_curve> headers;
    std::vector<tembra_automation_point> points;

    void add(tembra_automation_curve header, const std::vector<tembra_automation_point>& own) {
        header.point_count = static_cast<uint32_t>(own.size());
        headers.push_back(header);
        points.insert(points.end(), own.begin(), own.end());
    }
};

}  // namespace

TEST_CASE("the callback allocates nothing with a full table, across a table's take and a jump", "[automation][realtime][alloc]") {
    AutomationRig rig;
    const uint32_t tracks = 4;
    std::vector<ClipSpec> clips;
    for (uint32_t t = 0; t < tracks; ++t) clips.push_back({t, rig.h.addSource(kLongSource, constant(0.1f)), 0.0, 0, kLongSource});
    rig.h.arrange(clips, tracks);

    // Eight equalisers on each of the four tracks, every one of their 24 settings under a curve: the three a band
    // smooths move for the whole render, the choices and switches rest.
    std::vector<uint32_t> equalisers;
    for (uint32_t t = 0; t < tracks; ++t) {
        uint32_t rack[8] = {};
        for (uint32_t& handle : rack) {
            const std::vector<float> values = settingsOf(TEMBRA_EFFECT_EQ, {{tembra::fx::eq::kGainDb, 3.0f}});
            REQUIRE(rig.pool->create(TEMBRA_EFFECT_EQ, values.data(), static_cast<uint32_t>(values.size()), handle) == TEMBRA_OK);
            equalisers.push_back(handle);
        }
        REQUIRE(rig.pool->setRack(t, rack, 8) == TEMBRA_OK);
    }
    const auto build = [&](float shift) {
        Curves curves;
        // Volume and pan of all 64 tracks and the master's volume: 129 entries.
        for (uint32_t t = 0; t < TEMBRA_MAX_TRACKS; ++t) {
            curves.add(curve(t, TEMBRA_AUTOMATION_VOLUME, 0), {linearPoint(0.0, 0.2f + shift), linearPoint(0.5, 0.9f), linearPoint(0.5, 0.4f), linearPoint(600.0, 1.0f - shift)});
            curves.add(pan(t, 0), {linearPoint(0.0, -0.5f, -1.0f, 1.0f), linearPoint(600.0, 0.5f + shift, -1.0f, 1.0f)});
        }
        curves.add(masterVolume(0), {linearPoint(0.0, 1.0f), linearPoint(600.0, 0.5f + shift)});
        // The equalisers' settings: 32 x 24 = 768 entries that are followed.
        for (size_t e = 0; e < equalisers.size(); ++e) {
            for (uint32_t param = 0; param < tembra::fx::eq::kCount; ++param) {
                const tembra::fx::ParamRange range = tembra::fx::paramRange(TEMBRA_EFFECT_EQ, param);
                const uint32_t setting = param % tembra::fx::eq::kPerBand;
                const bool smoothed = setting == tembra::fx::eq::kFrequencyHz || setting == tembra::fx::eq::kGainDb || setting == tembra::fx::eq::kWidth;
                const float from = smoothed ? range.min + (range.max - range.min) * (0.25f + shift) : range.fallback;
                const float to = smoothed ? range.min + (range.max - range.min) * 0.75f : range.fallback;
                curves.add(curve(static_cast<uint32_t>(e / 8), TEMBRA_AUTOMATION_EFFECT, 0, equalisers[e], param, TEMBRA_LAW_LINEAR, range.min, range.max),
                           {linearPoint(0.0, from, range.min, range.max), linearPoint(600.0, to, range.min, range.max)});
            }
        }
        // The rest, up to the 6 400 a table holds, names effects that do not exist: entries the callback passes over.
        for (uint32_t fake = 0; curves.headers.size() < TEMBRA_AUTOMATION_MAX_CURVES; ++fake) {
            const uint32_t handle = ((2 * (fake + 1000) + 1) << 10) | (fake % EffectPool::kSlots);
            for (uint32_t param = 0; param < 24 && curves.headers.size() < TEMBRA_AUTOMATION_MAX_CURVES; ++param) {
                curves.add(curve(fake % 65, TEMBRA_AUTOMATION_EFFECT, 0, handle, param), {linearPoint(0.0, 0.1f), linearPoint(8.0, 0.9f)});
            }
        }
        return curves;
    };
    const Curves first = build(0.0f);
    const Curves second = build(0.1f);
    REQUIRE(first.headers.size() == TEMBRA_AUTOMATION_MAX_CURVES);
    REQUIRE(rig.host.replace(first.headers.data(), static_cast<uint32_t>(first.headers.size()), first.points.data(), false) == TEMBRA_OK);
    rig.play();

    std::vector<float> stereo(256 * 2);
    bool sounded = false;
    const AllocationCount before = AllocationCount::now();
    for (uint32_t block = 0; block < 600; ++block) {
        // The host's work between two callbacks: another full table (every curve another object), a seek.
        if (block == 200 || block == 400) {
            const Curves& next = block == 200 ? second : first;
            REQUIRE(rig.host.replace(next.headers.data(), static_cast<uint32_t>(next.headers.size()), next.points.data(), false) == TEMBRA_OK);
        }
        if (block == 300 || block == 500) rig.h.seek(block == 300 ? 100 * 24000 : 3000);
        {
            const NoAllocation armed;  // no assertion macro in here: Catch2 allocates
            rig.renderer().render(stereo.data(), 256);
        }
        for (const float sample : stereo) sounded = sounded || sample != 0.0f;
        rig.h.streamer().serviceOnce();
        rig.host.sweep();
    }
    CHECK(AllocationCount::now() == before);
    CHECK(sounded);
    CHECK(rig.renderer().automationCurvesMax() == TEMBRA_AUTOMATION_MAX_CURVES);
    CHECK(rig.state().curves == TEMBRA_AUTOMATION_MAX_CURVES);
    CHECK(rig.state().applied == rig.state().published);
    CHECK(rig.renderer().automationLate() == 0);
    // The curves were followed: the strips ran in steps and the equalisers' feeds were asked.
    CHECK(rig.renderer().followerForTest(0).steps() > 1000);
    CHECK(rig.pool->slot(EffectPool::slotOf(equalisers[0])).feed.moving());
    CHECK(rig.host.retiredCurves() == 0);  // and every curve of the two replaced tables was freed by the host's sweeps
}

TEST_CASE("a flat curve costs no stepped strip and no feed, and sounds as the plain setting does bit for bit", "[automation][realtime][flat]") {
    // FR-052. One render with flat curves on a fader, a pan, the master and a compressor's threshold; one with those
    // values as the plain settings and no curve at all.
    const auto run = [](bool curves, uint32_t& steps, uint32_t& given, bool& fed) {
        AutomationRig rig;
        tembra::ClipSource* tone = rig.h.addSource(kLongSource, offsetRamp(0.05f));
        tembra::ClipSource* keys = rig.h.addSource(kLongSource, constant(0.2f));
        rig.h.arrange({{0, tone, 0.0, 0, kLongSource}, {1, keys, 0.3, 0, kLongSource}}, 2);
        const tembra::fx::ParamRange range = tembra::fx::paramRange(TEMBRA_EFFECT_COMPRESSOR, tembra::fx::compressor::kThresholdDb);
        const float threshold = -30.0f;
        const std::vector<float> values = curves ? settingsOf(TEMBRA_EFFECT_COMPRESSOR) : settingsOf(TEMBRA_EFFECT_COMPRESSOR, {{tembra::fx::compressor::kThresholdDb, threshold}});
        uint32_t handle = 0;
        REQUIRE(rig.pool->create(TEMBRA_EFFECT_COMPRESSOR, values.data(), static_cast<uint32_t>(values.size()), handle) == TEMBRA_OK);
        REQUIRE(rig.pool->setRack(0, &handle, 1) == TEMBRA_OK);
        if (curves) {
            rig.set(curve(0, TEMBRA_AUTOMATION_VOLUME, 0), {linearPoint(1.0, 0.6f), linearPoint(2.0, 0.6f)});
            rig.set(pan(1, 0), {linearPoint(0.5, 0.25f, -1.0f, 1.0f)});
            rig.set(masterVolume(0), {linearPoint(0.0, 0.75f), linearPoint(1.5, 0.75f), linearPoint(3.0, 0.75f)});
            rig.set(curve(0, TEMBRA_AUTOMATION_EFFECT, 0, handle, tembra::fx::compressor::kThresholdDb, TEMBRA_LAW_LINEAR, range.min, range.max),
                    {linearPoint(0.0, threshold, range.min, range.max), linearPoint(2.0, threshold, range.min, range.max)});
            REQUIRE(rig.renderer().mixParams().setTrack(1, 0.8f, -0.9f, true));  // the pan behind the curve is another
        } else {
            REQUIRE(rig.renderer().mixParams().setTrack(0, 0.6f, 0.0f, true));
            REQUIRE(rig.renderer().mixParams().setTrack(1, 0.8f, 0.25f, true));
            rig.renderer().setMaster(0.75f);
        }
        if (curves) REQUIRE(rig.renderer().mixParams().setTrack(1, 0.8f, -0.9f, true));
        rig.play();
        std::vector<float> out = rig.renderStereo(4 * 24000, 256);
        steps = rig.renderer().followerForTest(0).steps() + rig.renderer().followerForTest(1).steps() + rig.renderer().followerForTest(TEMBRA_MIXER_MASTER_INDEX).steps();
        given = rig.renderer().followerForTest(0).given() + rig.renderer().followerForTest(1).given() + rig.renderer().followerForTest(TEMBRA_MIXER_MASTER_INDEX).given();
        fed = rig.pool->slot(EffectPool::slotOf(handle)).feed.moving();
        CHECK(rig.renderer().starvation() == 0);
        return out;
    };
    uint32_t steps = 0;
    uint32_t given = 0;
    bool fed = false;
    const std::vector<float> followed = run(true, steps, given, fed);
    CHECK(steps == 0);     // no strip was rendered in steps
    CHECK(given <= 3);     // each follower gave its strip the resting values once, when it first sounded
    CHECK_FALSE(fed);      // no setting was asked for at a control tick
    uint32_t plainSteps = 0;
    uint32_t plainGiven = 0;
    const std::vector<float> plain = run(false, plainSteps, plainGiven, fed);
    CHECK(plainSteps == 0);
    CHECK(plainGiven == 0);
    REQUIRE(followed.size() == plain.size());
    // The master's plain gain, set before the first block, is reached over the first 10 ms the bus runs (012's ramp,
    // from 1); under a curve the master starts on its value (rule 11). From there on not a bit differs, and before it
    // the two differ by that ramp alone: the strips and the compressor are the same from the first sample.
    const size_t settled = 480 * 2;
    size_t first = plain.size();
    for (size_t i = settled; i < plain.size() && first == plain.size(); ++i) {
        if (followed[i] != plain[i]) first = i;
    }
    CAPTURE(first / 2);
    CHECK(first == plain.size());
    for (size_t i = 0; i < settled; ++i) {
        const float ramp = 1.0f - 0.25f * static_cast<float>(i / 2 + 1) / 480.0f;
        REQUIRE(std::fabs(plain[i] * 0.75f - followed[i] * ramp) < 1e-6f);
    }
    float loudest = 0.0f;
    for (const float sample : plain) loudest = std::max(loudest, std::fabs(sample));
    CHECK(loudest > 0.05f);
}
