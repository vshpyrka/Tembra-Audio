// An effect that follows its curves (feature 015; contracts/engine-c-abi-v13.md, renderer rules 6, 10 and 11;
// contracts/automation-sound-and-timing.md §4): the feed a rack gives an effect before each process(). At rest the
// effect is given the resting values laid over its plain ones, as a setter gives them and only when they differ. A
// setting that moves is asked for at every control tick: the exact value at the end of the tick's period plus the
// correction, which the setting's smoother takes as its value. A delay's time and a reverb's pre-delay take the
// answer as the target of their glide, a compressor's attack and release as a setter's value. A setting without an
// entry steps as it always did, and a flat curve is the plain setting at that value, bit for bit.
#include <catch2/catch_test_macros.hpp>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <functional>
#include <initializer_list>
#include <memory>
#include <string>
#include <vector>

#include "automation/automation_curve.h"
#include "automation/curve_eval.h"
#include "automation/effect_feed.h"
#include "automation/span.h"
#include "automation_harness.h"
#include "effects/control_clock.h"
#include "effects/effect.h"
#include "effects/effect_kinds.h"
#include "effects/effect_pool.h"
#include "effects/effect_rack.h"
#include "effects/setting_smoother.h"
#include "real_effects.h"
#include "tembra_engine.h"
#include "test_effects.h"

using namespace tembra::automation;
using namespace tembra::autofx;
using tembra::fx::EffectPool;
using tembra::fx::kMaxParams;

namespace {

/** 32 frames are 1/32 of a beat. */
constexpr double kFpb = 1024.0;

AutomationCurve curveOf(uint32_t param, uint32_t law, float low, float high, const std::vector<tembra_automation_point>& points) {
    return AutomationCurve(curve(0, TEMBRA_AUTOMATION_EFFECT, static_cast<uint32_t>(points.size()), 0, param, law, low, high), points.data());
}

/** A curve on a plain scale from 0 to 1, where a point's value is its travel. */
AutomationCurve plainCurve(uint32_t param, const std::vector<tembra_automation_point>& points) {
    return curveOf(param, TEMBRA_LAW_LINEAR, 0.0f, 1.0f, points);
}

/** A straight scale from [low] to [high]: the point of [value]. */
tembra_automation_point at(double beats, float value, float low, float high) { return linearPoint(beats, value, low, high); }

/**
 * Three settings smoothed the way the five effects smooth theirs, written down at every control tick: setting 0 is a
 * gain with a smoother, setting 1 the target of a 60 ms glide, setting 2 a smoother of its own.
 */
class TickEffect final : public tembra::fx::Effect {
public:
    struct Tick {
        float gain;
        float glide;
        float glideTarget;
        float other;
    };
    struct Log {
        std::vector<Tick> ticks;
        std::vector<float> applied0;  // setting 0 of each apply()
        int resets = 0;
    };

    explicit TickEffect(Log* log) : log_(log) {}

    uint32_t kind() const override { return tembra::testfx::kTestKind; }
    void prepare(double rate) override {
        gain_.prepare(rate);
        glide_.prepare(rate, 0.060);
        other_.prepare(rate);
        reset();
    }
    void reset() override {
        clock_.restart();
        gain_.finish();
        glide_.finish();
        other_.finish();
        fresh_ = true;
        ++log_->resets;
    }
    void apply(const float* values) override {
        gain_.setTarget(values[0]);
        glide_.setTarget(values[1]);
        other_.setTarget(values[2]);
        if (fresh_) {
            gain_.finish();
            glide_.finish();
            other_.finish();
        }
        log_->applied0.push_back(values[0]);
    }
    void process(float* stereo, uint32_t frames) override {
        fresh_ = false;
        while (frames > 0) {
            if (clock_.atTick()) {
                stepSetting(0, gain_);
                float target = 0.0f;
                if (fedTarget(1, target)) glide_.setTarget(target);
                glide_.step();
                stepSetting(2, other_);
                log_->ticks.push_back(Tick{gain_.value(), glide_.value(), glide_.target(), other_.value()});
            }
            const uint32_t n = std::min(frames, clock_.untilTick());
            for (uint32_t i = 0; i < 2 * n; ++i) stereo[i] *= gain_.value();
            clock_.advance(n);
            rendered(n);
            stereo += 2 * static_cast<size_t>(n);
            frames -= n;
        }
    }
    double ringSeconds() const override { return 0.0; }

private:
    Log* log_;
    tembra::fx::ControlClock clock_;
    tembra::fx::SettingSmoother gain_;
    tembra::fx::SettingSmoother glide_;
    tembra::fx::SettingSmoother other_;
    bool fresh_ = true;
};

/** A pool, the rack of track 0 and one effect in it, driven block by block as the renderer drives them. */
struct FeedRig {
    std::unique_ptr<EffectPool> pool = std::make_unique<EffectPool>();
    tembra::fx::EffectRack rack;
    uint64_t applied = UINT64_MAX;
    uint64_t blocks = 0;
    uint64_t clock = 0;
    int64_t frame = 0;
    double framesPerBeat = kFpb;
    bool still = false;
    uint32_t handle = 0;
    std::function<float(uint64_t)> input = [](uint64_t) { return 0.5f; };  // by the frames put out so far
    std::vector<float> left;

