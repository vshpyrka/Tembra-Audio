// Automation behind the C ABI (feature 015; contracts/engine-c-abi-v13.md "Constants and functions added", "Structs
// added"): revision 13, the three structs' sizes, the health struct at 80 bytes with automation's two counters at its
// end and the 72 bytes before them where they were, the state errors of set and replace, every argument error of the
// contract's table with the curve that stood before left standing, what set and replace remove, and the state record.
#include <catch2/catch_test_macros.hpp>

#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <limits>
#include <vector>

#include "automation_harness.h"
#include "tembra_engine.h"

using namespace tembra::autofx;

namespace {

bool allZero(const tembra_automation_state& state) {
    const tembra_automation_state zero{};
    return std::memcmp(&state, &zero, sizeof(state)) == 0;
}

/** Two points of a master volume, a beat apart. */
std::vector<tembra_automation_point> twoPoints() { return {linearPoint(0.0, 0.25f), linearPoint(1.0, 0.75f)}; }

}  // namespace

TEST_CASE("the header stands at revision 13 with automation's constants and structs", "[automation][abi]") {
    static_assert(TEMBRA_ENGINE_ABI_VERSION == 13u, "revision 13: automation");
    static_assert(TEMBRA_AUTOMATION_MAX_CURVES == 6400u, "64 x 98 + 97 = 6 369 is the most a project holds");
    static_assert(TEMBRA_AUTOMATION_MAX_POINTS == 4000u, "points in one curve");
    static_assert(TEMBRA_AUTOMATION_VOLUME == 0u && TEMBRA_AUTOMATION_PAN == 1u && TEMBRA_AUTOMATION_EFFECT == 2u, "the three kinds");
    static_assert(TEMBRA_LAW_LINEAR == 0u && TEMBRA_LAW_LOGARITHMIC == 1u && TEMBRA_LAW_RATIO_CUBIC == 2u && TEMBRA_LAW_FADER == 3u, "the four laws");

    static_assert(sizeof(tembra_automation_curve) == 32, "eight words");
    static_assert(offsetof(tembra_automation_curve, target) == 0, "target");
    static_assert(offsetof(tembra_automation_curve, kind) == 4, "kind");
    static_assert(offsetof(tembra_automation_curve, effect) == 8, "effect");
    static_assert(offsetof(tembra_automation_curve, param) == 12, "param");
    static_assert(offsetof(tembra_automation_curve, law) == 16, "law");
    static_assert(offsetof(tembra_automation_curve, low) == 20, "low");
    static_assert(offsetof(tembra_automation_curve, high) == 24, "high");
    static_assert(offsetof(tembra_automation_curve, point_count) == 28, "point_count");

    static_assert(sizeof(tembra_automation_point) == 24, "a double and four floats");
    static_assert(offsetof(tembra_automation_point, beats) == 0, "beats");
    static_assert(offsetof(tembra_automation_point, value) == 8, "value");
    static_assert(offsetof(tembra_automation_point, travel) == 12, "travel");
    static_assert(offsetof(tembra_automation_point, bend_x) == 16, "bend_x");
    static_assert(offsetof(tembra_automation_point, bend_y) == 20, "bend_y");

    static_assert(sizeof(tembra_automation_state) == 16, "four words");
    static_assert(offsetof(tembra_automation_state, published) == 0, "published");
    static_assert(offsetof(tembra_automation_state, applied) == 4, "applied");
    static_assert(offsetof(tembra_automation_state, curves) == 8, "curves");
    static_assert(offsetof(tembra_automation_state, reserved) == 12, "reserved");

    REQUIRE(tembra_engine_abi_version() == 13u);
}

