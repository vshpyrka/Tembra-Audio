// The drum kits (feature 014, contracts/engine-c-abi-v12.md "tembra_drum_sound_load"). Host code: it decodes,
// resamples and allocates, and is never called on the callback (the unit is not on the trace-poison list: the WAV
// decoder it calls carries the engine.loadClip section).
#include "drums/drum_kits.h"

#include <utility>

#include "metronome/sound_resampler.h"
#include "tuner/wav_decoder.h"

namespace tembra {

DrumKits::DrumKits() : base_(kBaseRate) {}

DrumKits::~DrumKits() = default;

int32_t DrumKits::decode(const uint8_t* wav, uint32_t length, std::vector<float>& out) {
    if (length == 0) return TEMBRA_ERR_DECODE;  // an empty file
    if (wav == nullptr) return TEMBRA_ERR_ARGUMENT;
    std::optional<DecodedSample> decoded = WavDecoder::decode(wav, length);
    if (!decoded.has_value() || decoded->mono.empty() || decoded->sampleRate == 0) return TEMBRA_ERR_DECODE;
    // Six seconds at the file's own rate, before anything is resampled.
    if (static_cast<double>(decoded->mono.size()) > kMaxSeconds * static_cast<double>(decoded->sampleRate)) return TEMBRA_ERR_DECODE;
    out = decoded->sampleRate == kBaseRate ? std::move(decoded->mono) : SoundResampler::resample(decoded->mono, decoded->sampleRate, kBaseRate);
    return out.empty() ? TEMBRA_ERR_DECODE : TEMBRA_OK;
}

bool DrumKits::filled(uint32_t kit, uint32_t sound) const {
    return kit < TEMBRA_DRUM_KITS && sound < TEMBRA_DRUM_SOUNDS && base_.sample(kit, sound) != nullptr;
}

void DrumKits::publish(DrumSampleSet& set, uint32_t slot, std::vector<float>&& pcm) {
    auto sample = std::make_unique<DrumSample>();
    sample->pcm = std::move(pcm);
    const DrumSample* view = sample.get();
    samples_.push_back(std::move(sample));
    // The sample is whole before the callback can see it, and nothing writes to it again.
    set.slots_[slot].store(view, std::memory_order_release);
}

void DrumKits::store(uint32_t kit, uint32_t sound, std::vector<float>&& pcm) {
    if (kit >= TEMBRA_DRUM_KITS || sound >= TEMBRA_DRUM_SOUNDS || pcm.empty() || filled(kit, sound)) return;
    const uint32_t slot = kit * TEMBRA_DRUM_SOUNDS + sound;
    // Every further set first, from the 48 kHz sound, as a set built later would get it.
    for (const std::unique_ptr<DrumSampleSet>& other : others_) {
        if (other->slots_[slot].load(std::memory_order_acquire) != nullptr) continue;
        publish(*other, slot, SoundResampler::resample(pcm, kBaseRate, other->rate()));
    }
    publish(base_, slot, std::move(pcm));
}

int32_t DrumKits::load(uint32_t kit, uint32_t sound, const uint8_t* wav, uint32_t length) {
    if (kit >= TEMBRA_DRUM_KITS || sound >= TEMBRA_DRUM_SOUNDS) return TEMBRA_ERR_ARGUMENT;
    if (filled(kit, sound)) return TEMBRA_OK;  // filled once: nothing changes
    std::vector<float> pcm;
    const int32_t decoded = decode(wav, length, pcm);
    if (decoded != TEMBRA_OK) return decoded;
    store(kit, sound, std::move(pcm));
    return TEMBRA_OK;
}

const DrumSampleSet* DrumKits::find(uint32_t rate) const {
    if (rate == kBaseRate) return &base_;
    for (const std::unique_ptr<DrumSampleSet>& other : others_) {
        if (other->rate() == rate) return other.get();
    }
    return nullptr;
}

const DrumSampleSet* DrumKits::setFor(uint32_t rate) {
    if (rate == 0 || rate == kBaseRate) return &base_;
    if (const DrumSampleSet* known = find(rate)) return known;
    auto set = std::make_unique<DrumSampleSet>(rate);
    for (uint32_t slot = 0; slot < DrumSampleSet::kSlots; ++slot) {
        const DrumSample* sample = base_.slots_[slot].load(std::memory_order_acquire);
        if (sample != nullptr) publish(*set, slot, SoundResampler::resample(sample->pcm, kBaseRate, rate));
    }
    others_.push_back(std::move(set));
    return others_.back().get();
}

}  // namespace tembra
