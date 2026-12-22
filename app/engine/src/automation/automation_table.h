// The automation table (feature 015; research R9; contracts/engine-c-abi-v13.md "Engine structures", renderer rule 1):
// every curve that plays, by value. The host builds one on its own thread and hands it to the callback through a
// TripleBuffer, as the drum table travels; the curves behind its pointers never change (automation_curve.h), so the
// callback never follows a pointer the host is writing. An entry is 16 bytes: the setting it belongs to and its curve.
// The entries are sorted by target, kind, effect and parameter, so each of the 65 targets (64 tracks and the master)
// has its entries in one run, a strip's volume before its pan before its effects' settings, and two tables can be
// walked together to find what changed. About 102 KB.
#ifndef TEMBRA_AUTOMATION_AUTOMATION_TABLE_H
#define TEMBRA_AUTOMATION_AUTOMATION_TABLE_H

#include <cstdint>

#include "automation/automation_curve.h"
#include "tembra_engine.h"

namespace tembra::automation {

/** The targets a curve can name: the tracks and the master. */
inline constexpr uint32_t kTargets = TEMBRA_MAX_TRACKS + 1;
inline constexpr uint32_t kMasterTarget = TEMBRA_MIXER_MASTER_INDEX;
inline constexpr uint32_t kMaxCurves = TEMBRA_AUTOMATION_MAX_CURVES;

struct AutomationEntry {
    uint32_t effect = 0;  // the effect's handle; 0 unless the kind is EFFECT
    uint8_t target = 0;   // 0..63 a track, 64 the master
    uint8_t kind = 0;     // TEMBRA_AUTOMATION_VOLUME, PAN or EFFECT
    uint8_t param = 0;    // the parameter's index; 0 unless the kind is EFFECT
    uint8_t reserved = 0;
    union {
        const AutomationCurve* curve = nullptr;
        uint64_t word;    // the entry is 16 bytes on every ABI
    };

    /** The setting as one number that sorts by target, then kind, then effect, then parameter. */
    uint64_t key() const { return keyOf(target, kind, effect, param); }

    static constexpr uint64_t keyOf(uint32_t target, uint32_t kind, uint32_t effect, uint32_t param) {
        return (static_cast<uint64_t>(target) << 48) | (static_cast<uint64_t>(kind) << 40) | (static_cast<uint64_t>(effect) << 8) | static_cast<uint64_t>(param);
    }
};
static_assert(sizeof(AutomationEntry) == 16, "an entry is 16 bytes");

struct AutomationTable {
    uint32_t count = 0;     // entries
    uint32_t serial = 0;    // the arrangement the table belongs to (ArrangementSnapshot::serial): applied with it or later
    uint32_t sequence = 0;  // the tables published since the transport opened, this one included; 0 is the empty table of an opening
    uint16_t first[kTargets] = {};   // where each target's entries begin
    uint16_t counts[kTargets] = {};  // and how many it has
    AutomationEntry entries[kMaxCurves];

    /** A session ends: no entry. */
    void clear() {
        count = 0;
        serial = 0;
        sequence = 0;
        for (uint32_t t = 0; t < kTargets; ++t) {
            first[t] = 0;
            counts[t] = 0;
        }
    }

    /** Callback, when it takes a table: the head and the first [from.count] entries, not the 102 KB. */
    void copyFrom(const AutomationTable& from) {
        count = from.count;
        serial = from.serial;
        sequence = from.sequence;
        for (uint32_t t = 0; t < kTargets; ++t) {
            first[t] = from.first[t];
            counts[t] = from.counts[t];
        }
        for (uint32_t i = 0; i < from.count; ++i) entries[i] = from.entries[i];
    }
};

}  // namespace tembra::automation

#endif  // TEMBRA_AUTOMATION_AUTOMATION_TABLE_H
