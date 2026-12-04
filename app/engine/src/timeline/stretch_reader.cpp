#include "timeline/stretch_reader.h"

#include <algorithm>
#include <cmath>
#include <vector>

#include "signalsmith-stretch.h"
#include "tembra_trace.h"
#include "tembra_trace_names.h"

namespace tembra {

namespace {

/** Output frames per stretcher call: small enough that even at 6x the input of one call is shorter than its window. */
constexpr int kChunkFrames = 512;
/** A fixed seed: the stretcher randomises phases beyond 2x, and the same clip must render the same audio twice. */
constexpr long kSeed = 20261204;

}  // namespace

struct StretchReader::Impl {
    Impl(uint32_t channelCount, uint32_t rate) : channels(channelCount), stretch(kSeed) {
        stretch.presetDefault(static_cast<int>(channels), static_cast<float>(rate));
        input.resize(channels);
        output.resize(channels);
        for (auto& plane : output) plane.resize(kChunkFrames);
    }

    /** The decoder's next [frames] frames into the planes; silence before its start and after its end. */
    void feed(Decoder& decoder, int frames) {
        const size_t count = static_cast<size_t>(frames);
        for (auto& plane : input) plane.assign(std::max<size_t>(plane.size(), count), 0.0f);
        size_t done = 0;
        if (inputFrame < 0) done = static_cast<size_t>(std::min<int64_t>(frames, -inputFrame));
        if (done < count) {
            interleaved.resize((count - done) * channels);
            const size_t got = decoder.read(interleaved.data(), count - done);
            for (size_t i = 0; i < got; ++i) {
                for (uint32_t c = 0; c < channels; ++c) input[c][done + i] = interleaved[i * channels + c];
            }
        }
        inputFrame += frames;
    }

    /** The next [frames] (at most a chunk) stretched frames into the output planes. */
    void produce(Decoder& decoder, int frames) {
        const int64_t before = std::llround(static_cast<double>(produced) * speed);
        produced += frames;
        const int needed = static_cast<int>(std::llround(static_cast<double>(produced) * speed) - before);
        feed(decoder, needed);
        stretch.process(input, needed, output, frames);
    }

    uint32_t channels;
    signalsmith::stretch::SignalsmithStretch<float> stretch;
    std::vector<std::vector<float>> input;
    std::vector<std::vector<float>> output;
    std::vector<float> interleaved;
    double speed = 1.0;
    int64_t inputFrame = 0;  // the decoder frame the next feed() starts at
    int64_t produced = 0;    // frames out of the stretcher since the seek, its warm-up included
    int64_t position = 0;    // the stretched frame the next read() starts at
    int64_t total = 0;
};

StretchReader::StretchReader(uint32_t channels, uint32_t rate) : impl_(std::make_unique<Impl>(channels, rate)) {}

StretchReader::~StretchReader() = default;

int64_t StretchReader::stretchedFrames(int64_t decoderFrames, double speed) {
    return std::llround(static_cast<double>(decoderFrames) / speed);
}

bool StretchReader::seek(Decoder& decoder, int64_t frame, double speed) {
    TEMBRA_TRACE_SCOPE(TEMBRA_TRACE_ENGINE_STRETCH);
    Impl& s = *impl_;
    s.speed = speed;
    s.total = stretchedFrames(decoder.outputFrames(), speed);
    s.position = frame;
    if (frame < 0 || frame >= s.total) {
        s.position = s.total;
        return false;
    }
    // The stretcher's output at t is its input at (t - outputLatency) * speed - inputLatency. One whole window of output
    // is dropped (the overlapping windows need that long to reach full level), which fixes where its input must begin.
    const int warmUp = s.stretch.blockSamples();
    const int history = s.stretch.blockSamples() + s.stretch.intervalSamples();
    const double begin = static_cast<double>(frame) * speed + s.stretch.inputLatency() - (warmUp - s.stretch.outputLatency()) * speed;
    s.inputFrame = std::llround(begin) - history;
    const int64_t first = std::max<int64_t>(0, s.inputFrame);
    if (first < decoder.outputFrames() && !decoder.seek(first)) return false;
    s.stretch.reset();
    s.feed(decoder, history);
    s.stretch.seek(s.input, history, speed);
    s.produced = 0;
    for (int left = warmUp; left > 0; left -= kChunkFrames) s.produce(decoder, std::min(left, kChunkFrames));
    return true;
}

size_t StretchReader::read(Decoder& decoder, float* interleaved, size_t frames) {
    Impl& s = *impl_;
    const size_t wanted = static_cast<size_t>(std::min<int64_t>(static_cast<int64_t>(frames), std::max<int64_t>(0, s.total - s.position)));
    for (size_t done = 0; done < wanted;) {
        const int chunk = static_cast<int>(std::min<size_t>(wanted - done, kChunkFrames));
        s.produce(decoder, chunk);
        for (int i = 0; i < chunk; ++i) {
            for (uint32_t c = 0; c < s.channels; ++c) interleaved[(done + static_cast<size_t>(i)) * s.channels + c] = s.output[c][static_cast<size_t>(i)];
        }
        done += static_cast<size_t>(chunk);
    }
    s.position += static_cast<int64_t>(wanted);
    return wanted;
}

}  // namespace tembra
