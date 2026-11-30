// A delay line for the effects (feature 013; data-model.md §3; research R12): a ring of floats written one sample at
// a time and read at any delay behind the write position, whole or fractional (linear interpolation).
//
// The ring holds exactly its longest delay and two samples more (the far sample of a read between samples), not the
// next power of two: a delay effect's two lines of 6.2 s are 2.4 MB at 48 kHz, where the rounded ring was 4.2 MB, and
// every page of it is paid for on the thread that creates the effect, which for one added effect is the main thread.
// The price is a compare where a mask was.
//
// reset() does not fill the ring: it moves a watermark, and a read that reaches behind the watermark gives silence, so
// clearing 6.2 s of memory on the audio callback costs nothing. For the same reason prepare() does not fill it
// either: nothing that was not written since the last reset() is ever read. prepare() allocates on a host thread and
// writes to every page, so the kernel has given the whole ring its memory before the callback meets it; everything
// else is callback-only, bounded and allocation-free.
//
// What prepare() costs is the kernel's work of finding and clearing those pages, about a microsecond each on a phone.
// For a long line it first asks for all of them in one call where the kernel has one (Linux 5.14 and later,
// MADV_POPULATE_WRITE): measured on the Pixel Tablet on 2026-11-24, a delay's two lines took 2.2 ms as rounded and
// filled rings, 1.0 ms at their exact length written page by page, and 0.6 ms asked for in one call.
//
// Order inside a per-sample loop: read first, then write. read(d) is then the input of d frames ago:
//
//     const float delayed = line.read(d);     // x[n - d], d >= 1
//     line.write(x);                           // x[n]
#ifndef TEMBRA_EFFECTS_DELAY_LINE_H
#define TEMBRA_EFFECTS_DELAY_LINE_H

#include <cstddef>
#include <cstdint>
#include <memory>

#if defined(__linux__)
#include <sys/mman.h>
#include <unistd.h>
#endif

namespace tembra::fx {

namespace detail {

/**
 * Host thread: asks the kernel to give the pages of [bytes] at [memory] their memory in one call. It does where the
 * kernel knows the request (Linux 5.14 and later) and nothing anywhere else, so the caller still writes to every page.
 */
inline void populatePages(void* memory, size_t bytes) {
#if defined(__linux__)
    const int kPopulateWrite = 23;  // MADV_POPULATE_WRITE; older headers do not name it, older kernels refuse it
    const uintptr_t page = static_cast<uintptr_t>(sysconf(_SC_PAGESIZE));
    const uintptr_t address = reinterpret_cast<uintptr_t>(memory);
    const uintptr_t from = address & ~(page - 1);
    const uintptr_t to = (address + bytes + page - 1) & ~(page - 1);
    (void)madvise(reinterpret_cast<void*>(from), static_cast<size_t>(to - from), kPopulateWrite);
#else
    (void)memory;
    (void)bytes;
#endif
}

}  // namespace detail

class DelayLine {
public:
    DelayLine() = default;
    DelayLine(const DelayLine&) = delete;
    DelayLine& operator=(const DelayLine&) = delete;

    /** Host thread: room for delays up to [maxDelayFrames], empty, every page of it in memory. */
    void prepare(uint32_t maxDelayFrames) {
        capacity_ = maxDelayFrames + 2;
        buffer_.reset(new float[capacity_]);  // not filled: see the file comment
        if (capacity_ >= kPopulateFloats) detail::populatePages(buffer_.get(), capacity_ * sizeof(float));
        // One store in every page: no page is smaller than kPageFloats floats, and the last one may begin after the
        // last step.
        for (uint32_t i = 0; i < capacity_; i += kPageFloats) buffer_[i] = 0.0f;
        buffer_[capacity_ - 1] = 0.0f;
        maxDelay_ = maxDelayFrames;
        position_ = 0;
        written_ = 0;
    }

    /** Forgets everything written so far, in constant time. */
    void reset() { written_ = 0; }

    void write(float sample) {
        buffer_[position_] = sample;
        if (++position_ == capacity_) position_ = 0;
        if (written_ < capacity_) ++written_;
    }

    /** The sample written [delay] writes ago (1 = the latest); silence where nothing was written since reset(). */
    float read(uint32_t delay) const {
        if (delay == 0 || delay > written_) return 0.0f;  // written_ never passes the ring's length
        return buffer_[position_ >= delay ? position_ - delay : position_ + capacity_ - delay];
    }

    /** The line read [delay] frames back, between two samples when [delay] is not whole; [delay] is at least 1. */
    float readInterpolated(double delay) const {
        const uint32_t whole = static_cast<uint32_t>(delay);
        const float fraction = static_cast<float>(delay - static_cast<double>(whole));
        const float near = read(whole);
        if (fraction == 0.0f) return near;
        const float far = read(whole + 1);
        return near + (far - near) * fraction;
    }

    /** The longest delay a read may ask for. */
    uint32_t maxDelay() const { return maxDelay_; }
    /** The floats the line holds: its longest delay and two more. */
    size_t capacity() const { return capacity_; }

private:
    /** The floats of the smallest page a platform of the engine has (4 KB). */
    static constexpr uint32_t kPageFloats = 4096 / sizeof(float);
    /** A line of this many floats or more (64 KB) asks the kernel for its pages in one call first. */
    static constexpr uint32_t kPopulateFloats = 16 * kPageFloats;

    std::unique_ptr<float[]> buffer_;
    uint32_t capacity_ = 0;
    uint32_t maxDelay_ = 0;
    /** Where the next write goes: always below capacity_. */
    uint32_t position_ = 0;
    uint32_t written_ = 0;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_DELAY_LINE_H
