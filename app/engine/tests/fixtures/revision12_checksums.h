// The checksums of automation_timing_test's first case (feature 015, T007): FNV-1a over the bytes of the rendered floats
// of its reference render, per block size. Recorded on 2026-12-22 from the renderer of ABI revision 12 (the engine's
// sources of commit 889cd74b, feature 014's, before feature 015 touched the renderer, the strips or the effects), with
// Apple clang 21.0.0 (clang-2100.5.3.3) for arm64 on macOS 27.3. They are never re-recorded to make a change of the
// renderer pass.
//
// kRevision12Plain's render uses the renderer's own arithmetic, the drum voices and a test effect of whole-number
// delays. kRevision12StretchedAndEffects's render also runs the stretcher and the engine's five effects, whose bits
// depend on the standard library's mathematics (sin, cos, exp, log): should a new toolchain move these four numbers
// while the plain four hold, check out the commit above with this file's test, record them there with that toolchain,
// and say so here.
#ifndef TEMBRA_TESTS_FIXTURES_REVISION12_CHECKSUMS_H
#define TEMBRA_TESTS_FIXTURES_REVISION12_CHECKSUMS_H

#include <array>
#include <cstdint>

namespace tembra::fixtures {

struct Revision12Checksum {
    uint32_t block;
    uint64_t checksum;
};

inline constexpr std::array<Revision12Checksum, 4> kRevision12Plain{
    {{96, 0x661af796d955d663ull}, {256, 0x0d74264cb8a30abeull}, {1024, 0xced29d4c72759753ull}, {4096, 0xc5bfc14913317ef8ull}}};

inline constexpr std::array<Revision12Checksum, 4> kRevision12StretchedAndEffects{
    {{96, 0x4209c312ff17d1b0ull}, {256, 0xd203cac384147fdfull}, {1024, 0x55cf37de5c390729ull}, {4096, 0xc9313bf402dfd720ull}}};

}  // namespace tembra::fixtures

#endif  // TEMBRA_TESTS_FIXTURES_REVISION12_CHECKSUMS_H
