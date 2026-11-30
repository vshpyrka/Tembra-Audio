// Tembra Audio engine: a performance-hint session for the audio callback's thread (Android 13 and later).
//
// The system's hint API (ADPF) takes a thread, the time its unit of work should take, and after each unit the time it
// took; the platform then holds a clock and a core for the thread that keep the work near that target. A callback
// that keeps well inside its burst gives the system no reason to do so by itself: on the Pixel 6 Pro the thread sat
// on the small cores, and when their clock stood at its lowest steps a callback of 0.7 ms took the whole 2 ms
// (specs/013-track-effects/evidence/trial-round.md, Finding 2). With a target well under the burst the callbacks
// that run long are over it, and the system answers.
//
// The functions are looked up at run time (libandroid.so), so the engine links on every API level and does nothing
// where they are absent.
#pragma once

#include <atomic>
#include <cstdint>

namespace tembra {

class CallbackHint {
public:
    CallbackHint() = default;
    ~CallbackHint();
    CallbackHint(const CallbackHint&) = delete;
    CallbackHint& operator=(const CallbackHint&) = delete;

    /// Opens a session for the thread `tid` whose unit of work should take `targetNanos`, ending the one before it.
    /// False where the platform has no hint API or refuses the session.
    bool open(int32_t tid, int64_t targetNanos);

    /// The time a unit of work took. Nothing without a session.
    void report(int64_t actualNanos);

    /// Ends the session.
    void close();

    // All three call into the system (a session is a binder object): they belong on a host thread, never on the
    // audio callback, and on one thread at a time.

    bool isOpen() const { return session_.load(std::memory_order_acquire) != nullptr; }

    /// Whether this system has the hint API at all.
    static bool available();

    /// The shortest time the system wants between two reports, in nanoseconds; 0 where it has no hint API.
    static int64_t preferredUpdateNanos();

private:
    std::atomic<void*> session_{nullptr};
};

}  // namespace tembra
