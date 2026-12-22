// The automation table on its way to the callback (feature 015; contracts/engine-c-abi-v13.md, renderer rules 1, 2 and
// 15): it is taken in the block prologue, after the arrangement and the mix parameters; one sent with the next
// arrangement is applied with that arrangement and not before; taking one marks what changed and nothing else; a
// setting without an entry is its plain parameter, which keeps being stored behind a curve; an entry whose effect is
// gone is passed over; a curve that left the table is freed two rendered blocks later and never earlier; the table is
// empty when the transport opens and every curve is freed when it closes.
#include <catch2/catch_test_macros.hpp>

#include <cmath>
#include <cstdint>
#include <memory>
#include <vector>

#include "automation_harness.h"
#include "test_effects.h"

using namespace tembra::autofx;
using namespace tembra::harness;
using tembra::testfx::Probe;
using tembra::testfx::ProbedEffect;

namespace {

/** A fader at rest on the gain [gain]: one point, whose travel no one reads. */
std::vector<tembra_automation_point> restingAt(float gain) { return {point(0.0, gain, 0.5f)}; }

/** A fader ramp over the first four beats between two gains with the taper's travels 0.7 (0 dB) and 0.5 (-12 dB). */
std::vector<tembra_automation_point> fadeDown() { return {point(0.0, 1.0f, 0.7f), point(4.0, 0.251188643f, 0.5f)}; }
std::vector<tembra_automation_point> fadeUp() { return {point(0.0, 0.251188643f, 0.5f), point(4.0, 1.0f, 0.7f)}; }

bool all(const std::vector<float>& samples, float value, size_t from = 0) {
    for (size_t i = from; i < samples.size(); ++i) {
        if (samples[i] != value) return false;
    }
    return true;
}

}  // namespace

TEST_CASE("a table is taken by the block after its publish, after the arrangement and the mix parameters", "[automation][table]") {
    AutomationRig rig;
    tembra::ClipSource* tone = rig.h.addSource(kLongSource, constant(0.5f));
    rig.h.arrange({{0, tone, 0.0, 0, 480000}}, 2);
    rig.play();
    CHECK(all(rig.render(2560), 0.5f));
    // Published between two blocks: the very next block's first frame has the curve's value. The mix parameters are
    // taken before it, so the plain gain sent with it stays behind the curve; the strip had sounded, so the change
    // comes as a hand's would, over 10 ms.
    rig.set(volume(0, 1), restingAt(0.5f));
    REQUIRE(rig.renderer().mixParams().setTrack(0, 0.8f, 0.0f, true));
    CHECK(rig.state().published == 1);
    CHECK(rig.state().applied == 0);
    const std::vector<float> out = rig.render(2560);
    CHECK(rig.state().applied == 1);
    CHECK(rig.state().curves == 1);
    CHECK(out[0] < 0.5f);                  // on its way from the first frame
    CHECK(out[479] == 0.25f);              // and there after 480 frames: 0.5 times the curve's 0.5, never the plain 0.8
    CHECK(all(out, 0.25f, 480));
    for (size_t i = 1; i < 480; ++i) REQUIRE(out[i] < out[i - 1]);
    CHECK(rig.renderer().automationCurvesMax() == 1);
}

TEST_CASE("a table sent with the next arrangement is applied with that arrangement and not before", "[automation][table]") {
    AutomationRig rig;
    tembra::ClipSource* tone = rig.h.addSource(kLongSource, constant(0.5f));
    rig.h.arrange({{0, tone, 0.0, 0, 960000}}, 2);
    rig.set(volume(0, 1), restingAt(0.5f));
    rig.play();
    CHECK(all(rig.render(4800), 0.25f));  // the first sound of the strip has the curve's value: nothing to ramp from
    // The track moves to index 1, and its curve with it: the table first, paired with the arrangement that follows.
    tembra_automation_curve moved = volume(1, 1);
    const std::vector<tembra_automation_point> points = restingAt(0.5f);
    REQUIRE(rig.host.replace(&moved, 1, points.data(), true) == TEMBRA_OK);
    CHECK(all(rig.render(2560), 0.25f));  // not before: track 0 keeps its curve
    CHECK(rig.state().published == 2);
    CHECK(rig.state().applied == 1);
    rig.h.arrange({{1, tone, 0.0, 0, 960000}}, 2);
    const std::vector<float> out = rig.render(9600);
    CHECK(rig.state().applied == 2);
    // With it: the clip never sounds through a strip without its curve (0.5), whatever its source needs to follow.
    for (const float sample : out) REQUIRE(sample <= 0.25f);
    CHECK(out.back() == 0.25f);
    // A table that is not paired is the current arrangement's and is taken at once.
    rig.remove(volume(1, 1));
    (void)rig.render(256);
    CHECK(rig.state().applied == 3);
    CHECK(rig.state().curves == 0);
}

