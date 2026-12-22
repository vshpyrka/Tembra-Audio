// The checksums of drums_renderer_test's first case (feature 014, T007): FNV-1a over the bytes of the rendered floats
// of its reference render, per block size. Recorded on 2026-12-08 from the renderer of ABI revision 11 (commit
// 4432a3d4, before feature 014 touched the engine), with Apple clang 21.0.0 (clang-2100.3.34.2) for arm64 on macOS
// 27.2.1. They are never re-recorded to make a change of the renderer pass.
//
// kRevision11Plain's render uses the renderer's own arithmetic and a test effect of whole-number delays: it is the same
// on every toolchain. kRevision11StretchedAndEffects's render also runs the stretcher and the engine's five effects,
// whose bits depend on the standard library's mathematics (sin, cos, exp, log): should a new toolchain move these
// three numbers while the plain three hold, check out the commit above, record them there with that toolchain, and say
// so here.
#ifndef TEMBRA_TESTS_FIXTURES_REVISION11_CHECKSUMS_H
#define TEMBRA_TESTS_FIXTURES_REVISION11_CHECKSUMS_H

#include <array>
#include <cstdint>

namespace tembra::fixtures {

struct Revision11Checksum {
    uint32_t block;
    uint64_t checksum;
};

inline constexpr std::array<Revision11Checksum, 3> kRevision11Plain{{{96, 0x9599f734a9d8c5cfull}, {256, 0xb842116db9be1cdfull}, {1024, 0xdfb53b973d677a96ull}}};

inline constexpr std::array<Revision11Checksum, 3> kRevision11StretchedAndEffects{
    {{96, 0x2ddce93fa1ee959dull}, {256, 0x21522b6926ba89b0ull}, {1024, 0x61b9ccf298b79279ull}}};

}  // namespace tembra::fixtures

#endif  // TEMBRA_TESTS_FIXTURES_REVISION11_CHECKSUMS_H
