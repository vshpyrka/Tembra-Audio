// The revision-9 C ABI effect functions (feature 013; specs/013-track-effects/contracts/engine-c-abi-v9.md): thin
// forwarders to the EngineCore singleton with their argument checks. Create, destroy and rack take the engine's
// effects mutex and never the command mutex; the switches and settings are lock-free atomic stores; the read is a
// seqlock copy. Never called on an audio callback, which is why the setters may carry the engine.settingApply trace
// scope (this file is not a real-time unit).
//
// Until the pool, the racks and the renderer's rules land (T053-T058) every command answers as the contract says it
// does without an open transport, and the read gives zeros: the header, the bindings and the tests link against these.
#include <cstring>

#include "tembra_engine.h"

extern "C" {

int32_t tembra_effect_create(uint32_t, const float*, uint32_t, uint32_t* out_handle) {
    if (out_handle != nullptr) *out_handle = 0;
    return TEMBRA_ERR_STATE;
}

int32_t tembra_effect_destroy(uint32_t) { return TEMBRA_ERR_STATE; }

int32_t tembra_rack_set(uint32_t, const uint32_t*, uint32_t) { return TEMBRA_ERR_STATE; }

int32_t tembra_rack_set_enabled(uint32_t, uint32_t) { return TEMBRA_ERR_STATE; }

int32_t tembra_effect_set_enabled(uint32_t, uint32_t) { return TEMBRA_ERR_STATE; }

int32_t tembra_effect_set_param(uint32_t, uint32_t, float) { return TEMBRA_ERR_STATE; }

int32_t tembra_effect_set_params(uint32_t, const float*, uint32_t) { return TEMBRA_ERR_STATE; }

int32_t tembra_effects_watch(uint32_t, uint32_t) { return TEMBRA_ERR_STATE; }

void tembra_effects_read(tembra_effect_levels* out) {
    if (out == nullptr) return;
    std::memset(out, 0, sizeof(*out));
}

}  // extern "C"
