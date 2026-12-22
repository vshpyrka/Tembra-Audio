#include "automation/automation_host.h"

#include <algorithm>
#include <cmath>
#include <utility>

namespace tembra::automation {

namespace {

/** The setting a header names. A volume or a pan has no effect and no parameter, whatever the header carries. */
uint64_t keyOf(const tembra_automation_curve& curve) {
    const bool effect = curve.kind == TEMBRA_AUTOMATION_EFFECT;
    return AutomationEntry::keyOf(curve.target, curve.kind, effect ? curve.effect : 0u, effect ? curve.param : 0u);
}

uint64_t keyOf(const AutomationCurve& curve) { return AutomationEntry::keyOf(curve.target(), curve.kind(), curve.effect(), curve.param()); }

/** The object of a validated curve, its header reduced to the setting it names. */
std::unique_ptr<AutomationCurve> make(const tembra_automation_curve& curve, const tembra_automation_point* points) {
    tembra_automation_curve header = curve;
    if (header.kind != TEMBRA_AUTOMATION_EFFECT) {
        header.effect = 0;
        header.param = 0;
    }
    return std::make_unique<AutomationCurve>(header, points);
}

bool inUnit(float value) { return value >= 0.0f && value <= 1.0f; }  // false for a value that is not a number

}  // namespace

AutomationHost::AutomationHost() = default;
AutomationHost::~AutomationHost() = default;

// --- The refusals (contracts/engine-c-abi-v13.md, the functions' table) ---------------------------------------------------

int32_t AutomationHost::validateHeader(const tembra_automation_curve& curve) {
    if (curve.target > kMasterTarget) return TEMBRA_ERR_ARGUMENT;
    if (curve.kind > TEMBRA_AUTOMATION_EFFECT) return TEMBRA_ERR_ARGUMENT;
    if (curve.law > TEMBRA_LAW_FADER) return TEMBRA_ERR_ARGUMENT;
    if (curve.kind == TEMBRA_AUTOMATION_PAN && curve.target == kMasterTarget) return TEMBRA_ERR_ARGUMENT;  // the master has no pan
    if (curve.kind == TEMBRA_AUTOMATION_EFFECT && curve.param >= TEMBRA_EFFECT_MAX_PARAMS) return TEMBRA_ERR_ARGUMENT;
    if (curve.point_count > TEMBRA_AUTOMATION_MAX_POINTS) return TEMBRA_ERR_ARGUMENT;
    return TEMBRA_OK;
}

int32_t AutomationHost::validatePoints(const tembra_automation_curve& curve, const tembra_automation_point* points) {
    if (points == nullptr) return TEMBRA_ERR_ARGUMENT;
    // The range a travel spans: numbers, and above zero where the law takes their ratio. The fader reads neither.
    if (curve.law != TEMBRA_LAW_FADER) {
        if (!std::isfinite(curve.low) || !std::isfinite(curve.high)) return TEMBRA_ERR_ARGUMENT;
        if (curve.law == TEMBRA_LAW_LOGARITHMIC && !(curve.low > 0.0f && curve.high > 0.0f)) return TEMBRA_ERR_ARGUMENT;
    }
    for (uint32_t i = 0; i < curve.point_count; ++i) {
        const tembra_automation_point& point = points[i];
        if (!std::isfinite(point.beats) || !std::isfinite(point.value) || !std::isfinite(point.travel)) return TEMBRA_ERR_ARGUMENT;
        if (!inUnit(point.travel) || !inUnit(point.bend_x) || !inUnit(point.bend_y)) return TEMBRA_ERR_ARGUMENT;
        if (i > 0 && point.beats < points[i - 1].beats) return TEMBRA_ERR_ARGUMENT;                                    // places go back
        if (i > 1 && point.beats == points[i - 1].beats && point.beats == points[i - 2].beats) return TEMBRA_ERR_ARGUMENT;  // two at a place are a sudden change, three are nothing
    }
    return TEMBRA_OK;
}

// --- Host -------------------------------------------------------------------------------------------------------------------

void AutomationHost::open(const std::atomic<uint32_t>* arrangementSerial) {
    std::lock_guard<std::mutex> lock(mutex_);
    arrangementSerial_ = arrangementSerial;
    live_.clear();
    retired_.clear();
    published_.store(0, std::memory_order_release);
    applied_.store(Applied{});
    // The empty table of this opening, numbered 0: what the callback finds is never a table of the session before.
    const uint32_t serial = arrangementSerial_ != nullptr ? arrangementSerial_->load(std::memory_order_acquire) : 0u;
    tables_.writeInPlace([serial](AutomationTable& table) {
        table.count = 0;
        table.serial = serial;
        table.sequence = 0;
        for (uint32_t t = 0; t < kTargets; ++t) {
            table.first[t] = 0;
            table.counts[t] = 0;
        }
    });
    open_.store(true, std::memory_order_release);
}

void AutomationHost::close() {
    std::lock_guard<std::mutex> lock(mutex_);
    open_.store(false, std::memory_order_release);
    // No callback can run and the renderer has dropped every follower: nothing reads a curve any more.
    live_.clear();
    retired_.clear();
    arrangementSerial_ = nullptr;
    published_.store(0, std::memory_order_release);
    applied_.store(Applied{});
}

int32_t AutomationHost::set(const tembra_automation_curve* curve, const tembra_automation_point* points) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!isOpen()) return TEMBRA_ERR_STATE;
    if (curve == nullptr) return TEMBRA_ERR_ARGUMENT;
    if (validateHeader(*curve) != TEMBRA_OK) return TEMBRA_ERR_ARGUMENT;
    const uint64_t key = keyOf(*curve);
    const auto at = std::lower_bound(live_.begin(), live_.end(), key, [](const std::unique_ptr<AutomationCurve>& held, uint64_t wanted) { return keyOf(*held) < wanted; });
    const bool held = at != live_.end() && keyOf(**at) == key;
    if (curve->point_count == 0) {
        // No points: the setting has no curve from here on. One that had none changes nothing and publishes nothing.
        if (!held) return TEMBRA_OK;
        retireLocked(std::move(*at));
        live_.erase(at);
    } else {
        if (validatePoints(*curve, points) != TEMBRA_OK) return TEMBRA_ERR_ARGUMENT;
        if (!held && live_.size() >= kMaxCurves) return TEMBRA_ERR_ARGUMENT;  // the table is full
        std::unique_ptr<AutomationCurve> made = make(*curve, points);
        if (held) {
            retireLocked(std::move(*at));
            *at = std::move(made);
        } else {
            live_.insert(at, std::move(made));
        }
    }
    publishLocked(false);
    sweepLocked();
    return TEMBRA_OK;
}

