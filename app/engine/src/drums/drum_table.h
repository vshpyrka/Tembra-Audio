// The drum table as the callback reads it (feature 014; contracts/engine-c-abi-v12.md "Engine structures behind the
// ABI", renderer rule 1): the ABI's tembra_drum_table field for field, with the serial of the arrangement the table
// belongs to in the word the ABI keeps reserved. The host validates and stamps it on a control thread and publishes it
// through a TripleBuffer; the callback applies it once the arrangement it renders has reached that serial and renders
// from its own copy of the last applied table. Places inside a pattern are step counts and every position on the
// timeline is in beats (Constitution V); nothing here is in frames.
#ifndef TEMBRA_DRUMS_DRUM_TABLE_H
#define TEMBRA_DRUMS_DRUM_TABLE_H

#include <cstddef>
#include <cstdint>
#include <cstring>

#include "tembra_engine.h"

namespace tembra {

struct DrumTable {
    uint32_t version = 0;       // the host's counter, acknowledged in tembra_drum_state
    uint32_t clipCount = 0;     // 0..256
    uint32_t stepsPerBar = 16;  // 1..20
    uint32_t serial = 0;        // the arrangement serial this table belongs to (ArrangementSnapshot::serial)
    double beatsPerStep = 0.25;
    tembra_drum_track tracks[TEMBRA_MAX_TRACKS] = {};
    tembra_pattern_clip clips[TEMBRA_DRUM_MAX_CLIPS] = {};

    /** A validated [in] (validateDrumTable) with [arrangementSerial] in the reserved word. Host thread. */
    void fill(const tembra_drum_table& in, uint32_t arrangementSerial) {
        std::memcpy(static_cast<void*>(this), &in, sizeof(DrumTable));
        serial = arrangementSerial;
    }

    /** No drum track and no clip: what NULL publishes, and what a transport starts with. */
    void clear(uint32_t arrangementSerial) {
        std::memset(static_cast<void*>(this), 0, sizeof(DrumTable));  // in place: no second table on the caller's stack
        stepsPerBar = 16;
        beatsPerStep = 0.25;
        serial = arrangementSerial;
    }

    bool isDrum(uint32_t track) const { return track < TEMBRA_MAX_TRACKS && tracks[track].is_drum != 0; }

    /** The pattern's level (0 empty, TEMBRA_DRUM_SOFT, NORMAL, ACCENT) of [sound] at [bar], [step] of clip [clip]. */
    static uint32_t levelOf(const tembra_pattern_clip& clip, uint32_t bar, uint32_t step, uint32_t sound) {
        return (static_cast<uint32_t>(clip.steps[bar][step]) >> (2u * sound)) & 3u;
    }
};

static_assert(sizeof(DrumTable) == sizeof(tembra_drum_table), "the engine's table is the ABI's, byte for byte");
static_assert(offsetof(DrumTable, serial) == offsetof(tembra_drum_table, _reserved), "the serial lives in the reserved word");
static_assert(offsetof(DrumTable, beatsPerStep) == offsetof(tembra_drum_table, beats_per_step), "beats per step");
static_assert(offsetof(DrumTable, tracks) == offsetof(tembra_drum_table, tracks), "the tracks");
static_assert(offsetof(DrumTable, clips) == offsetof(tembra_drum_table, clips), "the clips");

/**
 * The ABI's argument checks for tembra_transport_set_drums (contracts/engine-c-abi-v12.md): TEMBRA_OK, or
 * TEMBRA_ERR_ARGUMENT when clip_count > 256, steps_per_bar is 0 or above 20, beats_per_step is not a positive finite
 * number, a drum track's kit >= 4, swing > 100 or one of its gains is not a number or outside 0..2, or a clip's track
 * >= 64 or not a drum track or its bars not 1, 2 or 4. What a track that is not a drum track holds is not looked at.
 * A clip's start, length and offset are not checked: the scheduler yields nothing for a clip whose beats are not
 * numbers. Host threads only; defined in drums_abi.cpp.
 */
int32_t validateDrumTable(const tembra_drum_table& in);

}  // namespace tembra

#endif  // TEMBRA_DRUMS_DRUM_TABLE_H
