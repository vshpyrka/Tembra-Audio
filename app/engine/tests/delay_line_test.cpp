// The effects' delay line (feature 013; data-model.md §3; research R12): a ring of exactly the floats its longest delay
// asks for, written one sample at a time and read at any delay behind the write position, with a watermark that
// makes reset() constant time. The ring's length is not rounded up: a delay effect's two lines of 6.2 s hold 2.4 MB,
// and every page of it is paid for on the thread that creates the effect.
#include <catch2/catch_approx.hpp>
#include <catch2/catch_test_macros.hpp>

#include <cstdint>
#include <vector>

#include "alloc_hook.h"
#include "effects/delay_line.h"

using tembra::fx::DelayLine;

TEST_CASE("a line holds its longest delay and two samples more, not the next power of two", "[effects][delayline]") {
    DelayLine line;
    line.prepare(297601);  // 6.2 s at 48 kHz and one frame, as the delay effect asks
    CHECK(line.capacity() == 297603);
    CHECK(line.maxDelay() == 297601);

    DelayLine small;
    small.prepare(16);  // the distortion's latency line
    CHECK(small.capacity() == 18);
    CHECK(small.maxDelay() == 16);
}

TEST_CASE("read(d) is the sample written d writes ago, across every wrap of a ring of any length", "[effects][delayline]") {
    for (uint32_t maxDelay : {1u, 2u, 5u, 6u, 16u, 100u, 1023u}) {
        INFO("longest delay " << maxDelay);
        DelayLine line;
        line.prepare(maxDelay);
        std::vector<float> written;
        // Enough writes to wrap the ring many times; after each, every delay the line allows reads its sample.
        const uint32_t writes = (maxDelay + 2) * 5 + 3;
        for (uint32_t n = 0; n < writes; ++n) {
            const float sample = static_cast<float>(n + 1);
            line.write(sample);
            written.push_back(sample);
            for (uint32_t d = 1; d <= maxDelay; ++d) {
                const float expected = d <= written.size() ? written[written.size() - d] : 0.0f;
                REQUIRE(line.read(d) == expected);
            }
        }
        CHECK(line.read(0) == 0.0f);
    }
}

TEST_CASE("the order in a loop is read, then write: read(d) is the input of d frames ago", "[effects][delayline]") {
    DelayLine line;
    line.prepare(3);
    std::vector<float> out;
    for (int n = 0; n < 12; ++n) {
        out.push_back(line.read(3));
        line.write(static_cast<float>(n + 1));
    }
    for (int n = 0; n < 12; ++n) {
        INFO("frame " << n);
        CHECK(out[static_cast<size_t>(n)] == (n >= 3 ? static_cast<float>(n - 2) : 0.0f));
    }
}

TEST_CASE("a read between two samples is the straight line between them", "[effects][delayline]") {
    DelayLine line;
    line.prepare(7);
    for (int n = 1; n <= 20; ++n) line.write(static_cast<float>(n * n));
    // The latest is 400 (delay 1), before it 361 (delay 2), 324 (delay 3).
    CHECK(line.readInterpolated(1.0) == 400.0f);
    CHECK(line.readInterpolated(2.0) == 361.0f);
    CHECK(line.readInterpolated(1.25) == Catch::Approx(400.0 + (361.0 - 400.0) * 0.25));
    CHECK(line.readInterpolated(2.5) == Catch::Approx(342.5));
    // The far sample of the longest delay is still in the ring: that is what the two samples more are for.
    CHECK(line.readInterpolated(7.5) == Catch::Approx((196.0 + 169.0) / 2.0));
}

TEST_CASE("reset forgets what was written without touching the ring, and nothing old is read afterwards", "[effects][delayline]") {
    DelayLine line;
    line.prepare(9);
    for (int n = 0; n < 40; ++n) line.write(7.0f);
    line.reset();
    for (uint32_t d = 0; d <= 9; ++d) CHECK(line.read(d) == 0.0f);
    line.write(1.0f);
    line.write(2.0f);
    CHECK(line.read(1) == 2.0f);
    CHECK(line.read(2) == 1.0f);
    for (uint32_t d = 3; d <= 9; ++d) CHECK(line.read(d) == 0.0f);  // the sevens are behind the watermark
    CHECK(line.readInterpolated(2.5) == Catch::Approx(0.5));         // halfway to silence
}

TEST_CASE("a line prepared again starts empty at its new length", "[effects][delayline]") {
    DelayLine line;
    line.prepare(4);
    for (int n = 0; n < 9; ++n) line.write(3.0f);
    line.prepare(11);
    CHECK(line.capacity() == 13);
    for (uint32_t d = 0; d <= 11; ++d) CHECK(line.read(d) == 0.0f);
    line.write(5.0f);
    CHECK(line.read(1) == 5.0f);
}

TEST_CASE("writing and reading allocate nothing", "[effects][delayline]") {
    DelayLine line;
    line.prepare(480);
    float sum = 0.0f;
    const tembra::testfx::AllocationCount before = tembra::testfx::AllocationCount::now();
    {
        const tembra::testfx::NoAllocation armed;  // no assertion macro in here: Catch2 allocates
        for (int n = 0; n < 5000; ++n) {
            sum += line.readInterpolated(1.0 + (n % 479) + 0.5);
            line.write(static_cast<float>(n));
        }
        line.reset();
    }
    CHECK(tembra::testfx::AllocationCount::now() == before);
    CHECK(sum != 0.0f);
}