    FeedRig() {
        pool->open(48000);
        rack.bind(pool.get(), 0, 48000);
    }
    ~FeedRig() {
        rack.clear();
        pool->close();
    }

    void add(std::unique_ptr<tembra::fx::Effect> effect, const std::vector<float>& params) {
        REQUIRE(pool->adoptForTest(std::move(effect), params.data(), static_cast<uint32_t>(params.size()), handle) == TEMBRA_OK);
        REQUIRE(pool->setRack(0, &handle, 1) == TEMBRA_OK);
    }

    void addReal(uint32_t kind, const std::vector<float>& params) {
        REQUIRE(pool->create(kind, params.data(), static_cast<uint32_t>(params.size()), handle) == TEMBRA_OK);
        REQUIRE(pool->setRack(0, &handle, 1) == TEMBRA_OK);
    }

    EffectFeed& feed() { return pool->slot(EffectPool::slotOf(handle)).feed; }
    tembra::fx::Effect& effect() { return *pool->slot(EffectPool::slotOf(handle)).effect; }

    /** What taking a table does for one entry of this effect. */
    void follow(uint32_t param, const AutomationCurve* entry) { feed().set(handle, param, entry); }

    void block(uint32_t frames) {
        const tembra::fx::RackTable& table = pool->beginBlock();
        if (table.version != applied) {
            rack.setOrder(table.racks[0]);
            applied = table.version;
        }
        rack.prepare(framesPerBeat);
        std::vector<float> stereo(static_cast<size_t>(frames) * 2);
        for (uint32_t i = 0; i < frames; ++i) stereo[2 * i] = stereo[2 * i + 1] = input(clock + i);
        if (rack.sounds()) {
            rack.process(stereo.data(), frames, Span{frame, framesPerBeat, clock, still});
        } else {
            rack.advance(frames);
        }
        pool->endBlock(blocks++);
        for (uint32_t i = 0; i < frames; ++i) left.push_back(stereo[2 * i]);
        clock += frames;
        if (!still) frame += frames;
    }

    void run(uint32_t frames, uint32_t size = 256) {
        for (uint32_t done = 0; done < frames;) {
            const uint32_t n = std::min(size, frames - done);
            block(n);
            done += n;
        }
    }
};

float exactAt(const AutomationCurve& entry, int64_t frame, double framesPerBeat = kFpb) {
    CurveCursor cursor;
    return valueAt(entry, cursor, static_cast<double>(frame) / framesPerBeat);
}

/** Deterministic noise in -0.25 to 0.25. */
float noiseAt(uint64_t frame) {
    uint32_t state = static_cast<uint32_t>(frame) * 2654435761u + 12345u;
    state ^= state >> 15;
    state *= 2246822519u;
    state ^= state >> 13;
    return (static_cast<float>(state >> 8) / static_cast<float>(1u << 24) - 0.5f) * 0.5f;
}

/** The plain settings of one of the five effects: its defaults with [changes] laid over. */
std::vector<float> settingsOf(uint32_t kind, std::initializer_list<std::pair<uint32_t, float>> changes) {
    std::vector<float> values(tembra::fx::paramCount(kind));
    for (uint32_t i = 0; i < values.size(); ++i) values[i] = tembra::fx::paramRange(kind, i).fallback;
    for (const auto& change : changes) values[change.first] = change.second;
    return values;
}

}  // namespace

TEST_CASE("a fed setting's smoother takes the exact value of the end of each tick's period", "[automation][effect][feed]") {
    // A ramp from 0.2 to 0.8 between beats 1 and 3, off the grid of the ticks at both ends.
    const AutomationCurve ramp = plainCurve(0, {linearPoint(1.01, 0.2f), linearPoint(2.99, 0.8f)});
    std::vector<TickEffect::Tick> reference;
    for (const uint32_t size : {4096u, 96u, 256u, 1024u, 250u, 33u}) {
        TickEffect::Log log;
        FeedRig rig;
        rig.add(std::make_unique<TickEffect>(&log), {0.5f, 0.1f, 0.3f});
        rig.follow(0, &ramp);
        rig.run(4096, size);
        REQUIRE(log.ticks.size() == 128);
        // Tick k is at frame 32 k: what the smoother holds from there is the curve at frame 32 k + 32, bit for bit.
        for (size_t k = 0; k < log.ticks.size(); ++k) REQUIRE(log.ticks[k].gain == exactAt(ramp, static_cast<int64_t>(k + 1) * 32));
        // The settings without an entry are their plain values.
        CHECK(log.ticks.back().glide == 0.1f);
        CHECK(log.ticks.back().other == 0.3f);
        if (reference.empty()) reference = log.ticks;
        // The same whatever the size of the blocks.
        bool same = reference.size() == log.ticks.size();
        for (size_t k = 0; same && k < reference.size(); ++k) same = reference[k].gain == log.ticks[k].gain;
        CHECK(same);
        // At rest before the ramp the effect was given the resting value laid over its plain settings, and after it,
        // once a stretch lies wholly behind the ramp, the resting value of its end.
        CHECK(log.applied0.front() == 0.5f);  // its plain settings, as every effect gets them
        CHECK(log.applied0[1] == 0.2f);       // the resting value when it first sounded: taken at once, it started from reset()
        CHECK(log.ticks[0].gain == 0.2f);
        rig.run(1024, 256);
        CHECK(log.applied0.back() == 0.8f);
        CHECK(log.ticks.back().gain == 0.8f);
        CHECK(std::fabs(rig.left[600] - 0.5f * 0.2f) < 1e-6f);  // the effect has come into the sound (10 ms)
        CHECK(std::fabs(rig.left.back() - 0.5f * 0.8f) < 1e-6f);
    }
}

