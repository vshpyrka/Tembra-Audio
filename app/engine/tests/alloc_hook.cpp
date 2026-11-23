// The one replacement of the global operator new and operator delete in the test binary (alloc_hook.h). Nothing in
// here may allocate through operator new: the counters are plain thread-local numbers and the table of fresh mappings
// is a fixed array.
#include "alloc_hook.h"

#include <atomic>
#include <cstdlib>
#include <new>

#if defined(__APPLE__) || defined(__linux__)
#define TEMBRA_TEST_FRESH_PAGES 1
#include <sys/mman.h>
#include <unistd.h>
#else
#define TEMBRA_TEST_FRESH_PAGES 0
#endif

namespace {

using tembra::testfx::AllocationCount;
using tembra::testfx::FreshPages;

thread_local int armedDepth = 0;
thread_local AllocationCount counted;

// --- Fresh pages -------------------------------------------------------------------------------------------------------

enum class Use : uint8_t { Free, Alive, Dead };

struct Mapping {
    void* address = nullptr;
    size_t mapped = 0;  // the mapping's length: whole pages
    size_t asked = 0;
    Use use = Use::Free;
};

// The table is small and rarely touched: one flag guards it. A free on any thread looks here only while a mapping lives.
std::atomic_flag tableBusy = ATOMIC_FLAG_INIT;
std::atomic<int> liveMappings{0};
Mapping table[FreshPages::kMost];

thread_local int freshDepth = 0;
thread_local uint8_t scopeSlots[FreshPages::kMost];
thread_local uint32_t scopeCount = 0;

struct TableLock {
    TableLock() {
        while (tableBusy.test_and_set(std::memory_order_acquire)) {
        }
    }
    ~TableLock() { tableBusy.clear(std::memory_order_release); }
};

#if TEMBRA_TEST_FRESH_PAGES

size_t pageBytes() { return static_cast<size_t>(sysconf(_SC_PAGESIZE)); }

/** [size] bytes on pages of a new anonymous mapping, or null when the table is full or the kernel refuses. */
void* mapFresh(size_t size) {
    const TableLock lock;
    for (uint32_t i = 0; i < FreshPages::kMost; ++i) {
        if (table[i].use != Use::Free) continue;
        const size_t page = pageBytes();
        const size_t mapped = (size + page - 1) / page * page;
        void* address = mmap(nullptr, mapped, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANON, -1, 0);
        if (address == MAP_FAILED) return nullptr;
        table[i] = Mapping{address, mapped, size, Use::Alive};
        liveMappings.fetch_add(1, std::memory_order_release);
        if (scopeCount < FreshPages::kMost) scopeSlots[scopeCount++] = static_cast<uint8_t>(i);
        return address;
    }
    return nullptr;
}

/** True when [pointer] was a fresh mapping: it has gone back to the kernel. */
bool unmapFresh(void* pointer) {
    if (liveMappings.load(std::memory_order_acquire) == 0) return false;
    const TableLock lock;
    for (Mapping& mapping : table) {
        if (mapping.use != Use::Alive || mapping.address != pointer) continue;
        munmap(mapping.address, mapping.mapped);
        mapping.use = Use::Dead;
        liveMappings.fetch_sub(1, std::memory_order_release);
        return true;
    }
    return false;
}

/** How many of the pages from [address] on the kernel has given memory to. */
size_t touchedPages(void* address, size_t mapped) {
    const size_t page = pageBytes();
    const size_t pages = mapped / page;
    size_t touched = 0;
    unsigned char state[256];
    for (size_t first = 0; first < pages; first += sizeof(state)) {
        const size_t count = pages - first < sizeof(state) ? pages - first : sizeof(state);
        void* from = static_cast<char*>(address) + first * page;
#if defined(__APPLE__)
        if (mincore(from, count * page, reinterpret_cast<char*>(state)) != 0) return 0;
#else
        if (mincore(from, count * page, state) != 0) return 0;
#endif
        for (size_t i = 0; i < count; ++i) {
            // In memory now, or written and since moved out of it: either way something wrote to the page.
#if defined(MINCORE_PAGED_OUT)
            if ((state[i] & (MINCORE_INCORE | MINCORE_PAGED_OUT)) != 0) ++touched;
#else
            if ((state[i] & 1u) != 0) ++touched;
#endif
        }
    }
    return touched;
}

#else

void* mapFresh(size_t) { return nullptr; }
bool unmapFresh(void*) { return false; }

#endif

// --- The replacement ---------------------------------------------------------------------------------------------------

void* allocate(std::size_t size, std::size_t alignment) {
    if (armedDepth > 0) ++counted.allocations;
    if (freshDepth > 0 && size >= FreshPages::kThreshold) {
        if (void* fresh = mapFresh(size)) return fresh;  // page-aligned: enough for any alignment asked of operator new here
    }
    if (size == 0) size = 1;
    if (alignment <= alignof(std::max_align_t)) return std::malloc(size);
    void* aligned = nullptr;
#if TEMBRA_TEST_FRESH_PAGES
    if (posix_memalign(&aligned, alignment, size) != 0) return nullptr;
#else
    aligned = std::malloc(size);
#endif
    return aligned;
}

void release(void* pointer) noexcept {
    if (pointer == nullptr) return;
    if (armedDepth > 0) ++counted.frees;
    if (unmapFresh(pointer)) return;
    std::free(pointer);
}

void* allocateOrThrow(std::size_t size, std::size_t alignment) {
    void* pointer = allocate(size, alignment);
    if (pointer == nullptr) throw std::bad_alloc();
    return pointer;
}

constexpr std::size_t kPlain = alignof(std::max_align_t);

}  // namespace