TEST_CASE("taking a table marks the settings whose curve is another object, and no other", "[automation][table]") {
    // Two tracks, hard left and hard right, so each side of the output is one strip. Both fade; then the right one's
    // curve is replaced by one with other values while it sounds.
    const uint32_t before = 4800;
    const uint32_t after = 9600;
    const auto run = [&](bool replaced, bool fromStart) {
        AutomationRig rig;
        tembra::ClipSource* left = rig.h.addSource(kLongSource, constant(0.25f));
        tembra::ClipSource* right = rig.h.addSource(kLongSource, constant(0.25f));
        rig.h.arrange({{0, left, 0.0, 0, 960000}, {1, right, 0.0, 0, 960000}}, 2);
        REQUIRE(rig.renderer().mixParams().setTrack(0, 1.0f, -1.0f, true));
        REQUIRE(rig.renderer().mixParams().setTrack(1, 1.0f, 1.0f, true));
        rig.set(volume(0, 2), fadeDown());
        rig.set(volume(1, 2), fromStart ? fadeUp() : fadeDown());
        rig.play();
        std::vector<float> out = rig.renderStereo(before);
        if (replaced) rig.set(volume(1, 2), fadeUp());
        const std::vector<float> rest = rig.renderStereo(after);
        out.insert(out.end(), rest.begin(), rest.end());
        if (replaced) CHECK(rig.renderer().automationCurvesMax() == 2);
        return out;
    };
    const std::vector<float> untouched = run(false, false);
    const std::vector<float> changed = run(true, false);
    const std::vector<float> other = run(false, true);
    REQUIRE(changed.size() == untouched.size());
    // The left strip's curve is the same object in both tables: not a bit of it moves.
    bool leftSame = true;
    for (size_t i = 0; i < changed.size(); i += 2) leftSame = leftSame && changed[i] == untouched[i];
    CHECK(leftSame);
    // The right strip's is another: what it writes goes on from where it was, without a step, and is the new curve's
    // own value once the correction has run its 10 ms.
    const size_t at = static_cast<size_t>(before) * 2 + 1;
    CHECK(changed[at - 2] == untouched[at - 2]);
    const float stepBefore = std::fabs(changed[at - 2] - changed[at - 4]);
    CHECK(stepBefore < 1e-4f);
    CHECK(std::fabs(changed[at] - changed[at - 2]) < 1e-3f);  // the correction's own slope: the two curves' distance over 480 frames
    CHECK(std::fabs(other[at] - untouched[at]) > 0.05f);  // the two curves are far apart there
    for (size_t i = 0; i < 480; ++i) REQUIRE(std::fabs(changed[at + 2 * i] - changed[at + 2 * i - 2]) < 1e-3f);
    bool rightArrived = true;
    for (size_t i = at + 2 * 512; i < changed.size(); i += 2) rightArrived = rightArrived && changed[i] == other[i];
    CHECK(rightArrived);
}