TEST_CASE("a setting that is not fed steps as before, beside one that is", "[automation][effect][feed]") {
    const AutomationCurve ramp = plainCurve(0, {linearPoint(0.0, 0.2f), linearPoint(4.0, 0.8f)});
    TickEffect::Log log;
    FeedRig rig;
    rig.add(std::make_unique<TickEffect>(&log), {0.5f, 0.1f, 0.3f});
    rig.follow(0, &ramp);
    rig.run(1024, 256);
    REQUIRE(rig.pool->setParam(rig.handle, 2, 0.9f) == TEMBRA_OK);
    REQUIRE(rig.pool->setParam(rig.handle, 0, 0.05f) == TEMBRA_OK);  // behind the curve: stored, not heard
    rig.run(3072, 256);
    // Setting 2 goes to its new target as a smoother goes there: one step each control period from the block on.
    tembra::fx::SettingSmoother smoother;
    smoother.prepare(48000.0);
    smoother.snap(0.3f);
    smoother.setTarget(0.9f);
    for (size_t k = 32; k < log.ticks.size(); ++k) {
        smoother.step();
        REQUIRE(log.ticks[k].other == smoother.value());
    }
    CHECK(log.ticks.back().other == 0.9f);
    // And setting 0 never left its curve.
    for (size_t k = 0; k < log.ticks.size(); ++k) REQUIRE(log.ticks[k].gain == exactAt(ramp, static_cast<int64_t>(k + 1) * 32));
    // Its entry goes: it returns to the plain value, as a setter's value is reached.
    rig.feed().clear(0, &ramp);
    rig.run(4096, 256);
    CHECK(log.applied0.back() == 0.05f);
    CHECK(log.ticks.back().gain == 0.05f);
    CHECK(log.ticks[128].gain < log.ticks[127].gain);
    CHECK(log.ticks[128].gain > 0.5f);  // on its way, not there at once
}

TEST_CASE("a sudden change is begun within one tick and complete in 10 ms", "[automation][effect][feed][jump]") {
    const double place = 1000.0 / kFpb;
    const AutomationCurve stepped = plainCurve(0, {linearPoint(0.0, 0.25f), linearPoint(place, 0.25f), linearPoint(place, 0.75f)});
    std::vector<float> reference;
    for (const uint32_t size : {4096u, 96u, 256u, 250u}) {
        TickEffect::Log log;
        FeedRig rig;
        rig.add(std::make_unique<TickEffect>(&log), {0.5f, 0.1f, 0.3f});
        rig.follow(0, &stepped);
        rig.run(4096, size);
        std::vector<float> gains;
        for (const TickEffect::Tick& tick : log.ticks) gains.push_back(tick.gain);
        if (reference.empty()) reference = gains;
        REQUIRE(gains == reference);
    }
    // The tick at frame 992 is the first whose period holds the change: up to it the value before, from it the way.
    for (size_t k = 0; k < 31; ++k) REQUIRE(reference[k] == 0.25f);
    for (size_t k = 0; k < 15; ++k) REQUIRE(std::fabs(reference[31 + k] - (0.25f + 0.5f * static_cast<float>(k + 1) / 15.0f)) < 1e-6f);
    for (size_t k = 31 + 14; k < reference.size(); ++k) REQUIRE(reference[k] == 0.75f);  // 15 periods of 32 frames: 480 frames
}

