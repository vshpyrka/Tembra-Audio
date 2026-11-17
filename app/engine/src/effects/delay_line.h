// A delay line for the effects (feature 013; data-model.md §3; research R12): a power-of-two ring of floats written
// one sample at a time and read at any delay behind the write position, whole or fractional (linear interpolation).
// reset() does not fill the ring: it moves a watermark, and a read that reaches behind the watermark gives silence, so
// clearing 6.2 s of memory on the audio callback costs nothing. prepare() allocates and zero-fills (touching every
// page) on a host thread; everything else is callback-only, bounded and allocation-free.
//
// Order inside a per-sample loop: read first, then write. read(d) is then the input of d frames ago:
//
//     const float delayed = line.read(d);     // x[n - d], d >= 1
//     line.write(x);                           // x[n]
#ifndef TEMBRA_EFFECTS_DELAY_LINE_H
#define TEMBRA_EFFECTS_DELAY_LINE_H

#include <cstddef>
#include <cstdint>
#include <vector>

namespace tembra::fx {

class DelayLine {
public:
    /** Host thread: room for delays up to [maxDelayFrames], zero-filled. */
    void prepare(uint32_t maxDelayFrames) {
        size_t capacity = 2;
        while (capacity < static_cast<size_t>(maxDelayFrames) + 2) capacity <<= 1;
        buffer_.assign(capacity, 0.0f);
        mask_ = static_cast<uint32_t>(capacity - 1);
        maxDelay_ = static_cast<uint32_t>(capacity - 2);
        position_ = 0;
        written_ = 0;
    }

    /** Forgets everything written so far, in constant time. */
    void reset() { written_ = 0; }

    void write(float sample) {
        buffer_[position_ & mask_] = sample;
        ++position_;
        if (written_ <= mask_) ++written_;
    }

    /** The sample written [delay] writes ago (1 = the latest); silence where nothing was written since reset(). */
    float read(uint32_t delay) const {
        if (delay == 0 || delay > written_) return 0.0f;
        return buffer_[(position_ - delay) & mask_];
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
    /** The floats the line holds (a power of two). */
    size_t capacity() const { return buffer_.size(); }

private:
    std::vector<float> buffer_;
    uint32_t mask_ = 0;
    uint32_t maxDelay_ = 0;
    uint32_t position_ = 0;
    uint32_t written_ = 0;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_DELAY_LINE_H
