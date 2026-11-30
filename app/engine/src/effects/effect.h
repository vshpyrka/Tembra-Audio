// One effect of a rack (feature 013; contracts/engine-c-abi-v9.md "Engine structures", contracts/effect-dsp.md "Rules
// common to every effect"). The five kinds subclass it. An effect is made and prepared on a host thread (EffectPool)
// and from then on belongs to the audio callback, which calls everything below except prepare(): no allocation, no
// lock, no I/O and no trace in any of them (every file of this directory but effects_abi.cpp and effect_pool.cpp is in
// TEMBRA_RT_SOURCES and runs under the allocation hook of the tests).
//
// The contract a subclass keeps:
//  - Format: interleaved stereo float, in place, any frame count from 1 to kMaxBlockFrames. Work done at control rate
//    counts frames across calls (ControlClock), so cutting a block at any frame changes no sample.
//  - process() writes the effect's whole output, its own Mix included. The rack around it blends that with the
//    untouched input by the effect's presence (out = in + p * (fx(in) - in)), which is how the switch, a move and a
//    removal fade; an effect therefore never sees its own switch.
//  - apply() gives the 24 values of the kind's settings block in the DSP contract's parameter order, already clamped
//    to their ranges and free of values that are not numbers. Continuous settings are targets to be smoothed toward
//    (SettingSmoother, 5 ms); choices cross-fade over 10 ms inside the effect. The first apply() after prepare() or
//    reset() is taken at once: nothing has sounded yet.
//  - reset() forgets the sound (lines, filter states, detectors, fades in progress) in bounded time and keeps the
//    settings; the smoothers land on their targets. The delay's lines are cleared by a watermark, not a fill.
//  - With silence coming in, the output falls to nothing within ringSeconds(); the rack's IdleGate then fades to exact
//    zeros, calls reset() and skips the effect until sound returns.
#ifndef TEMBRA_EFFECTS_EFFECT_H
#define TEMBRA_EFFECTS_EFFECT_H

#include <cstddef>
#include <cstdint>

namespace tembra::fx {

/** The largest block process() is given (TransportRenderer::kMaxBlockFrames). */
constexpr uint32_t kMaxBlockFrames = 4096;

class Effect {
public:
    virtual ~Effect() = default;

    Effect() = default;
    Effect(const Effect&) = delete;
    Effect& operator=(const Effect&) = delete;

    /** The ABI's kind (TEMBRA_EFFECT_DISTORTION .. TEMBRA_EFFECT_DELAY). */
    virtual uint32_t kind() const = 0;

    /**
     * Host thread, once, before the callback can see the effect: allocates every buffer for [rate] (the transport's;
     * every time of the DSP contract is converted with it here), fills them with zeros so that each page is touched,
     * and leaves the effect as reset() does.
     */
    virtual void prepare(double rate) = 0;

    /** Callback. See the file comment. */
    virtual void reset() = 0;

    /** Callback, once per render block and only when the settings block changed: [values] holds kMaxParams floats. */
    virtual void apply(const float* values) = 0;

    /**
     * Callback, once per render block before process(): the tempo as frames per beat (the project's beat, the unit the
     * delay's setting 2 is sent in). Only an effect in time with the project reads it.
     */
    virtual void setFramesPerBeat(double framesPerBeat) { (void)framesPerBeat; }

    /** Callback. [stereo] holds [frames] interleaved frames (1..kMaxBlockFrames), processed in place. */
    virtual void process(float* stereo, uint32_t frames) = 0;

    /**
     * The time, at the current settings, after which the output has died away once the input is silent (the reverb's
     * decay, the delay's echoes down to -60 dB, a filter's or a detector's settling). The rack's idle gate adds 0.5 s.
     */
    virtual double ringSeconds() const = 0;

    /**
     * The frames by which the effect's output is late (the distortion's oversampling filters, at most 12 at 48 kHz);
     * every other kind adds none (FR-052).
     */
    virtual uint32_t latencyFrames() const { return 0; }

    /**
     * True for an effect whose lines keep the sound it hears and give it back later (a delay's echoes, a reverb's
     * ring). While such an effect, or its rack, comes into a passing sound from reset(), the rack fades what it hears
     * in with its presence and divides its output by the same (EffectRack, "Coming in"; FR-051), so that its lines
     * never hold a sound that begins in the middle of a wave. Its output must therefore follow its input's level:
     * twice the input, twice the output.
     */
    virtual bool holdsSound() const { return false; }

    /**
     * Callback, once per render block for a watched effect: the deepest gain reduction (<= 0 dB) and the input peak
     * (dB, -120 at silence) over the frames processed since the last call, which starts a new measurement. A
     * compressor gives both; a distortion gives its input peak and a reduction of 0 (T175, 2026-11-24); the default,
     * for the kinds without readings, answers false and leaves 0 and -120.
     */
    virtual bool readings(float& reductionDb, float& inputDb) {
        reductionDb = 0.0f;
        inputDb = -120.0f;
        return false;
    }
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_EFFECT_H