TEST_CASE("a place that jumps while the effect sounds is taken up, and a new entry too", "[automation][effect][feed][jump]") {
    const AutomationCurve ramp = plainCurve(0, {linearPoint(0.0, 0.1f), linearPoint(4.0, 0.9f)});
    const AutomationCurve other = plainCurve(0, {linearPoint(0.0, 0.9f), linearPoint(4.0, 0.5f)});
    TickEffect::Log log;
    FeedRig rig;
    rig.add(std::make_unique<TickEffect>(&log), {0.5f, 0.1f, 0.3f});
    rig.follow(0, &ramp);
    rig.frame = 3072;
    rig.run(512, 256);
    const float before = log.ticks.back().gain;
    CHECK(before == exactAt(ramp, 3072 + 512));
    rig.frame = 512;  // a seek while playing, the wrap of the repeat
    rig.run(1024, 256);
    // No step: what the smoother held minus the curve at the new place is the correction, and it loses a fifteenth in
    // each period; after fifteen the setting is on the curve.
    const float offset = before - exactAt(ramp, 512);
    CHECK(std::fabs(log.ticks[16].gain - (exactAt(ramp, 512 + 32) + offset * 14.0f / 15.0f)) < 1e-6f);
    CHECK(std::fabs(log.ticks[16 + 6].gain - (exactAt(ramp, 512 + 7 * 32) + offset * 8.0f / 15.0f)) < 1e-6f);
    for (size_t k = 16 + 14; k < log.ticks.size(); ++k) REQUIRE(log.ticks[k].gain == exactAt(ramp, 512 + static_cast<int64_t>(k - 16 + 1) * 32));
    for (size_t k = 17; k < log.ticks.size(); ++k) REQUIRE(std::fabs(log.ticks[k].gain - log.ticks[k - 1].gain) < 0.6f / 15.0f);
    // Another object for the same setting (the user dragged a point): the same.
    const size_t at = log.ticks.size();
    const float held = log.ticks.back().gain;
    rig.follow(0, &other);
    rig.run(1024, 256);
    CHECK(std::fabs(log.ticks[at].gain - held) < 0.6f / 15.0f + 0.01f);
    CHECK(log.ticks.back().gain == exactAt(other, rig.frame));
}

TEST_CASE("an entry that arrives while its effect sounds is taken up from where the setting is", "[automation][effect][feed][jump]") {
    // Rule 9 for an effect that sounded before it had a curve: its smoother holds the plain value, which is the
    // correction's start. It is never given a number its curve does not hold, in any block before or after.
    const AutomationCurve ramp = plainCurve(0, {linearPoint(0.0, 0.1f), linearPoint(4.0, 0.9f)});
    const AutomationCurve other = plainCurve(2, {linearPoint(0.0, 0.6f)});
    TickEffect::Log log;
    FeedRig rig;
    rig.add(std::make_unique<TickEffect>(&log), {0.5f, 0.1f, 0.3f});
    rig.follow(2, &other);  // the effect follows a curve on another setting already: its feed is in use
    rig.run(1024, 256);
    CHECK(log.ticks.back().gain == 0.5f);
    rig.follow(0, &ramp);
    REQUIRE(rig.pool->setParam(rig.handle, 1, 0.15f) == TEMBRA_OK);  // a setter's change in the same block: the settings are applied again
    rig.run(1024, 256);
    for (const float applied : log.applied0) REQUIRE((applied == 0.5f || (applied >= 0.1f && applied <= 0.9f)));
    const float offset = 0.5f - exactAt(ramp, 1024);
    CHECK(std::fabs(log.ticks[32].gain - (exactAt(ramp, 1024 + 32) + offset * 14.0f / 15.0f)) < 1e-6f);
    for (size_t k = 33; k < log.ticks.size(); ++k) REQUIRE(std::fabs(log.ticks[k].gain - log.ticks[k - 1].gain) < 0.3f / 15.0f);
    for (size_t k = 32 + 14; k < log.ticks.size(); ++k) REQUIRE(log.ticks[k].gain == exactAt(ramp, static_cast<int64_t>(k + 1) * 32));
    CHECK(log.ticks.back().other == 0.6f);
    CHECK(log.ticks.back().glide > 0.1f);  // the setter's change went through beside the curves
}

TEST_CASE("the target of a glide takes the exact value and no correction, also at a sudden change and a jump", "[automation][effect][feed][glide]") {
    const double place = 1000.0 / kFpb;
    const AutomationCurve time = plainCurve(1, {linearPoint(0.0, 0.2f), linearPoint(place, 0.4f), linearPoint(place, 0.9f), linearPoint(4.0, 0.5f)});
    TickEffect::Log log;
    FeedRig rig;
    rig.add(std::make_unique<TickEffect>(&log), {0.5f, 0.1f, 0.3f});
    rig.follow(1, &time);
    rig.run(2048, 256);
    // Exact from the first sample when it starts (FR-048): the glide stands on the curve, not on the plain 0.1.
    CHECK(std::fabs(log.ticks[0].glide - 0.2f) < 0.002f);
    for (size_t k = 0; k < log.ticks.size(); ++k) REQUIRE(log.ticks[k].glideTarget == exactAt(time, static_cast<int64_t>(k + 1) * 32));
    // The sudden change moves the target at once, and the glide goes there in its own time (60 ms, FR-047's exception).
    CHECK(log.ticks[31].glideTarget > 0.85f);
    CHECK(log.ticks[31].glide < 0.45f);
    CHECK(log.ticks[45].glide < 0.6f);  // 10 ms later a correction would be done; the glide is not
    CHECK(log.ticks[63].glide < 0.75f);
    // A seek while playing: the target at once, the glide in its own time (FR-048 as clarified).
    const float glided = log.ticks.back().glide;
    rig.frame = 0;
    rig.run(512, 256);
    CHECK(log.ticks[64].glideTarget == exactAt(time, 32));
    CHECK(std::fabs(log.ticks[64].glide - glided) < 0.01f);
    CHECK(log.ticks[64 + 15].glide < glided - 0.01f);                           // on its way
    CHECK(log.ticks[64 + 15].glide > log.ticks[64 + 15].glideTarget + 0.05f);   // and far from there after 10 ms
}

