// The revision-13 C ABI automation functions (feature 015; specs/015-automation/contracts/engine-c-abi-v13.md): thin
// forwarders to the EngineCore singleton, which owns the host's table (automation_host.h). A set copies one curve's
// points and one table under the automation's own mutex, never the command mutex, so a point dragged from the main
// thread never waits behind play's prime or record-stop's drain; the read is an atomic and a seqlock copy. Never
// called on an audio callback. No trace scope here: engine.automationEditToSound is measured from the edit to the
// callback's acknowledgement on the Kotlin side.
#include "core/engine_core.h"
#include "tembra_engine.h"

extern "C" {

int32_t tembra_automation_set(const tembra_automation_curve* curve, const tembra_automation_point* points) {
    return tembra::EngineCore::instance().setAutomation(curve, points);
}

int32_t tembra_automation_replace(const tembra_automation_curve* curves, uint32_t count, const tembra_automation_point* points, uint32_t with_next_arrangement) {
    return tembra::EngineCore::instance().replaceAutomation(curves, count, points, with_next_arrangement != 0);
}

void tembra_automation_read(tembra_automation_state* out) {
    if (out == nullptr) return;
    tembra::EngineCore::instance().readAutomation(*out);
}

}  // extern "C"
