// The spectrum's tap (feature 013, T176; spec FR-073, FR-076; contracts/engine-c-abi-v9.md "Revision 10"): how the
// sound that enters a watched equaliser leaves the audio callback. The callback does no analysis. Per watch slot it
// keeps a ring of the latest 4 096 mono samples, (L + R) / 2 of what the rack hands the equaliser, and every 1 024
// frames copies the ring, oldest sample first, into the slot's triple buffer with a running window number: a copy of
// 16 KB about 47 times a second per watched equaliser at 48 kHz, and nothing when none is watched. The host's thread
// takes the newest window and works the levels out (spectrum_analyzer.h).
//
// A picture must not stand still when its sound ends: a tap that was fed and then is not for a whole render block (its
// rack was not processed: the transport paused, the track fell idle, the rack went off), or whose slot now names
// another effect or none, publishes one window of zeros and forgets its ring, so the next sound starts from nothing.
//
// Callback-only but latest() (the one host thread that reads, EngineCore::spectrum_) and clear() (a host thread while
// no callback can run). No allocation, no lock, no trace: the eight taps live in the pool for the engine's life.
#ifndef TEMBRA_EFFECTS_EFFECT_SPECTRUM_H
#define TEMBRA_EFFECTS_EFFECT_SPECTRUM_H

#include <algorithm>
#include <cstdint>
#include <cstring>

#include "metronome/triple_buffer.h"

namespace tembra::fx {

/** The samples of one window: the size of the host's transform. */
inline constexpr uint32_t kSpectrumWindow = 4096;
/** The frames between two windows: three quarters of each window are the window before. */
inline constexpr uint32_t kSpectrumHop = 1024;
/** What a band without sound reads, and the least any band reads. */
inline constexpr float kSpectrumFloorDb = -120.0f;
/** The most bands one read asks for (TEMBRA_EFFECT_SPECTRUM_MAX_BANDS). */
inline constexpr uint32_t kSpectrumMaxBands = 256;

static_assert((kSpectrumWindow & (kSpectrumWindow - 1)) == 0, "the ring wraps with a mask and the transform is radix 2");
static_assert(kSpectrumWindow % kSpectrumHop == 0, "a window is a whole number of hops");

/** What the callback hands over: a plain value, published whole. */
struct SpectrumWindow {
    /** The count of this slot's windows so far, the windows of zeros included; 0 before the first. */
    uint64_t number = 0;
    /** The handle of the equaliser whose input the samples are; 0 for a window of zeros. */
    uint32_t handle = 0;
    uint32_t reserved = 0;
    /** Oldest first; the last one is the newest frame the callback had when it published. */
    float samples[kSpectrumWindow] = {};
};

class SpectrumTap {
public:
    SpectrumTap() = default;

    SpectrumTap(const SpectrumTap&) = delete;
    SpectrumTap& operator=(const SpectrumTap&) = delete;

    // --- The audio callback ---------------------------------------------------------------------------------------------

    /**
     * Once per render block, before its sound: the equaliser whose input this slot takes from here on, by its handle;
     * 0 when the slot is empty or names another kind of effect. A change ends the picture of the one before.
     */
    void aim(uint32_t handle) {
        if (handle == handle_) return;
        sink();
        handle_ = handle;
    }

    /** [frames] interleaved stereo frames that are about to enter the aimed equaliser. */
    void push(const float* stereo, uint32_t frames) {
        fed_ = true;
        live_ = true;
        while (frames > 0) {
            const uint32_t n = std::min(frames, kSpectrumHop - pending_);
            for (uint32_t i = 0; i < n; ++i) {
                ring_[at_] = 0.5f * (stereo[2 * i] + stereo[2 * i + 1]);
                at_ = (at_ + 1) & (kSpectrumWindow - 1);
            }
            stereo += static_cast<size_t>(n) * 2;
            frames -= n;
            pending_ += n;
            if (pending_ == kSpectrumHop) {
                publish();
                pending_ = 0;
            }
        }
    }

    /** Once per render block, after its sound: a tap that holds sound and was given none in this block sinks. */
    void endBlock() {
        if (live_ && !fed_) sink();
        fed_ = false;
    }

    // --- Host -----------------------------------------------------------------------------------------------------------

    /** While no callback can run (the transport opens or closes): nothing aimed, nothing held, and a picture that stood ended. */
    void clear() {
        handle_ = 0;
        fed_ = false;
        sink();
    }

    /** The newest window. The one reading thread only (the triple buffer's reader). */
    const SpectrumWindow& latest() { return windows_.latest(); }

private:
    /** The ring, oldest sample first, as the next window. */
    void publish() {
        windows_.writeInPlace([this](SpectrumWindow& window) {
            window.number = ++number_;
            window.handle = handle_;
            const uint32_t tail = kSpectrumWindow - at_;  // at_ is where the oldest sample lies
            std::memcpy(window.samples, ring_ + at_, static_cast<size_t>(tail) * sizeof(float));
            std::memcpy(window.samples + tail, ring_, static_cast<size_t>(at_) * sizeof(float));
        });
        shown_ = true;
    }

    /** The picture ends: the ring starts again from nothing, and one window of zeros follows the last one that held sound. */
    void sink() {
        if (live_) {
            std::memset(ring_, 0, sizeof(ring_));
            at_ = 0;
            pending_ = 0;
            live_ = false;
        }
        if (!shown_) return;
        windows_.writeInPlace([this](SpectrumWindow& window) {
            window.number = ++number_;
            window.handle = 0;
            std::memset(window.samples, 0, sizeof(window.samples));
        });
        shown_ = false;
    }

    TripleBuffer<SpectrumWindow> windows_;
    float ring_[kSpectrumWindow] = {};
    uint64_t number_ = 0;   // windows published since the engine started
    uint32_t handle_ = 0;   // the equaliser aimed at
    uint32_t at_ = 0;       // the ring's write position: the oldest sample
    uint32_t pending_ = 0;  // frames since the last window
    bool fed_ = false;      // push() ran in this render block
    bool live_ = false;     // the ring holds samples
    bool shown_ = false;    // the newest window holds a sound: zeros are owed when it ends
};

}  // namespace tembra::fx

#endif  // TEMBRA_EFFECTS_EFFECT_SPECTRUM_H