TEST_CASE("an effect its rack passes over is given nothing and starts from the exact value", "[automation][effect][feed][asleep]") {
    const AutomationCurve ramp = plainCurve(0, {linearPoint(0.0, 0.1f), linearPoint(8.0, 0.9f)});
    TickEffect::Log log;
    FeedRig rig;
    rig.add(std::make_unique<TickEffect>(&log), {0.5f, 0.1f, 0.3f});
    rig.follow(0, &ramp);
    rig.run(1024, 256);
    REQUIRE(rig.pool->setEnabled(rig.handle, false) == TEMBRA_OK);
    rig.run(2048, 256);  // out of the sound after 10 ms, and reset there
    const size_t ticks = log.ticks.size();
    const size_t applies = log.applied0.size();
    rig.run(2048, 256);
    CHECK(log.ticks.size() == ticks);        // asleep: no tick
    CHECK(log.applied0.size() == applies);   // and nothing given
    REQUIRE(rig.pool->setEnabled(rig.handle, true) == TEMBRA_OK);
    rig.run(512, 256);
    // It sounds again at frame 5120: the settings it is given there are the curve's at that place, taken at once.
    CHECK(log.applied0.back() == exactAt(ramp, 5120));
    REQUIRE(log.ticks.size() > ticks);
    for (size_t k = ticks; k < log.ticks.size(); ++k) REQUIRE(log.ticks[k].gain == exactAt(ramp, 5120 + static_cast<int64_t>(k - ticks + 1) * 32));

    // Stopped (rule 12): what sounds through the rack then has the value of the stopped place.
    TickEffect::Log stoppedLog;
    FeedRig stopped;
    stopped.add(std::make_unique<TickEffect>(&stoppedLog), {0.5f, 0.1f, 0.3f});
    stopped.follow(0, &ramp);
    stopped.frame = 4096;
    stopped.still = true;
    stopped.run(1024, 256);
    CHECK(stoppedLog.applied0.back() == exactAt(ramp, 4096));
    CHECK(stoppedLog.applied0.size() == 2);  // the plain settings, then the resting ones, once
    CHECK(stoppedLog.ticks.back().gain == exactAt(ramp, 4096));
    CHECK(stopped.left.back() == 0.5f * exactAt(ramp, 4096));
}

TEST_CASE("the distortion's output level follows its curve at every tick", "[automation][effect][distortion]") {
    using namespace tembra::fx;
    const ParamRange range = paramRange(TEMBRA_EFFECT_DISTORTION, distortion::kOutputDb);
    const AutomationCurve level = curveOf(distortion::kOutputDb, TEMBRA_LAW_LINEAR, range.min, range.max,
                                          {at(1.0, -12.0f, range.min, range.max), at(3.0, 6.0f, range.min, range.max)});
    FeedRig rig;
    rig.addReal(TEMBRA_EFFECT_DISTORTION, settingsOf(TEMBRA_EFFECT_DISTORTION, {{distortion::kDrive, 0.0f}, {distortion::kToneHz, 20000.0f}, {distortion::kMix, 0.0f}}));
    rig.follow(distortion::kOutputDb, &level);
    rig.input = [](uint64_t) { return 0.25f; };
    rig.run(4096, 256);
    // Nothing of the wet side sounds: the input, a few frames late, times the output gain, which crosses each control
    // period in a straight line to the level of the period's end.
    // (From beat 1: before it the level rests, and the effect comes into the sound over its first 10 ms.)
    for (int64_t end = 1024; end <= 4096; end += 32) {
        const double gain = static_cast<double>(rig.left[static_cast<size_t>(end - 1)]) / 0.25;
        const double expected = std::pow(10.0, static_cast<double>(exactAt(level, end)) / 20.0);
        REQUIRE(std::fabs(gain / expected - 1.0) < 2e-4);
    }
    CHECK(std::fabs(rig.left.back() / 0.25f - 1.99526231f) < 1e-3f);
}