TEST_CASE("tembra_audio_health is 80 bytes: the first 72 as they were, then automation's two counters", "[automation][abi][health]") {
    static_assert(sizeof(tembra_audio_health) == 80, "revision 13: two words after revision 12's 72 bytes");
    static_assert(offsetof(tembra_audio_health, callbacks) == 0, "callbacks");
    static_assert(offsetof(tembra_audio_health, last_us) == 8, "last_us");
    static_assert(offsetof(tembra_audio_health, max_us) == 12, "max_us");
    static_assert(offsetof(tembra_audio_health, over_budget) == 16, "over_budget");
    static_assert(offsetof(tembra_audio_health, xruns) == 20, "xruns");
    static_assert(offsetof(tembra_audio_health, realtime) == 24, "realtime");
    static_assert(offsetof(tembra_audio_health, avg_us) == 28, "avg_us");
    static_assert(offsetof(tembra_audio_health, starvation) == 32, "starvation");
    static_assert(offsetof(tembra_audio_health, clips_active) == 36, "clips_active");
    static_assert(offsetof(tembra_audio_health, input_overruns) == 40, "input_overruns");
    static_assert(offsetof(tembra_audio_health, record_backlog) == 44, "record_backlog");
    static_assert(offsetof(tembra_audio_health, input_xruns) == 48, "input_xruns");
    static_assert(offsetof(tembra_audio_health, master_clips) == 52, "master_clips");
    static_assert(offsetof(tembra_audio_health, broken_output) == 56, "broken_output");
    static_assert(offsetof(tembra_audio_health, late_hits) == 60, "late_hits");
    static_assert(offsetof(tembra_audio_health, inexact_passages) == 64, "inexact_passages");
    static_assert(offsetof(tembra_audio_health, drum_voices_max) == 68, "drum_voices_max");
    static_assert(offsetof(tembra_audio_health, automation_late) == 72, "automation_late is revision 13's first field");
    static_assert(offsetof(tembra_audio_health, automation_curves_max) == 76, "automation_curves_max closes the struct");

    AutomationSession session(2);
    tembra_audio_health health = session.health();
    CHECK(health.automation_late == 0);
    CHECK(health.automation_curves_max == 0);
    // Three curves in one table, then one: the counter keeps the most the callback applied.
    const std::vector<tembra_automation_curve> curves{volume(0, 1), pan(0, 1), masterVolume(1)};
    const std::vector<tembra_automation_point> points{point(0.0, 1.0f, 0.7f), linearPoint(0.0, 0.5f, -1.0f, 1.0f), linearPoint(0.0, 0.5f)};
    REQUIRE(tembra_automation_replace(curves.data(), 3, points.data(), 0) == TEMBRA_OK);
    session.pull(256);
    CHECK(session.health().automation_curves_max == 3);
    REQUIRE(tembra_automation_replace(curves.data(), 1, points.data(), 0) == TEMBRA_OK);
    session.pull(256);
    health = session.health();
    CHECK(health.automation_curves_max == 3);
    CHECK(health.automation_late == 0);
    // The counters are the open transport's: the next one starts at zero.
    tembra_transport_close();
    session.open(2);
    session.pull(256);
    health = session.health();
    CHECK(health.automation_curves_max == 0);
    CHECK(health.automation_late == 0);
}

TEST_CASE("a late sudden change is counted in the health record, and the next transport starts at zero", "[automation][abi][late]") {
    // Rule 13 from end to end: the master's follower is held back through the tests' seam for 96 samples in which its
    // volume has a sudden change (at frame 24 010 of a transport at 120 BPM), the renderer counts it, and
    // tembra_engine_audio_health reads it.
    AutomationSession session(2);
    const double place = 24010.0 / 24000.0;
    const tembra_automation_curve master = masterVolume(3);
    const std::vector<tembra_automation_point> points{linearPoint(0.0, 1.0f), linearPoint(place, 1.0f), linearPoint(place, 0.5f)};
    REQUIRE(tembra_automation_set(&master, points.data()) == TEMBRA_OK);
    REQUIRE(tembra_transport_play() == TEMBRA_OK);
    session.pull(24000, 250);
    CHECK(session.health().automation_late == 0);
    tembra::TransportRenderer* renderer = tembra::EngineCore::instance().transportRendererForTest();
    REQUIRE(renderer != nullptr);
    renderer->holdFollowerBackForTest(TEMBRA_MIXER_MASTER_INDEX, 96);
    session.pull(1000, 250);
    CHECK(session.health().automation_late == 1);
    session.pull(24000, 250);
    CHECK(session.health().automation_late == 1);  // counted once, and kept while the transport is open
    // Without the seam the same change is written on its sample.
    tembra_transport_close();
    session.open(2);
    REQUIRE(tembra_automation_set(&master, points.data()) == TEMBRA_OK);
    REQUIRE(tembra_transport_play() == TEMBRA_OK);
    session.pull(26000, 250);
    CHECK(session.health().automation_late == 0);
}

