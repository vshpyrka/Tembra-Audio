// The revision-9 C ABI effect functions (feature 013; specs/013-track-effects/contracts/engine-c-abi-v9.md): thin
// forwarders to the EngineCore singleton with their pointer checks; the pool behind it checks the state first
// (TEMBRA_ERR_STATE without an open transport) and then the kinds, counts, values, indices, handles, targets and slots
// (TEMBRA_ERR_ARGUMENT, nothing stored). Create, destroy and rack take the engine's effects mutex and never the command
// mutex; the switches and settings are lock-free atomic stores; the read is a seqlock copy. Never called on an audio
// callback, which is why the four setters may carry the engine.settingApply trace scope (this file is not a real-time
// unit, and the core, which is, cannot).
#include "core/engine_core.h"
#include "tembra_engine.h"
#include "tembra_trace.h"
#include "tembra_trace_names.h"

extern "C" {

int32_t tembra_effect_create(uint32_t kind, const float* params, uint32_t count, uint32_t* out_handle) {
    if (out_handle == nullptr) return TEMBRA_ERR_ARGUMENT;
    *out_handle = 0;
    return tembra::EngineCore::instance().createEffect(kind, params, count, *out_handle);
}

int32_t tembra_effect_destroy(uint32_t handle) { return tembra::EngineCore::instance().destroyEffect(handle); }

int32_t tembra_rack_set(uint32_t target, const uint32_t* handles, uint32_t count) {
    return tembra::EngineCore::instance().setRack(target, handles, count);
}

int32_t tembra_rack_set_enabled(uint32_t target, uint32_t enabled) {
    TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_ENGINE_SETTING_APPLY);
    return tembra::EngineCore::instance().setRackEnabled(target, enabled != 0);
}

int32_t tembra_effect_set_enabled(uint32_t handle, uint32_t enabled) {
    TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_ENGINE_SETTING_APPLY);
    return tembra::EngineCore::instance().setEffectEnabled(handle, enabled != 0);
}

int32_t tembra_effect_set_param(uint32_t handle, uint32_t index, float value) {
    TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_ENGINE_SETTING_APPLY);
    return tembra::EngineCore::instance().setEffectParam(handle, index, value);
}

int32_t tembra_effect_set_params(uint32_t handle, const float* values, uint32_t count) {
    TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_ENGINE_SETTING_APPLY);
    return tembra::EngineCore::instance().setEffectParams(handle, values, count);
}

int32_t tembra_effects_watch(uint32_t slot, uint32_t handle) { return tembra::EngineCore::instance().watchEffect(slot, handle); }

void tembra_effects_read(tembra_effect_levels* out) {
    if (out == nullptr) return;
    tembra::EngineCore::instance().readEffects(*out);
}

// Revision 10: the spectrum of what enters a watched equaliser. The one function here that works (a 4 096-point
// transform on the calling thread), under the core's spectrum mutex and nothing else; untraced, like the other read.
int32_t tembra_effects_read_spectrum(uint32_t slot, float* out_db, uint32_t count) {
    return tembra::EngineCore::instance().readEffectSpectrum(slot, out_db, count);
}

}  // extern "C"