TEST_CASE("the compressor's make-up follows its curve, and its attack and release are taken as a setter's values", "[automation][effect][compressor]") {
    using namespace tembra::fx;
    const ParamRange makeup = paramRange(TEMBRA_EFFECT_COMPRESSOR, compressor::kMakeupDb);
    const ParamRange attack = paramRange(TEMBRA_EFFECT_COMPRESSOR, compressor::kAttackMs);
    const AutomationCurve gain = curveOf(compressor::kMakeupDb, TEMBRA_LAW_LINEAR, makeup.min, makeup.max, {at(1.0, 0.0f, makeup.min, makeup.max), at(3.0, 12.0f, makeup.min, makeup.max)});
    const AutomationCurve times = curveOf(compressor::kAttackMs, TEMBRA_LAW_LINEAR, attack.min, attack.max, {at(0.0, 5.0f, attack.min, attack.max), at(4.0, 80.0f, attack.min, attack.max)});
    FeedRig rig;
    rig.addReal(TEMBRA_EFFECT_COMPRESSOR, settingsOf(TEMBRA_EFFECT_COMPRESSOR, {{compressor::kThresholdDb, 0.0f}, {compressor::kKneeDb, 0.0f}}));
    rig.follow(compressor::kMakeupDb, &gain);
    rig.follow(compressor::kAttackMs, &times);
    rig.input = [](uint64_t) { return 0.05f; };  // far under the threshold: the make-up is all the gain there is
    rig.run(2048, 256);
    for (int64_t end = 1024; end <= 2048; end += 32) {
        const double measured = static_cast<double>(rig.left[static_cast<size_t>(end - 1)]) / 0.05;
        const double expected = std::pow(10.0, static_cast<double>(exactAt(gain, end)) / 20.0);
        REQUIRE(std::fabs(measured / expected - 1.0) < 2e-4);
    }
    // The attack the last tick asked for is the attack the compressor has: its ring is that of a compressor whose
    // setter was given the same number.
    CompressorEffect reference;
    reference.prepare(48000.0);
    std::vector<float> values = settingsOf(TEMBRA_EFFECT_COMPRESSOR, {{compressor::kThresholdDb, 0.0f}, {compressor::kKneeDb, 0.0f}});
    values.resize(kMaxParams, 0.0f);
    values[compressor::kAttackMs] = exactAt(times, 2048);
    reference.apply(values.data());
    CHECK(rig.effect().ringSeconds() == reference.ringSeconds());
    values[compressor::kAttackMs] = 10.0f;
    reference.apply(values.data());
    CHECK(rig.effect().ringSeconds() != reference.ringSeconds());
}

TEST_CASE("an equaliser band at rest on 0 dB keeps its stage out, and comes in when its curve moves", "[automation][effect][eq]") {
    using namespace tembra::fx;
    const ParamRange range = paramRange(TEMBRA_EFFECT_EQ, eq::kGainDb);
    // Band 0, a low shelf at 100 Hz: 0 dB until beat 8, up to +6 dB at beat 12, held to beat 40, back to 0 dB at 44.
    const AutomationCurve shelf = curveOf(eq::kGainDb, TEMBRA_LAW_LINEAR, range.min, range.max,
                                          {at(8.0, 0.0f, range.min, range.max), at(12.0, 6.0f, range.min, range.max), at(40.0, 6.0f, range.min, range.max), at(44.0, 0.0f, range.min, range.max)});
    FeedRig rig;
    rig.addReal(TEMBRA_EFFECT_EQ, settingsOf(TEMBRA_EFFECT_EQ, {{eq::kGainDb, 3.0f}}));  // the plain gain is not 0: the curve's is
    rig.follow(eq::kGainDb, &shelf);
    rig.input = [](uint64_t) { return 0.25f; };
    rig.run(8 * 1024, 256);
    // At rest on 0 dB: no stage, the input bit for bit (013's rule for a band without gain).
    CHECK(std::all_of(rig.left.begin(), rig.left.end(), [](float sample) { return sample == 0.25f; }));
    rig.run(32 * 1024, 256);
    // Held at +6 dB for 28 beats: a steady level under the shelf's corner is raised by that.
    CHECK(std::fabs(rig.left.back() / 0.25f - 1.99526231f) < 0.01f);
    const float rising = rig.left[10 * 1024];
    CHECK(rising > 0.26f);
    CHECK(rising < 0.49f);
    rig.run(8 * 1024, 256);
    // Back at rest on 0 dB: the stage is out again and the input passes bit for bit.
    CHECK(std::all_of(rig.left.end() - 1024, rig.left.end(), [](float sample) { return sample == 0.25f; }));
    float largest = 0.0f;
    for (size_t i = 1; i < rig.left.size(); ++i) largest = std::max(largest, std::fabs(rig.left[i] - rig.left[i - 1]));
    CHECK(largest < 0.002f);  // never a step
}

