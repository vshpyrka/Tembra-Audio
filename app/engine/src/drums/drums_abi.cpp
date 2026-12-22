// The revision-12 C ABI drum functions (feature 014; specs/014-drum-sequencer/contracts/engine-c-abi-v12.md): thin
// forwarders to the EngineCore singleton with their argument checks, and the table's validation. Loading a sound
// decodes and resamples on the caller's thread under the engine's sample mutex; the table is one copy of 52 504 bytes
// under the command mutex; a tap is one push behind the tap fifo's own mutex and never waits for the command mutex;
// the read is a seqlock copy. Never called on an audio callback. No trace scope here: engine.padToSound and
// engine.editToSound are measured from the press to the callback's acknowledgement on the Kotlin side.
#include <cmath>

#include "core/engine_core.h"
#include "drums/drum_table.h"
#include "tembra_engine.h"

namespace tembra {

int32_t validateDrumTable(const tembra_drum_table& in) {
    if (in.clip_count > TEMBRA_DRUM_MAX_CLIPS) return TEMBRA_ERR_ARGUMENT;
    if (in.steps_per_bar == 0 || in.steps_per_bar > TEMBRA_DRUM_MAX_STEPS) return TEMBRA_ERR_ARGUMENT;
    if (!std::isfinite(in.beats_per_step) || !(in.beats_per_step > 0.0)) return TEMBRA_ERR_ARGUMENT;
    for (uint32_t t = 0; t < TEMBRA_MAX_TRACKS; ++t) {
        const tembra_drum_track& track = in.tracks[t];
        if (track.is_drum == 0) continue;
        if (track.kit >= TEMBRA_DRUM_KITS || track.swing > 100) return TEMBRA_ERR_ARGUMENT;
        for (const float gain : track.gains) {
            if (!(gain >= 0.0f && gain <= 2.0f)) return TEMBRA_ERR_ARGUMENT;  // a gain that is not a number fails both
        }
    }
    for (uint32_t i = 0; i < in.clip_count; ++i) {
        const tembra_pattern_clip& clip = in.clips[i];
        if (clip.track >= TEMBRA_MAX_TRACKS || in.tracks[clip.track].is_drum == 0) return TEMBRA_ERR_ARGUMENT;
        if (clip.bars != 1 && clip.bars != 2 && clip.bars != 4) return TEMBRA_ERR_ARGUMENT;
    }
    return TEMBRA_OK;
}

}  // namespace tembra

extern "C" {

int32_t tembra_drum_sound_load(uint32_t kit, uint32_t sound, const uint8_t* wav, uint32_t length) {
    if (kit >= TEMBRA_DRUM_KITS || sound >= TEMBRA_DRUM_SOUNDS) return TEMBRA_ERR_ARGUMENT;
    return tembra::EngineCore::instance().loadDrumSound(kit, sound, wav, length);
}

int32_t tembra_transport_set_drums(const tembra_drum_table* table, uint32_t with_next_arrangement) {
    return tembra::EngineCore::instance().setTransportDrums(table, with_next_arrangement != 0);
}

int32_t tembra_drum_trigger(uint32_t track, uint32_t sound, uint32_t level) {
    if (track >= TEMBRA_MAX_TRACKS || sound >= TEMBRA_DRUM_SOUNDS || level < TEMBRA_DRUM_SOFT || level > TEMBRA_DRUM_ACCENT) return TEMBRA_ERR_ARGUMENT;
    return tembra::EngineCore::instance().triggerDrum(track, sound, level);
}

void tembra_drums_read(tembra_drum_state* out) {
    if (out == nullptr) return;
    tembra::EngineCore::instance().readDrums(*out);
}

}  // extern "C"