int32_t AutomationHost::replace(const tembra_automation_curve* curves, uint32_t count, const tembra_automation_point* points, bool withNextArrangement) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!isOpen()) return TEMBRA_ERR_STATE;
    if (count > kMaxCurves) return TEMBRA_ERR_ARGUMENT;
    if (count != 0 && curves == nullptr) return TEMBRA_ERR_ARGUMENT;
    // Everything is checked before anything is made: a refusal leaves the table as it was.
    size_t offset = 0;
    for (uint32_t i = 0; i < count; ++i) {
        if (validateHeader(curves[i]) != TEMBRA_OK) return TEMBRA_ERR_ARGUMENT;
        if (curves[i].point_count == 0) continue;  // no points: no curve
        if (points == nullptr || validatePoints(curves[i], points + offset) != TEMBRA_OK) return TEMBRA_ERR_ARGUMENT;
        offset += curves[i].point_count;
    }
    std::vector<std::unique_ptr<AutomationCurve>> made;
    made.reserve(count);
    offset = 0;
    for (uint32_t i = 0; i < count; ++i) {
        if (curves[i].point_count == 0) continue;
        made.push_back(make(curves[i], points + offset));
        offset += curves[i].point_count;
    }
    // By setting, in the order given where two name the same one: of those the later stands.
    std::stable_sort(made.begin(), made.end(), [](const std::unique_ptr<AutomationCurve>& a, const std::unique_ptr<AutomationCurve>& b) { return keyOf(*a) < keyOf(*b); });
    std::vector<std::unique_ptr<AutomationCurve>> kept;
    kept.reserve(made.size());
    for (size_t i = 0; i < made.size(); ++i) {
        if (i + 1 < made.size() && keyOf(*made[i + 1]) == keyOf(*made[i])) continue;
        kept.push_back(std::move(made[i]));
    }
    for (std::unique_ptr<AutomationCurve>& old : live_) retireLocked(std::move(old));
    live_ = std::move(kept);
    publishLocked(withNextArrangement);
    sweepLocked();
    return TEMBRA_OK;
}

