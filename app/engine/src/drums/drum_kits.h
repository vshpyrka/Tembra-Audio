// The drum kits (feature 014; contracts/engine-c-abi-v12.md "tembra_drum_sound_load" and "Engine structures behind the
// ABI"; research R8): four kits of eight one-shots, 32 slots of mono float PCM at 48 kHz, each filled once, and one
// further set of the same sounds for every other rate a transport has opened at, resampled once. Nothing is freed while
// the engine lives, so a pointer a voice holds is always good. Loading, resampling and building a set are host work
// (decode with WavDecoder, resample with SoundResampler) and are serialised by the caller, the engine's sample mutex;
// the callback only reads a set's slot, one atomic load, and never waits for any of it.
#ifndef TEMBRA_DRUMS_DRUM_KITS_H
#define TEMBRA_DRUMS_DRUM_KITS_H

#include <atomic>
#include <cstdint>
#include <memory>
#include <vector>

#include "tembra_engine.h"

namespace tembra {

/** One sound at one rate; never changed after its slot was filled. */
struct DrumSample {
    std::vector<float> pcm;
};

/** The 32 sounds at one stream rate. */
class DrumSampleSet {
public:
    static constexpr uint32_t kSlots = TEMBRA_DRUM_KITS * TEMBRA_DRUM_SOUNDS;

    explicit DrumSampleSet(uint32_t rate) : rate_(rate) {}
    DrumSampleSet(const DrumSampleSet&) = delete;
    DrumSampleSet& operator=(const DrumSampleSet&) = delete;

    uint32_t rate() const { return rate_; }

    /**
     * The callback's read ([kit] < 4, [sound] < 8): null until the sound is loaded, then the same sample for the
     * engine's life.
     */
    const DrumSample* sample(uint32_t kit, uint32_t sound) const {
        return slots_[kit * TEMBRA_DRUM_SOUNDS + sound].load(std::memory_order_acquire);
    }

private:
    friend class DrumKits;

    const uint32_t rate_;
    std::atomic<const DrumSample*> slots_[kSlots] = {};
};

/** Host threads only, one at a time (EngineCore's sample mutex); what the callback reads is a DrumSampleSet. */
class DrumKits {
public:
    static constexpr uint32_t kBaseRate = 48000;
    static constexpr double kMaxSeconds = 6.0;

    DrumKits();
    ~DrumKits();
    DrumKits(const DrumKits&) = delete;
    DrumKits& operator=(const DrumKits&) = delete;

    /**
     * The file as the slot will hold it: mono at 48 kHz in [out]. TEMBRA_ERR_DECODE for a file that is empty, is not
     * a WAV the engine's decoder reads or is longer than 6 s; TEMBRA_ERR_ARGUMENT for bytes that are not there. Needs
     * no serialising: it touches no kit.
     */
    static int32_t decode(const uint8_t* wav, uint32_t length, std::vector<float>& out);

    /** True once [kit]'s [sound] is loaded. */
    bool filled(uint32_t kit, uint32_t sound) const;

    /**
     * Fills the slot of [kit]'s [sound] with [pcm] (mono, 48 kHz) and gives every further set the sound at its rate.
     * A filled slot keeps what it has: nothing changes.
     */
    void store(uint32_t kit, uint32_t sound, std::vector<float>&& pcm);

    /**
     * The whole of tembra_drum_sound_load for a caller that serialises it: TEMBRA_ERR_ARGUMENT for [kit] >= 4 or
     * [sound] >= 8, TEMBRA_OK without a look at the file for a filled slot, otherwise decode() and store().
     */
    int32_t load(uint32_t kit, uint32_t sound, const uint8_t* wav, uint32_t length);

    /**
     * The set a transport at [rate] plays from: the 48 kHz one, or the set of that rate, built on the first call with
     * every sound loaded so far and kept. The pointer is good for the kits' life.
     */
    const DrumSampleSet* setFor(uint32_t rate);

    /** The set of [rate] when there is one, without building it. */
    const DrumSampleSet* find(uint32_t rate) const;

private:
    void publish(DrumSampleSet& set, uint32_t slot, std::vector<float>&& pcm);

    DrumSampleSet base_;
    std::vector<std::unique_ptr<DrumSampleSet>> others_;
    std::vector<std::unique_ptr<DrumSample>> samples_;  // every sample of every set, freed with the kits
};

}  // namespace tembra

#endif  // TEMBRA_DRUMS_DRUM_KITS_H
