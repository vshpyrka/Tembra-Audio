// The pad taps on their way to the callback (feature 014; contracts/engine-c-abi-v12.md rule 9; research R7): a fifo
// of 64 commands with one consumer, the callback, which drains it in the block prologue. Any host thread may tap, so
// the producer side is serialised by a mutex held for the push alone; the callback never takes it.
#ifndef TEMBRA_DRUMS_DRUM_TRIGGERS_H
#define TEMBRA_DRUMS_DRUM_TRIGGERS_H

#include <cstdint>
#include <mutex>

#include "timeline/spsc_fifo.h"

namespace tembra {

/** One tap: the track's index and the token the host's table gave it, the sound and the level (1..3). */
struct DrumTrigger {
    uint32_t track = 0;
    uint32_t token = 0;
    uint8_t sound = 0;
    uint8_t level = 0;
};
static_assert(sizeof(DrumTrigger) == 12, "a tap is 12 bytes");

class DrumTriggers {
public:
    static constexpr uint32_t kCapacity = 64;

    DrumTriggers() : fifo_(kCapacity) {}

    /** Host, any thread: false when 64 taps wait for a block (the tap is dropped). */
    bool push(const DrumTrigger& trigger) {
        const std::lock_guard<std::mutex> lock(producer_);
        return fifo_.write(&trigger, 1) == 1;
    }

    /** Callback: the oldest waiting tap, or false. Never blocks. */
    bool pop(DrumTrigger& out) { return fifo_.read(&out, 1) == 1; }

    /** Callback: true when a tap waits. */
    bool pending() const { return fifo_.available() != 0; }

    /** Host, while no callback can run: forgets the waiting taps. */
    void reset() {
        const std::lock_guard<std::mutex> lock(producer_);
        fifo_.reset();
    }

private:
    std::mutex producer_;
    SpscFifo<DrumTrigger> fifo_;
};

}  // namespace tembra

#endif  // TEMBRA_DRUMS_DRUM_TRIGGERS_H