TEST_CASE("the reverb's decay follows its curve and its pre-delay takes the curve as its glide's target", "[automation][effect][reverb]") {
    using namespace tembra::fx;
    const ParamRange decay = paramRange(TEMBRA_EFFECT_REVERB, reverb::kDecaySeconds);
    const ParamRange pre = paramRange(TEMBRA_EFFECT_REVERB, reverb::kPreDelayMs);
    const AutomationCurve fall = curveOf(reverb::kDecaySeconds, TEMBRA_LAW_LINEAR, decay.min, decay.max, {at(0.0, 1.0f, decay.min, decay.max), at(8.0, 5.0f, decay.min, decay.max)});
    const AutomationCurve wait = curveOf(reverb::kPreDelayMs, TEMBRA_LAW_LINEAR, pre.min, pre.max, {at(0.0, 40.0f, pre.min, pre.max), at(8000.0, 160.0f, pre.min, pre.max)});
    FeedRig rig;
    rig.addReal(TEMBRA_EFFECT_REVERB, settingsOf(TEMBRA_EFFECT_REVERB, {{reverb::kMix, 1.0f}}));
    rig.follow(reverb::kDecaySeconds, &fall);
    rig.follow(reverb::kPreDelayMs, &wait);
    rig.input = noiseAt;
    rig.frame = 4000 * 1024;  // play from inside the pre-delay's ramp, where it is 100 ms
    rig.run(4096, 256);
    // The ring the reverb reports is its pre-delay's target and its decay: both are the curves' at the last tick's end.
    const double expected = static_cast<double>(exactAt(wait, rig.frame)) * 0.001 + static_cast<double>(exactAt(fall, rig.frame));
    CHECK(std::fabs(rig.effect().ringSeconds() - expected) < 1e-6);

    // Exact from the first sample (FR-048): a click into a reverb that starts inside the ramp comes back after the
    // curve's 100 ms, as from a reverb whose pre-delay was set to that, and not after the plain 20 ms.
    const auto firstSound = [&](bool fed, float plainPreDelay) {
        FeedRig start;
        start.addReal(TEMBRA_EFFECT_REVERB, settingsOf(TEMBRA_EFFECT_REVERB, {{reverb::kMix, 1.0f}, {reverb::kPreDelayMs, plainPreDelay}}));
        if (fed) start.follow(reverb::kPreDelayMs, &wait);
        // The click comes once the reverb is wholly in the sound (an effect comes in over its first 10 ms).
        start.input = [](uint64_t frame) { return frame == 1000 ? 0.5f : 0.0f; };
        start.frame = 4000 * 1024;
        start.run(9600, 256);
        for (size_t i = 1001; i < start.left.size(); ++i) {
            if (std::fabs(start.left[i]) > 1e-6f) return i - 1000;
        }
        return start.left.size();
    };
    const size_t fed = firstSound(true, 20.0f);
    const size_t set = firstSound(false, 100.0f);
    const size_t plain = firstSound(false, 20.0f);
    CHECK(plain + 3000 < set);
    CHECK(fed + 8 >= set);
    CHECK(fed <= set + 8);
}

TEST_CASE("the delay's time takes its curve as the glide's target, exact when playback starts and gliding after a jump", "[automation][effect][delay]") {
    using namespace tembra::fx;
    const ParamRange range = paramRange(TEMBRA_EFFECT_DELAY, delay::kTimeMs);
    const double framesPerBeat = 24000.0;
    // 100 ms at beat 0, 300 ms at beat 400: 200 ms, 9 600 frames, at beat 200.
    const AutomationCurve time = curveOf(delay::kTimeMs, TEMBRA_LAW_LINEAR, range.min, range.max, {at(0.0, 100.0f, range.min, range.max), at(400.0, 300.0f, range.min, range.max)});
    const std::vector<float> settings = settingsOf(TEMBRA_EFFECT_DELAY, {{delay::kSync, 0.0f}, {delay::kFeedback, 0.0f}, {delay::kDamping, 0.0f}, {delay::kMix, 1.0f}});
    // Mix 1 and no feedback: what comes out is what went in one delay time ago. A slope going in reads that time out.
    constexpr double kSlope = 1.0 / 400000.0;
    const auto slope = [](uint64_t frame) { return static_cast<float>(static_cast<double>(frame) * kSlope); };

    // Exact from the first sample when playback starts (FR-048): a click's echo comes after the curve's 200 ms and
    // not after the plain 350 ms, or on the way from them.
    FeedRig start;
    start.framesPerBeat = framesPerBeat;
    start.addReal(TEMBRA_EFFECT_DELAY, settings);
    start.follow(delay::kTimeMs, &time);
    // The click comes once the delay is wholly in the sound (an effect comes in over its first 10 ms).
    start.input = [](uint64_t frame) { return frame == 1000 ? 0.5f : 0.0f; };
    start.frame = 200 * 24000;
    start.run(12000, 256);
    size_t echo = 0;
    for (size_t i = 1001; i < start.left.size() && echo == 0; ++i) {
        if (std::fabs(start.left[i]) > 0.1f) echo = i - 1000;
    }
    CHECK(echo >= 9600);
    CHECK(echo <= 9612);  // the ramp moved the time by a few frames meanwhile

    // A seek while playing (FR-048 as clarified): the time glides to the new place's value as under a hand.
    FeedRig rig;
    rig.framesPerBeat = framesPerBeat;
    rig.addReal(TEMBRA_EFFECT_DELAY, settings);
    rig.follow(delay::kTimeMs, &time);
    rig.input = slope;
    rig.frame = 200 * 24000;
    rig.run(24000, 256);
    const auto timeAt = [&](size_t i) { return static_cast<double>(i) - static_cast<double>(rig.left[i]) / kSlope; };
    // On its curve: 200.5 ms, 9 624 frames, at beat 201, less the three frames the glide is behind a ramp this slow.
    CHECK(std::fabs(timeAt(23999) - 9621.0) < 3.0);
    rig.frame = 0;  // to where the curve says 100 ms, 4 800 frames
    rig.run(24000, 256);
    CHECK(timeAt(24000 + 16) > 9400.0);                              // not at once
    CHECK(std::fabs(timeAt(24000 + 2880) - (4800.0 + 4812.0 / 2.718281828)) < 150.0);  // a third of the way left after 60 ms
    CHECK(timeAt(24000 + 2880) > 6000.0);                            // where a 10 ms correction would long be done
    CHECK(std::fabs(timeAt(47999) - 4822.0) < 3.0);                  // and there in the end (4 824 frames at beat 1, as above)
}

