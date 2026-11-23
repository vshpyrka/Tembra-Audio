// The allocation hook of the engine's tests (feature 013, T021; contracts/skills-and-audit.md "The callback"): the test
// binary replaces the global operator new and operator delete once (alloc_hook.cpp), and a test arms the hook on its
// own thread around the calls that belong to the audio callback. While armed, every allocation and every free made
// on that thread is counted; the test then requires both counts to be zero. Unarmed, and on every other thread, the
// replacement is malloc and free and counts nothing, so Catch2 and the tests themselves allocate as they like.
//
//     const AllocationCount before = AllocationCount::now();
//     {
//         const NoAllocation armed;         // no assertion macro in here: Catch2 allocates
//         rack.process(stereo, frames);
//     }
//     CHECK(AllocationCount::now() == before);
//
// It sees operator new, which is how everything in the engine allocates (std::vector, std::make_unique); a call of
// malloc itself is not counted.
//
// The second half serves effect_pool_test's "create has touched every page" (T023): while a FreshPages scope is alive
// on the calling thread, an allocation of a megabyte or more is given pages the kernel has never handed out before
// (an anonymous mapping), and the scope can then ask the kernel which of them have been written to.
#ifndef TEMBRA_TESTS_ALLOC_HOOK_H
#define TEMBRA_TESTS_ALLOC_HOOK_H

#include <cstddef>
#include <cstdint>

namespace tembra::testfx {

/** What the calling thread allocated and freed while it was armed, since it started. */
struct AllocationCount {
    uint64_t allocations = 0;
    uint64_t frees = 0;

    static AllocationCount now();
    bool operator==(const AllocationCount& other) const { return allocations == other.allocations && frees == other.frees; }
    bool operator!=(const AllocationCount& other) const { return !(*this == other); }
};

/** Arms the hook on the calling thread for its lifetime. Scopes nest. */
class NoAllocation {
public:
    NoAllocation();
    ~NoAllocation();
    NoAllocation(const NoAllocation&) = delete;
    NoAllocation& operator=(const NoAllocation&) = delete;
};

/**
 * While one is alive on the calling thread, every allocation of kThreshold bytes or more comes from a new anonymous
 * mapping: pages that hold nothing and are not in memory until something writes to them. The scope remembers up to
 * kMost of them; a mapping is returned to the kernel when its memory is freed, whichever thread frees it.
 */
class FreshPages {
public:
    static constexpr size_t kThreshold = size_t{1} << 20;
    static constexpr uint32_t kMost = 8;

    /** One large allocation made under the scope. */
    struct Region {
        size_t bytes = 0;     // as asked for
        size_t pages = 0;     // the pages that hold it
        size_t touched = 0;   // of them, those the kernel has given memory to (written at least once)
        bool alive = false;   // not freed yet
    };

    FreshPages();
    ~FreshPages();
    FreshPages(const FreshPages&) = delete;
    FreshPages& operator=(const FreshPages&) = delete;

    /** True where the kernel can be asked about a page (macOS, Linux); elsewhere the scope changes nothing. */
    static bool supported();

    /** The large allocations made on this thread since the scope began. */
    uint32_t regions() const;

    /** Region [index] as it stands now: the kernel is asked page by page. */
    Region region(uint32_t index) const;
};

}  // namespace tembra::testfx

#endif  // TEMBRA_TESTS_ALLOC_HOOK_H