TEST_CASE("set and replace need an open transport, and the read gives zeros without one", "[automation][abi]") {
    const std::vector<tembra_automation_point> points = twoPoints();
    const tembra_automation_curve master = masterVolume(2);
    AutomationSession session(2, false);
    REQUIRE(tembra_audio_state() == TEMBRA_AUDIO_IDLE);
    CHECK(tembra_automation_set(&master, points.data()) == TEMBRA_ERR_STATE);
    CHECK(tembra_automation_replace(&master, 1, points.data(), 0) == TEMBRA_ERR_STATE);
    CHECK(tembra_automation_replace(nullptr, 0, nullptr, 1) == TEMBRA_ERR_STATE);
    tembra_automation_state state;
    std::memset(&state, 0xff, sizeof(state));
    tembra_automation_read(&state);
    CHECK(allZero(state));
    tembra_automation_read(nullptr);  // nothing to write to: nothing happens
    // The tone's state is not the transport's.
    REQUIRE(tembra_tone_start(440.0, 0) == TEMBRA_OK);
    CHECK(tembra_automation_set(&master, points.data()) == TEMBRA_ERR_STATE);
    CHECK(tembra_automation_replace(&master, 1, points.data(), 0) == TEMBRA_ERR_STATE);
    tembra_tone_stop();
    session.open(2);
    CHECK(tembra_automation_set(&master, points.data()) == TEMBRA_OK);
    // Closed again: refused, and the state reads zeros.
    tembra_transport_close();
    CHECK(tembra_automation_set(&master, points.data()) == TEMBRA_ERR_STATE);
    CHECK(allZero(session.state()));
}

