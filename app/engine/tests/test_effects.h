// Effects the engine's tests define themselves (feature 013): what the pool, the rack and the renderer do with an
// effect is proven with effects whose sound is known exactly, put into the pool through its test seam
// (EffectPool::adoptForTest, EngineCore::adoptEffectForTest). Each reports into a Probe the test keeps, so a test can
// count the calls, read the settings an effect was given and see when its memory was freed. Their kind is one the
// settings table does not know: all 24 settings, no ranges.
#ifndef TEMBRA_TESTS_TEST_EFFECTS_H
#define TEMBRA_TESTS_TEST_EFFECTS_H

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <limits>
#include <memory>
#include <thread>
#include <vector>

#include <functional>
#include <initializer_list>

#include "effects/effect.h"
#include "effects/effect_kinds.h"
#include "effects/effect_pool.h"
#include "effects/effect_rack.h"
#include "effects/flush_denormals.h"
#include "effects/rack_table.h"
#include "tembra_engine.h"

namespace tembra::testfx {

inline constexpr uint32_t kTestKind = 99;

/** What a test effect saw. The test owns it and it outlives the effect. */
struct Probe {
    int prepares = 0;
    double rate = 0.0;
    std::thread::id prepareThread;
    int resets = 0;
    int applies = 0;
    float values[tembra::fx::kMaxParams] = {};
    int tempoCalls = 0;
    double framesPerBeat = 0.0;
    int tempoCallsAtFirstApply = -1;  // how many times the tempo had been given when the first settings arrived
    int processCalls = 0;
    uint64_t frames = 0;
    uint32_t largestCall = 0;
    bool flushInApply = false;
    bool flushInProcess = false;
    int readingsCalls = 0;
    bool destroyed = false;
};

/** Passes the sound unchanged and reports every call. The base of the others. */
class ProbedEffect : public tembra::fx::Effect {
public:
    explicit ProbedEffect(Probe* probe = nullptr, double ringSeconds = 0.0, uint32_t kind = kTestKind) : probe_(probe), ringSeconds_(ringSeconds), kind_(kind) {}
    ~ProbedEffect() override {
        if (probe_ != nullptr) probe_->destroyed = true;
    }

    /** kTestKind unless the test asked for one of the five, whose ranges then apply to its settings. */
    uint32_t kind() const override { return kind_; }

    void prepare(double rate) override {
        rate_ = rate;
        if (probe_ != nullptr) {
            ++probe_->prepares;
            probe_->rate = rate;
            probe_->prepareThread = std::this_thread::get_id();
        }
        onPrepare(rate);
    }

    void reset() override {
        if (probe_ != nullptr) ++probe_->resets;
        onReset();
    }

    void apply(const float* values) override {
        if (probe_ != nullptr) {
            if (probe_->applies == 0) probe_->tempoCallsAtFirstApply = probe_->tempoCalls;
            ++probe_->applies;
            for (uint32_t i = 0; i < tembra::fx::kMaxParams; ++i) probe_->values[i] = values[i];
            probe_->flushInApply = tembra::fx::FlushDenormals::active();
        }
        onApply(values);
    }

    void setFramesPerBeat(double framesPerBeat) override {
        if (probe_ != nullptr) {
            ++probe_->tempoCalls;
            probe_->framesPerBeat = framesPerBeat;
        }
    }

    void process(float* stereo, uint32_t frames) override {
        if (probe_ != nullptr) {
            ++probe_->processCalls;
            probe_->frames += frames;
            if (frames > probe_->largestCall) probe_->largestCall = frames;
            probe_->flushInProcess = tembra::fx::FlushDenormals::active();
        }
        render(stereo, frames);
    }

    double ringSeconds() const override { return ringSeconds_; }

protected:
    virtual void onPrepare(double) {}
    virtual void onReset() {}
    virtual void onApply(const float*) {}
    virtual void render(float*, uint32_t) {}