TEST_CASE("a setting without an entry is its plain parameter, which is stored while a curve stands before it", "[automation][table]") {
    AutomationRig rig;
    tembra::ClipSource* tone = rig.h.addSource(kLongSource, constant(0.5f));
    rig.h.arrange({{0, tone, 0.0, 0, 960000}}, 2);
    rig.set(volume(0, 1), restingAt(0.5f));
    rig.set(masterVolume(1), {linearPoint(0.0, 0.5f)});
    rig.play();
    CHECK(all(rig.render(2560), 0.125f));  // the strip's curve and the master's
    // A hand on both controls: stored, and not heard.
    REQUIRE(rig.renderer().mixParams().setTrack(0, 0.8f, 0.0f, true));
    rig.renderer().setMaster(0.25f);
    CHECK(all(rig.render(2560), 0.125f));
    // The strip's curve goes: its fader is the plain 0.8 within 10 ms; the master still follows its curve.
    rig.remove(volume(0, 1));
    std::vector<float> out = rig.render(2560);
    CHECK(out[0] > 0.125f);
    CHECK(all(out, 0.5f * 0.8f * 0.5f, 480));
    // The master's goes too: the plain 0.25.
    rig.remove(masterVolume(1));
    out = rig.render(2560);
    CHECK(out[0] < 0.5f * 0.8f * 0.5f);
    CHECK(all(out, 0.5f * 0.8f * 0.25f, 480));
    // And the pan, which never had a curve, was the plain parameter all along.
    REQUIRE(rig.renderer().mixParams().setPan(0, -1.0f));
    out = rig.renderStereo(2560);
    CHECK(out[2 * 2559 + 1] == 0.0f);
}

TEST_CASE("an entry whose effect handle is stale is passed over", "[automation][table][effects]") {
    AutomationRig rig;
    tembra::ClipSource* tone = rig.h.addSource(kLongSource, constant(0.5f));
    rig.h.arrange({{0, tone, 0.0, 0, 960000}}, 2);
    Probe first;
    Probe second;
    uint32_t handle = 0;
    const float plain[2] = {0.1f, 0.2f};
    REQUIRE(rig.pool->adoptForTest(std::make_unique<ProbedEffect>(&first), plain, 2, handle) == TEMBRA_OK);
    REQUIRE(rig.pool->setRack(0, &handle, 1) == TEMBRA_OK);
    rig.set(curve(0, TEMBRA_AUTOMATION_EFFECT, 1, handle, 1), {linearPoint(0.0, 0.9f)});
    rig.set(curve(0, TEMBRA_AUTOMATION_EFFECT, 1, 0, 0), {linearPoint(0.0, 0.7f)});          // no effect has the handle 0
    rig.set(curve(0, TEMBRA_AUTOMATION_EFFECT, 1, 0xfffffc00u | 700u, 0), {linearPoint(0.0, 0.7f)});  // nor a slot beyond the pool
    rig.play();
    (void)rig.render(2560);
    CHECK(rig.state().curves == 3);
    CHECK(first.values[0] == 0.1f);  // its plain value
    CHECK(first.values[1] == 0.9f);  // the curve's, laid over the plain 0.2
    // The effect goes and another takes its slot: the curve names the old handle and feeds nothing.
    REQUIRE(rig.pool->setRack(0, nullptr, 0) == TEMBRA_OK);
    (void)rig.render(2560);
    REQUIRE(rig.pool->destroy(handle) == TEMBRA_OK);
    (void)rig.render(2560);
    rig.pool->sweep();
    // The pool reuses the slot freed longest ago: effects are made and freed until the old one's slot comes round.
    uint32_t next = 0;
    for (uint32_t tries = 0; tries <= tembra::fx::EffectPool::kSlots && (next == 0 || tembra::fx::EffectPool::slotOf(next) != tembra::fx::EffectPool::slotOf(handle)); ++tries) {
        if (next != 0) REQUIRE(rig.pool->destroy(next) == TEMBRA_OK);
        (void)rig.render(1024);
        rig.pool->sweep();
        REQUIRE(rig.pool->adoptForTest(std::make_unique<ProbedEffect>(&second), plain, 2, next) == TEMBRA_OK);
        second.applies = 0;
    }
    REQUIRE(tembra::fx::EffectPool::slotOf(next) == tembra::fx::EffectPool::slotOf(handle));
    REQUIRE(next != handle);
    REQUIRE(rig.pool->setRack(0, &next, 1) == TEMBRA_OK);
    (void)rig.render(2560);
    CHECK(second.processCalls > 0);
    CHECK(second.values[0] == 0.1f);
    CHECK(second.values[1] == 0.2f);  // plain: the old effect's curve does not reach it
}