TEST_CASE("every argument the contract refuses is refused, and the curve that stood stays", "[automation][abi]") {
    AutomationSession session(2);
    const std::vector<tembra_automation_point> good = twoPoints();
    const tembra_automation_curve master = masterVolume(2);
    REQUIRE(tembra_automation_set(&master, good.data()) == TEMBRA_OK);
    session.pull(256);
    const tembra_automation_state before = session.state();
    REQUIRE(before.published == 1);
    REQUIRE(before.applied == 1);
    REQUIRE(before.curves == 1);

    const float nan = std::numeric_limits<float>::quiet_NaN();
    const float inf = std::numeric_limits<float>::infinity();
    const auto refused = [&](tembra_automation_curve c, const std::vector<tembra_automation_point>& points) {
        c.point_count = static_cast<uint32_t>(points.size());
        const bool set = tembra_automation_set(&c, points.data()) == TEMBRA_ERR_ARGUMENT;
        const bool replace = tembra_automation_replace(&c, 1, points.data(), 0) == TEMBRA_ERR_ARGUMENT;
        return set && replace;
    };

    SECTION("a null pointer") {
        CHECK(tembra_automation_set(nullptr, good.data()) == TEMBRA_ERR_ARGUMENT);
        CHECK(tembra_automation_set(&master, nullptr) == TEMBRA_ERR_ARGUMENT);
        CHECK(tembra_automation_replace(nullptr, 1, good.data(), 0) == TEMBRA_ERR_ARGUMENT);
        CHECK(tembra_automation_replace(&master, 1, nullptr, 0) == TEMBRA_ERR_ARGUMENT);
    }
    SECTION("a target above the master") { CHECK(refused(curve(65, TEMBRA_AUTOMATION_VOLUME, 2), good)); }
    SECTION("an unknown kind") { CHECK(refused(curve(0, 3, 2), good)); }
    SECTION("an unknown law") { CHECK(refused(curve(0, TEMBRA_AUTOMATION_VOLUME, 2, 0, 0, 4), good)); }
    SECTION("a pan on the master") { CHECK(refused(curve(TEMBRA_MIXER_MASTER_INDEX, TEMBRA_AUTOMATION_PAN, 2, 0, 0, TEMBRA_LAW_LINEAR, -1.0f, 1.0f), good)); }
    SECTION("an effect's parameter index of 24") {
        CHECK(refused(curve(0, TEMBRA_AUTOMATION_EFFECT, 2, 1025, TEMBRA_EFFECT_MAX_PARAMS), good));
        CHECK_FALSE(refused(curve(0, TEMBRA_AUTOMATION_EFFECT, 2, 1025, TEMBRA_EFFECT_MAX_PARAMS - 1), good));
    }
    SECTION("more than 4 000 points") {
        std::vector<tembra_automation_point> many;
        for (uint32_t i = 0; i <= TEMBRA_AUTOMATION_MAX_POINTS; ++i) many.push_back(linearPoint(static_cast<double>(i) * 0.25, 0.5f));
        CHECK(refused(masterVolume(0), many));
        many.pop_back();
        tembra_automation_curve full = masterVolume(TEMBRA_AUTOMATION_MAX_POINTS);
        CHECK(tembra_automation_set(&full, many.data()) == TEMBRA_OK);  // 4 000 is a curve
    }
    SECTION("places that go back") { CHECK(refused(masterVolume(0), {linearPoint(2.0, 0.5f), linearPoint(1.0, 0.25f)})); }
    SECTION("a place that is not a number") { CHECK(refused(masterVolume(0), {linearPoint(std::numeric_limits<double>::quiet_NaN(), 0.5f)})); }
    SECTION("more than two points at one place") {
        CHECK(refused(masterVolume(0), {linearPoint(1.0, 0.5f), linearPoint(1.0, 0.25f), linearPoint(1.0, 0.75f)}));
        tembra_automation_curve sudden = masterVolume(2);
        const std::vector<tembra_automation_point> two{linearPoint(1.0, 0.5f), linearPoint(1.0, 0.25f)};
        CHECK(tembra_automation_set(&sudden, two.data()) == TEMBRA_OK);  // two at one place are a sudden change
    }
    SECTION("a value that is not finite") {
        CHECK(refused(masterVolume(0), {point(0.0, nan, 0.5f)}));
        CHECK(refused(masterVolume(0), {point(0.0, inf, 0.5f)}));
    }
    SECTION("a travel that is not finite, or outside 0 to 1") {
        CHECK(refused(masterVolume(0), {point(0.0, 0.5f, nan)}));
        CHECK(refused(masterVolume(0), {point(0.0, 0.5f, inf)}));
        CHECK(refused(masterVolume(0), {point(0.0, 0.5f, -0.01f)}));
        CHECK(refused(masterVolume(0), {point(0.0, 0.5f, 1.01f)}));
    }
    SECTION("a bend outside 0 to 1") {
        CHECK(refused(masterVolume(0), {point(0.0, 0.5f, 0.5f, -0.01f, 0.5f)}));
        CHECK(refused(masterVolume(0), {point(0.0, 0.5f, 0.5f, 0.5f, 1.01f)}));
        CHECK(refused(masterVolume(0), {point(0.0, 0.5f, 0.5f, nan, 0.5f)}));
        CHECK(refused(masterVolume(0), {point(0.0, 0.5f, 0.5f, 0.5f, nan)}));
    }
    SECTION("a logarithmic range that does not start above zero") {
        CHECK(refused(curve(0, TEMBRA_AUTOMATION_EFFECT, 2, 1025, 2, TEMBRA_LAW_LOGARITHMIC, 0.0f, 20000.0f), good));
        CHECK(refused(curve(0, TEMBRA_AUTOMATION_EFFECT, 2, 1025, 2, TEMBRA_LAW_LOGARITHMIC, -20.0f, 20000.0f), good));
        CHECK_FALSE(refused(curve(0, TEMBRA_AUTOMATION_EFFECT, 2, 1025, 2, TEMBRA_LAW_LOGARITHMIC, 20.0f, 20000.0f), good));
    }

    // Whatever was refused, the callback's table is the one it had: the master's curve, and nothing new was published
    // for a refusal (a section that also sent a valid curve published that one).
    session.pull(256);
    const tembra_automation_state after = session.state();
    CHECK(after.applied == after.published);
    CHECK(after.curves >= 1);
    CHECK(after.curves <= 2);
}