void AutomationHost::publishLocked(bool withNextArrangement) {
    const uint32_t current = arrangementSerial_ != nullptr ? arrangementSerial_->load(std::memory_order_acquire) : 0u;
    const uint32_t serial = current + (withNextArrangement ? 1u : 0u);
    const uint32_t sequence = published_.load(std::memory_order_relaxed) + 1;
    const std::vector<std::unique_ptr<AutomationCurve>>& live = live_;
    tables_.writeInPlace([&live, serial, sequence](AutomationTable& table) {
        table.count = static_cast<uint32_t>(live.size());
        table.serial = serial;
        table.sequence = sequence;
        for (uint32_t t = 0; t < kTargets; ++t) {
            table.first[t] = 0;
            table.counts[t] = 0;
        }
        for (uint32_t i = 0; i < table.count; ++i) {
            const AutomationCurve& curve = *live[i];
            AutomationEntry& entry = table.entries[i];
            entry.word = 0;
            entry.effect = curve.effect();
            entry.target = static_cast<uint8_t>(curve.target());
            entry.kind = static_cast<uint8_t>(curve.kind());
            entry.param = static_cast<uint8_t>(curve.param());
            entry.reserved = 0;
            entry.curve = &curve;
            if (table.counts[entry.target]++ == 0) table.first[entry.target] = static_cast<uint16_t>(i);
        }
    });
    // The curves retired for this table carry its number: they wait until the callback has taken it.
    const uint64_t block = blocks_.load(std::memory_order_acquire);
    for (Retired& retired : retired_) {
        if (retired.sequence == 0) {
            retired.sequence = sequence;
            retired.block = block;
        }
    }
    published_.store(sequence, std::memory_order_release);
}

void AutomationHost::retireLocked(std::unique_ptr<AutomationCurve> curve) {
    Retired retired;
    retired.curve = std::move(curve);
    retired_.push_back(std::move(retired));  // numbered by the publish that follows
}

void AutomationHost::sweepLocked() {
    const uint32_t applied = applied_.load().sequence;
    const uint64_t blocks = blocks_.load(std::memory_order_acquire);
    retired_.erase(std::remove_if(retired_.begin(), retired_.end(),
                                  [applied, blocks](const Retired& retired) { return applied >= retired.sequence && blocks >= retired.block + kRetireBlocks; }),
                   retired_.end());
}

void AutomationHost::sweep() {
    std::lock_guard<std::mutex> lock(mutex_);
    sweepLocked();
}

uint32_t AutomationHost::liveCurves() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return static_cast<uint32_t>(live_.size());
}

uint32_t AutomationHost::retiredCurves() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return static_cast<uint32_t>(retired_.size());
}

// --- Any thread ---------------------------------------------------------------------------------------------------------------

void AutomationHost::read(tembra_automation_state& out) const {
    out = tembra_automation_state{};
    if (!isOpen()) return;
    const Applied applied = applied_.load();
    out.published = published_.load(std::memory_order_acquire);
    out.applied = applied.sequence;
    out.curves = applied.curves;
}

}  // namespace tembra::automation
