// Time-stretching of a clip's audio (specs/009-timeline-arranger/contracts/clip-tempo.md): a decoder read at another
// speed with its pitch kept. Runs wherever a clip source is filled, the streamer thread or the control thread's prime,
// and never on the audio callback (Principle I).
#ifndef TEMBRA_TIMELINE_STRETCH_READER_H
#define TEMBRA_TIMELINE_STRETCH_READER_H

#include <cstddef>
#include <cstdint>
#include <memory>

#include "timeline/audio_decoder.h"

namespace tembra {

/**
 * Frames are counted in the stretched stream: frame f holds the decoder's audio at f * speed, and the stream is
 * stretchedFrames() long, so neither drifts however long the clip is. seek() feeds the stretcher the audio around the
 * target first, so the next read() is in time and at full level from its first frame.
 */
class StretchReader {
public:
    StretchReader(uint32_t channels, uint32_t rate);
    ~StretchReader();
    StretchReader(const StretchReader&) = delete;
    StretchReader& operator=(const StretchReader&) = delete;

    /** Positions the next read() at stretched [frame]; false when that lies outside the stream. */
    bool seek(Decoder& decoder, int64_t frame, double speed);

    /** Up to [frames] interleaved frames; fewer only at the end of the stream. */
    size_t read(Decoder& decoder, float* interleaved, size_t frames);

    /** How long [decoderFrames] last at [speed]. */
    static int64_t stretchedFrames(int64_t decoderFrames, double speed);

private:
    struct Impl;
    std::unique_ptr<Impl> impl_;
};

}  // namespace tembra

#endif  // TEMBRA_TIMELINE_STRETCH_READER_H