TEST_CASE("a flat curve is the plain setting at its value, bit for bit, for each of the five effects", "[automation][effect][flat]") {
    using namespace tembra::fx;
    struct Case {
        uint32_t kind;
        uint32_t param;
        float value;
    };
    const Case cases[] = {
        {TEMBRA_EFFECT_DISTORTION, distortion::kDrive, 0.7f},
        {TEMBRA_EFFECT_EQ, eq::kPerBand * 1 + eq::kGainDb, -6.0f},
        {TEMBRA_EFFECT_COMPRESSOR, compressor::kThresholdDb, -30.0f},
        {TEMBRA_EFFECT_REVERB, reverb::kMix, 0.6f},
        {TEMBRA_EFFECT_DELAY, delay::kFeedback, 0.6f},
    };
    for (const Case& test : cases) {
        INFO(tembra::testfx::nameOf(test.kind));
        const ParamRange range = paramRange(test.kind, test.param);
        const AutomationCurve flat = curveOf(test.param, TEMBRA_LAW_LINEAR, range.min, range.max, {at(1.0, test.value, range.min, range.max), at(3.0, test.value, range.min, range.max)});
        FeedRig followed;
        followed.addReal(test.kind, settingsOf(test.kind, {}));
        followed.follow(test.param, &flat);
        followed.input = noiseAt;
        followed.run(9600, 256);
        FeedRig plain;
        plain.addReal(test.kind, settingsOf(test.kind, {{test.param, test.value}}));
        plain.input = noiseAt;
        plain.run(9600, 256);
        REQUIRE(followed.left.size() == plain.left.size());
        CHECK(std::memcmp(followed.left.data(), plain.left.data(), plain.left.size() * sizeof(float)) == 0);
        CHECK_FALSE(followed.feed().moves(test.param));  // no feed at the ticks: the cost of the plain setting
        // And it is not the effect at its default.
        FeedRig other;
        other.addReal(test.kind, settingsOf(test.kind, {}));
        other.input = noiseAt;
        other.run(9600, 256);
        CHECK(std::memcmp(other.left.data(), plain.left.data(), plain.left.size() * sizeof(float)) != 0);
    }
}

TEST_CASE("a moving curve on a setting of each effect gives the same sound at every block size", "[automation][effect][blocks]") {
    using namespace tembra::fx;
    struct Case {
        uint32_t kind;
        uint32_t param;
        float from;
        float to;
    };
    const Case cases[] = {
        {TEMBRA_EFFECT_DISTORTION, distortion::kDrive, 0.1f, 0.9f},
        {TEMBRA_EFFECT_EQ, eq::kPerBand * 1 + eq::kGainDb, -9.0f, 9.0f},
        {TEMBRA_EFFECT_COMPRESSOR, compressor::kThresholdDb, -40.0f, -6.0f},
        {TEMBRA_EFFECT_REVERB, reverb::kMix, 0.1f, 0.9f},
        {TEMBRA_EFFECT_DELAY, delay::kFeedback, 0.1f, 0.8f},
    };
    for (const Case& test : cases) {
        INFO(tembra::testfx::nameOf(test.kind));
        const ParamRange range = paramRange(test.kind, test.param);
        const AutomationCurve ramp = curveOf(test.param, TEMBRA_LAW_LINEAR, range.min, range.max, {at(1.3, test.from, range.min, range.max), at(6.1, test.to, range.min, range.max)});
        std::vector<float> reference;
        for (const uint32_t size : {4096u, 96u, 256u, 1024u}) {
            FeedRig rig;
            rig.addReal(test.kind, settingsOf(test.kind, {}));
            rig.follow(test.param, &ramp);
            rig.input = noiseAt;
            rig.run(8192, size);
            if (reference.empty()) reference = rig.left;
            // 013's rule for an effect: a block cut at any frame changes no sample.
            CHECK(std::memcmp(rig.left.data(), reference.data(), reference.size() * sizeof(float)) == 0);
        }
    }
}