    Probe* probe_;
    double ringSeconds_;
    uint32_t kind_;
    double rate_ = 48000.0;
};

/** Multiplies by setting 0, taken at once (1 until the first settings arrive). */
class GainEffect final : public ProbedEffect {
public:
    using ProbedEffect::ProbedEffect;

protected:
    void onApply(const float* values) override { gain_ = values[0]; }
    void render(float* stereo, uint32_t frames) override {
        for (uint32_t i = 0; i < frames * 2; ++i) stereo[i] *= gain_;
    }

private:
    float gain_ = 1.0f;
};

/** A marker: shapes each sample with a function that keeps silence silent, so two of them show the order they ran in. */
class ShapeEffect final : public ProbedEffect {
public:
    using Shape = float (*)(float);
    ShapeEffect(Shape shape, Probe* probe = nullptr) : ProbedEffect(probe), shape_(shape) {}

protected:
    void render(float* stereo, uint32_t frames) override {
        for (uint32_t i = 0; i < frames * 2; ++i) stereo[i] = shape_(stereo[i]);
    }

private:
    Shape shape_;
};

inline float doubled(float x) { return 2.0f * x; }
inline float squared(float x) { return x * x; }
inline float negated(float x) { return -x; }

/**
 * A ring: a one-pole low-pass per side (unity at DC) whose memory dies away after the input stops, by 60 dB within
 * [ringSeconds]. reset() forgets it.
 */
class RingEffect final : public ProbedEffect {
public:
    explicit RingEffect(Probe* probe = nullptr, double ringSeconds = 0.15) : ProbedEffect(probe, ringSeconds) {}

    /** The pole of a ring that falls by 60 dB in [ringSeconds] at [rate]. */
    static float poleFor(double ringSeconds, double rate) { return static_cast<float>(std::exp(-6.907755 / (ringSeconds * rate))); }

protected:
    void onPrepare(double rate) override { pole_ = poleFor(ringSeconds_, rate); }
    void onReset() override { state_[0] = state_[1] = 0.0f; }
    void render(float* stereo, uint32_t frames) override {
        for (uint32_t i = 0; i < frames; ++i) {
            for (uint32_t side = 0; side < 2; ++side) {
                state_[side] = (1.0f - pole_) * stereo[2 * i + side] + pole_ * state_[side];
                stereo[2 * i + side] = state_[side];
            }
        }
    }

private:
    float pole_ = 0.999f;
    float state_[2] = {0.0f, 0.0f};
};

/** Writes a value that is not a number into every block while setting 0 is not zero. */
class BrokenEffect final : public ProbedEffect {
public:
    using ProbedEffect::ProbedEffect;

protected:
    void onApply(const float* values) override { broken_ = values[0] != 0.0f; }
    void render(float* stereo, uint32_t) override {
        if (broken_) stereo[0] = std::numeric_limits<float>::quiet_NaN();
    }

private:
    bool broken_ = false;
};

/** Delays both sides by a whole number of frames and reports it as its latency. */
class LateEffect final : public ProbedEffect {
public:
    LateEffect(uint32_t latency, Probe* probe = nullptr) : ProbedEffect(probe), latency_(latency), line_(static_cast<size_t>(latency) * 2, 0.0f) {}

    uint32_t latencyFrames() const override { return latency_; }

protected:
    void onReset() override {
        for (float& sample : line_) sample = 0.0f;
        at_ = 0;
    }
    void render(float* stereo, uint32_t frames) override {
        if (latency_ == 0) return;
        for (uint32_t i = 0; i < frames * 2; ++i) {
            const float delayed = line_[at_];
            line_[at_] = stereo[i];
            stereo[i] = delayed;
            at_ = (at_ + 1) % line_.size();
        }
    }

private:
    uint32_t latency_;
    std::vector<float> line_;
    size_t at_ = 0;
};

/** One echo: the sound plus the sound of [delay] frames ago at [level]. Its ring is the delay, and its line holds the sound. */
class EchoEffect final : public ProbedEffect {
public:
    EchoEffect(uint32_t delay, float level, Probe* probe = nullptr)
        : ProbedEffect(probe, static_cast<double>(delay) / 48000.0), level_(level), line_(static_cast<size_t>(delay) * 2, 0.0f) {}

    bool holdsSound() const override { return true; }

protected:
    void onReset() override {
        for (float& sample : line_) sample = 0.0f;
        at_ = 0;
    }
    void render(float* stereo, uint32_t frames) override {
        for (uint32_t i = 0; i < frames * 2; ++i) {
            const float delayed = line_[at_];
            line_[at_] = stereo[i];
            stereo[i] += level_ * delayed;
            at_ = (at_ + 1) % line_.size();
        }
    }

private:
    float level_;
    std::vector<float> line_;
    size_t at_ = 0;
};

/** An effect with readings: each call answers the peak of what it processed since the last one and a reduction of setting 0. */
class MeteredEffect final : public ProbedEffect {
public:
    using ProbedEffect::ProbedEffect;