TEST_CASE("a full table refuses one curve more and keeps what it holds", "[automation][abi]") {
    AutomationSession session(2);
    // 6 400 settings: for each of 64 tracks a hundred settings of effects that need not exist.
    std::vector<tembra_automation_curve> curves;
    std::vector<tembra_automation_point> points;
    for (uint32_t track = 0; track < 64; ++track) {
        for (uint32_t n = 0; n < 100; ++n) {
            curves.push_back(curve(track, TEMBRA_AUTOMATION_EFFECT, 1, 1025 + n / 24, n % 24));
            points.push_back(linearPoint(0.0, 0.5f));
        }
    }
    REQUIRE(curves.size() == TEMBRA_AUTOMATION_MAX_CURVES);
    REQUIRE(tembra_automation_replace(curves.data(), TEMBRA_AUTOMATION_MAX_CURVES, points.data(), 0) == TEMBRA_OK);
    session.pull(256);
    CHECK(session.state().curves == TEMBRA_AUTOMATION_MAX_CURVES);
    CHECK(session.health().automation_curves_max == TEMBRA_AUTOMATION_MAX_CURVES);

    // One more setting does not fit; a setting the table holds is replaced as ever, and removing one makes room.
    const tembra_automation_point one = linearPoint(0.0, 0.5f);
    const tembra_automation_curve extra = masterVolume(1);
    CHECK(tembra_automation_set(&extra, &one) == TEMBRA_ERR_ARGUMENT);
    CHECK(tembra_automation_set(&curves[17], &one) == TEMBRA_OK);
    curves.push_back(extra);
    points.push_back(one);
    CHECK(tembra_automation_replace(curves.data(), TEMBRA_AUTOMATION_MAX_CURVES + 1, points.data(), 0) == TEMBRA_ERR_ARGUMENT);
    session.pull(256);
    CHECK(session.state().curves == TEMBRA_AUTOMATION_MAX_CURVES);
    tembra_automation_curve gone = curves[17];
    gone.point_count = 0;
    CHECK(tembra_automation_set(&gone, nullptr) == TEMBRA_OK);
    CHECK(tembra_automation_set(&extra, &one) == TEMBRA_OK);
    session.pull(256);
    CHECK(session.state().curves == TEMBRA_AUTOMATION_MAX_CURVES);
}

TEST_CASE("set with no points removes one curve, replace with no curves removes all, and the read follows", "[automation][abi]") {
    AutomationSession session(2);
    CHECK(allZero(session.state()));
    const std::vector<tembra_automation_point> points = twoPoints();
    const tembra_automation_curve master = masterVolume(2);
    const tembra_automation_curve track = curve(1, TEMBRA_AUTOMATION_PAN, 2, 0, 0, TEMBRA_LAW_LINEAR, -1.0f, 1.0f);
    REQUIRE(tembra_automation_set(&master, points.data()) == TEMBRA_OK);
    tembra_automation_state state = session.state();
    CHECK(state.published == 1);
    CHECK(state.applied == 0);  // published, not yet taken
    CHECK(state.curves == 0);
    session.pull(256);
    state = session.state();
    CHECK(state.applied == 1);
    CHECK(state.curves == 1);
    REQUIRE(tembra_automation_set(&track, points.data()) == TEMBRA_OK);
    REQUIRE(tembra_automation_set(&master, points.data()) == TEMBRA_OK);  // the same setting again: replaced, not added
    session.pull(256);
    state = session.state();
    CHECK(state.published == 3);
    CHECK(state.applied == 3);  // two between two blocks: the newest
    CHECK(state.curves == 2);

    // No points: that curve goes, the other stays. Removing what is not there is no error.
    tembra_automation_curve gone = master;
    gone.point_count = 0;
    REQUIRE(tembra_automation_set(&gone, nullptr) == TEMBRA_OK);
    session.pull(256);
    CHECK(session.state().curves == 1);
    CHECK(tembra_automation_set(&gone, nullptr) == TEMBRA_OK);

    // Replace puts its curves in the place of all there were; with none, nothing is left.
    REQUIRE(tembra_automation_replace(&master, 1, points.data(), 0) == TEMBRA_OK);
    session.pull(256);
    CHECK(session.state().curves == 1);
    REQUIRE(tembra_automation_replace(nullptr, 0, nullptr, 0) == TEMBRA_OK);
    session.pull(256);
    state = session.state();
    CHECK(state.curves == 0);
    CHECK(state.applied == state.published);
    CHECK(state.reserved == 0);

    // Closed: zeros; the next transport starts from zero and without curves.
    tembra_transport_close();
    CHECK(allZero(session.state()));
    session.open(2);
    session.pull(256);
    CHECK(allZero(session.state()));
}
