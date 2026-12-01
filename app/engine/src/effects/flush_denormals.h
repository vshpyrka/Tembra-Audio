// Flush-to-zero for the audio callback (feature 013; research R13; contracts/effect-dsp.md "Numbers"): a feedback
// tail decays into denormal numbers, which cost a hundred times a normal multiply on x86-64 and on some ARM cores. The
// scope sets flush-to-zero and denormals-are-zero in the calling thread's floating-point control register and restores
// the register as it was when it ends; EngineCore::onRender holds one around the whole render. Nothing else changes
// the engine's arithmetic. No allocation, no system call.
#ifndef TEMBRA_EFFECTS_FLUSH_DENORMALS_H
#define TEMBRA_EFFECTS_FLUSH_DENORMALS_H

#include <cstdint>

#if defined(__x86_64__) || defined(__i386__)
#include <xmmintrin.h>
#endif

namespace tembra::fx {

class FlushDenormals {
public:
    FlushDenormals() : saved_(read()) { write(saved_ | kFlushBits); }
    ~FlushDenormals() { write(saved_); }

    FlushDenormals(const FlushDenormals&) = delete;
    FlushDenormals& operator=(const FlushDenormals&) = delete;

    /** True when the calling thread flushes denormals right now (the tests read it from inside and after a render). */
    static bool active() { return kFlushBits != 0 && (read() & kFlushBits) == kFlushBits; }

private:
#if defined(__x86_64__) || defined(__i386__)
    // MXCSR: flush-to-zero (bit 15) and denormals-are-zero (bit 6).
    static constexpr uint64_t kFlushBits = 0x8040u;
    static uint64_t read() { return _mm_getcsr(); }
    static void write(uint64_t value) { _mm_setcsr(static_cast<unsigned int>(value)); }
#elif defined(__aarch64__)
    // FPCR: FZ (bit 24) flushes results and treats denormal inputs as zero.
    static constexpr uint64_t kFlushBits = 1u << 24;
    static uint64_t read() {
        uint64_t value;
        __asm__ __volatile__("mrs %0, fpcr" : "=r"(value));
        return value;
    }
    static void write(uint64_t value) { __asm__ __volatile__("msr fpcr, %0" : : "r"(value)); }
#elif defined(__arm__)
    // FPSCR: FZ (bit 24), the 32-bit ARM form of the same switch.
    static constexpr uint64_t kFlushBits = 1u << 24;
    static uint64_t read() {
        uint32_t value;
        __asm__ __volatile__("vmrs %0, fpscr" : "=r"(value));
        return value;
    }
    static void write(uint64_t value) {
        const uint32_t word = static_cast<uint32_t>(value);
        __asm__ __volatile__("vmsr fpscr, %0" : : "r"(word));
    }
#else
    static constexpr uint64_t kFlushBits = 0;
    static uint64_t read() { return 0; }
    static void write(uint64_t) {}
#endif

    uint64_t saved_;
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_FLUSH_DENORMALS_H