    bool readings(float& reductionDb, float& inputDb) override {
        reductionDb = reduction_;
        inputDb = peak_ > 0.0f ? 20.0f * std::log10(peak_) : -120.0f;
        peak_ = 0.0f;
        if (probe_ != nullptr) ++probe_->readingsCalls;
        return true;
    }

protected:
    void onApply(const float* values) override { reduction_ = values[0]; }
    void render(float* stereo, uint32_t frames) override {
        for (uint32_t i = 0; i < frames * 2; ++i) peak_ = std::max(peak_, std::fabs(stereo[i]));
    }

private:
    float reduction_ = 0.0f;
    float peak_ = 0.0f;
};

/**
 * One rack over a pool of its own, driven block by block as TransportRenderer drives its racks: the newest table once
 * per block, prepare(), then process() while the rack is in the sound and advance() while it is not.
 */
class RackBench {
public:
    explicit RackBench(uint32_t rate = 48000, uint32_t target = 0) : pool(std::make_unique<tembra::fx::EffectPool>()), target_(target) {
        pool->open(rate);
        rack.bind(pool.get(), target, rate);
    }
    ~RackBench() {
        rack.clear();
        pool->close();
    }

    /** Puts [effect] into the pool with [params]; the handle. */
    uint32_t add(std::unique_ptr<tembra::fx::Effect> effect, std::initializer_list<float> params = {}) {
        uint32_t handle = 0;
        const int32_t result = pool->adoptForTest(std::move(effect), params.size() > 0 ? params.begin() : nullptr, static_cast<uint32_t>(params.size()), handle);
        if (result != TEMBRA_OK) return 0;
        return handle;
    }

    /** Publishes the rack's chain; the result of EffectPool::setRack. */
    int32_t chain(std::initializer_list<uint32_t> handles) {
        return pool->setRack(target_, handles.size() > 0 ? handles.begin() : nullptr, static_cast<uint32_t>(handles.size()));
    }

    tembra::fx::EffectSlot& slot(uint32_t handle) { return pool->slot(tembra::fx::EffectPool::slotOf(handle)); }

    /** One render block over [frames] interleaved stereo frames, in place. */
    void block(float* stereo, uint32_t frames) {
        const tembra::fx::RackTable& table = pool->beginBlock();
        if (table.version != applied_) {
            rack.setOrder(table.racks[target_]);
            applied_ = table.version;
        }
        rack.prepare(framesPerBeat);
        if (rack.sounds() || alwaysProcess) {
            rack.process(stereo, frames);
        } else {
            rack.advance(frames);
        }
        pool->endBlock(++blocks);
    }

    /**
     * [frames] of [signal] (a mono source duplicated; its argument is the frame's index since the bench was made)
     * through the rack in blocks of [blockFrames]; the left side. The right side of the same run is in [right].
     */
    std::vector<float> run(uint32_t frames, uint32_t blockFrames, const std::function<float(uint64_t)>& signal) {
        std::vector<float> left;
        left.reserve(frames);
        right.clear();
        std::vector<float> stereo(static_cast<size_t>(blockFrames) * 2);
        for (uint32_t done = 0; done < frames;) {
            const uint32_t n = std::min(blockFrames, frames - done);
            for (uint32_t i = 0; i < n; ++i) stereo[2 * i] = stereo[2 * i + 1] = signal(position + i);
            block(stereo.data(), n);
            for (uint32_t i = 0; i < n; ++i) {
                left.push_back(stereo[2 * i]);
                right.push_back(stereo[2 * i + 1]);
            }
            position += n;
            done += n;
        }
        return left;
    }

    std::unique_ptr<tembra::fx::EffectPool> pool;
    tembra::fx::EffectRack rack;
    double framesPerBeat = 24000.0;
    bool alwaysProcess = false;  // call process() even when the rack says it is not in the sound
    uint64_t blocks = 0;
    uint64_t position = 0;
    std::vector<float> right;

    /** What TransportRenderer::silence does: the rack holds nothing and takes the published table again at the next block. */
    void silenceRack() {
        rack.clear();
        applied_ = UINT64_MAX;
    }

private:
    uint32_t target_;
    uint64_t applied_ = UINT64_MAX;
};

/** The largest difference between two consecutive samples. */
inline float largestStep(const std::vector<float>& samples) {
    float step = 0.0f;
    for (size_t i = 1; i < samples.size(); ++i) step = std::max(step, std::fabs(samples[i] - samples[i - 1]));
    return step;
}

/** A sine of [hz] at [amplitude] as a RackBench signal (48 kHz). */
inline std::function<float(uint64_t)> sine(double hz, float amplitude = 1.0f, double rate = 48000.0) {
    return [hz, amplitude, rate](uint64_t frame) {
        return amplitude * static_cast<float>(std::sin(2.0 * 3.14159265358979323846 * hz * static_cast<double>(frame) / rate));
    };
}

inline float silence(uint64_t) { return 0.0f; }

}  // namespace tembra::testfx

#endif  // TEMBRA_TESTS_TEST_EFFECTS_H