TEST_CASE("a curve that left the table is freed two rendered blocks later and never earlier", "[automation][table][retire]") {
    AutomationRig rig;
    rig.h.arrange({}, 2);
    rig.set(masterVolume(1), {linearPoint(0.0, 0.5f)});
    (void)rig.render(256);
    CHECK(rig.host.liveCurves() == 1);
    CHECK(rig.host.retiredCurves() == 0);
    SECTION("replaced: the old object waits for the callback to take the new table and for two blocks") {
        rig.set(masterVolume(1), {linearPoint(0.0, 0.25f)});
        rig.host.sweep();
        CHECK(rig.host.retiredCurves() == 1);  // no block has ended
        (void)rig.render(256, 256);
        rig.host.sweep();
        CHECK(rig.host.retiredCurves() == 1);  // one has
        (void)rig.render(256, 256);
        rig.host.sweep();
        CHECK(rig.host.retiredCurves() == 0);
        CHECK(rig.host.liveCurves() == 1);
    }
    SECTION("removed: the same, and the next host call frees it without being asked") {
        rig.remove(masterVolume(1));
        CHECK(rig.host.liveCurves() == 0);
        CHECK(rig.host.retiredCurves() == 1);
        (void)rig.render(512, 256);
        rig.set(volume(0, 1), restingAt(0.5f));
        CHECK(rig.host.retiredCurves() == 0);
    }
    SECTION("a table that waits for its arrangement keeps the curves it replaces alive until it is taken") {
        REQUIRE(rig.host.replace(nullptr, 0, nullptr, true) == TEMBRA_OK);
        (void)rig.render(2560, 256);  // ten blocks, and the callback still follows the old curve
        rig.host.sweep();
        CHECK(rig.state().applied == 1);
        CHECK(rig.host.retiredCurves() == 1);
        rig.h.arrange({}, 2);
        (void)rig.render(256, 256);
        CHECK(rig.state().applied == 2);
        rig.host.sweep();
        CHECK(rig.host.retiredCurves() == 0);
    }
    SECTION("many replacements between two blocks all wait") {
        for (uint32_t i = 0; i < 5; ++i) rig.set(masterVolume(1), {linearPoint(0.0, 0.1f * static_cast<float>(i))});
        CHECK(rig.host.retiredCurves() == 5);
        (void)rig.render(512, 256);
        rig.host.sweep();
        CHECK(rig.host.retiredCurves() == 0);
        CHECK(rig.host.liveCurves() == 1);
    }
}

TEST_CASE("the table is empty when the transport opens, and every curve is freed when it closes", "[automation][table][abi]") {
    AutomationSession session(2);
    tembra::automation::AutomationHost& host = tembra::EngineCore::instance().automationHostForTest();
    CHECK(host.isOpen());
    CHECK(host.liveCurves() == 0);
    const std::vector<tembra_automation_point> points{linearPoint(0.0, 0.25f), linearPoint(1.0, 0.75f)};
    const tembra_automation_curve master = masterVolume(2);
    const tembra_automation_curve track = pan(1, 2);
    REQUIRE(tembra_automation_set(&master, points.data()) == TEMBRA_OK);
    REQUIRE(tembra_automation_set(&track, points.data()) == TEMBRA_OK);
    REQUIRE(tembra_automation_set(&master, points.data()) == TEMBRA_OK);
    session.pull(256);
    CHECK(host.liveCurves() == 2);
    CHECK(host.retiredCurves() == 1);
    CHECK(session.state().curves == 2);
    tembra_transport_close();
    CHECK_FALSE(host.isOpen());
    CHECK(host.liveCurves() == 0);
    CHECK(host.retiredCurves() == 0);
    session.open(2);
    CHECK(host.liveCurves() == 0);
    session.pull(256);
    CHECK(session.state().published == 0);
    CHECK(session.state().applied == 0);
    CHECK(session.state().curves == 0);
    CHECK(session.health().automation_curves_max == 0);
}