void* operator new(std::size_t size) { return allocateOrThrow(size, kPlain); }
void* operator new[](std::size_t size) { return allocateOrThrow(size, kPlain); }
void* operator new(std::size_t size, const std::nothrow_t&) noexcept { return allocate(size, kPlain); }
void* operator new[](std::size_t size, const std::nothrow_t&) noexcept { return allocate(size, kPlain); }
void* operator new(std::size_t size, std::align_val_t alignment) { return allocateOrThrow(size, static_cast<std::size_t>(alignment)); }
void* operator new[](std::size_t size, std::align_val_t alignment) { return allocateOrThrow(size, static_cast<std::size_t>(alignment)); }
void* operator new(std::size_t size, std::align_val_t alignment, const std::nothrow_t&) noexcept { return allocate(size, static_cast<std::size_t>(alignment)); }
void* operator new[](std::size_t size, std::align_val_t alignment, const std::nothrow_t&) noexcept { return allocate(size, static_cast<std::size_t>(alignment)); }

void operator delete(void* pointer) noexcept { release(pointer); }
void operator delete[](void* pointer) noexcept { release(pointer); }
void operator delete(void* pointer, std::size_t) noexcept { release(pointer); }
void operator delete[](void* pointer, std::size_t) noexcept { release(pointer); }
void operator delete(void* pointer, const std::nothrow_t&) noexcept { release(pointer); }
void operator delete[](void* pointer, const std::nothrow_t&) noexcept { release(pointer); }
void operator delete(void* pointer, std::align_val_t) noexcept { release(pointer); }
void operator delete[](void* pointer, std::align_val_t) noexcept { release(pointer); }
void operator delete(void* pointer, std::size_t, std::align_val_t) noexcept { release(pointer); }
void operator delete[](void* pointer, std::size_t, std::align_val_t) noexcept { release(pointer); }
void operator delete(void* pointer, std::align_val_t, const std::nothrow_t&) noexcept { release(pointer); }
void operator delete[](void* pointer, std::align_val_t, const std::nothrow_t&) noexcept { release(pointer); }

namespace tembra::testfx {

AllocationCount AllocationCount::now() { return counted; }

NoAllocation::NoAllocation() { ++armedDepth; }
NoAllocation::~NoAllocation() { --armedDepth; }

FreshPages::FreshPages() {
    {
        // What an earlier scope's allocations left behind once they were freed can be used again.
        const TableLock lock;
        for (Mapping& mapping : table) {
            if (mapping.use == Use::Dead) mapping = Mapping{};
        }
    }
    scopeCount = 0;
    ++freshDepth;
}

FreshPages::~FreshPages() { --freshDepth; }

bool FreshPages::supported() { return TEMBRA_TEST_FRESH_PAGES != 0; }

uint32_t FreshPages::regions() const { return scopeCount; }

FreshPages::Region FreshPages::region(uint32_t index) const {
    Region region;
    if (index >= scopeCount) return region;
#if TEMBRA_TEST_FRESH_PAGES
    const TableLock lock;
    const Mapping& mapping = table[scopeSlots[index]];
    region.bytes = mapping.asked;
    region.pages = mapping.mapped / pageBytes();
    region.alive = mapping.use == Use::Alive;
    if (region.alive) region.touched = touchedPages(mapping.address, mapping.mapped);
#endif
    return region;
}

}  // namespace tembra::testfx
