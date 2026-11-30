// Tembra Audio engine: the performance-hint session of the audio callback's thread. See callback_hint.h.
#include "platform/android/callback_hint.h"

#include <cstddef>

#include <dlfcn.h>

namespace tembra {
namespace {

// The NDK's <android/performance_hint.h>, API 33: looked up by name so that the library loads on older systems.
struct HintApi {
    void* (*getManager)() = nullptr;
    void* (*createSession)(void* manager, const int32_t* threadIds, size_t size, int64_t targetNanos) = nullptr;
    int (*reportActual)(void* session, int64_t actualNanos) = nullptr;
    void (*closeSession)(void* session) = nullptr;
    int64_t (*preferredUpdateRate)(void* manager) = nullptr;

    bool complete() const { return getManager != nullptr && createSession != nullptr && reportActual != nullptr && closeSession != nullptr; }
};

const HintApi& hintApi() {
    static const HintApi api = [] {
        HintApi found;
        void* library = dlopen("libandroid.so", RTLD_NOW);
        if (library == nullptr) return found;
        found.getManager = reinterpret_cast<decltype(found.getManager)>(dlsym(library, "APerformanceHint_getManager"));
        found.createSession = reinterpret_cast<decltype(found.createSession)>(dlsym(library, "APerformanceHint_createSession"));
        found.reportActual = reinterpret_cast<decltype(found.reportActual)>(dlsym(library, "APerformanceHint_reportActualWorkDuration"));
        found.closeSession = reinterpret_cast<decltype(found.closeSession)>(dlsym(library, "APerformanceHint_closeSession"));
        found.preferredUpdateRate =
            reinterpret_cast<decltype(found.preferredUpdateRate)>(dlsym(library, "APerformanceHint_getPreferredUpdateRateNanos"));
        return found;
    }();
    return api;
}

}  // namespace

CallbackHint::~CallbackHint() { close(); }

bool CallbackHint::available() {
    const HintApi& api = hintApi();
    return api.complete() && api.getManager() != nullptr;
}

int64_t CallbackHint::preferredUpdateNanos() {
    const HintApi& api = hintApi();
    if (!api.complete() || api.preferredUpdateRate == nullptr) return 0;
    void* manager = api.getManager();
    if (manager == nullptr) return 0;
    const int64_t nanos = api.preferredUpdateRate(manager);
    return nanos > 0 ? nanos : 0;
}

bool CallbackHint::open(int32_t tid, int64_t targetNanos) {
    close();
    const HintApi& api = hintApi();
    if (!api.complete() || targetNanos <= 0) return false;
    void* manager = api.getManager();
    if (manager == nullptr) return false;
    void* session = api.createSession(manager, &tid, 1, targetNanos);
    if (session == nullptr) return false;
    session_.store(session, std::memory_order_release);
    return true;
}

void CallbackHint::report(int64_t actualNanos) {
    void* session = session_.load(std::memory_order_acquire);
    if (session == nullptr || actualNanos <= 0) return;
    hintApi().reportActual(session, actualNanos);
}

void CallbackHint::close() {
    void* session = session_.exchange(nullptr, std::memory_order_acq_rel);
    if (session != nullptr) hintApi().closeSession(session);
}

}  // namespace tembra
