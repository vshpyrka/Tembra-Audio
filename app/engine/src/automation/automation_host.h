// The host's side of automation (feature 015; research R9, R13; contracts/engine-c-abi-v13.md "Constants and functions
// added", "Engine structures"): which curve each setting has, every refusal of the contract, the table built from
// them and published through a TripleBuffer, the curves that left a table and wait to be freed, and the state record
// tembra_automation_read copies. It lives as long as the engine and is open exactly while a transport is.
//
// Three kinds of caller:
//  - The host's calls (open, close, set, replace, sweep): any thread but the callback, one at a time behind the
//    host's own mutex, which the callback never takes and which is never held across anything that waits. They
//    allocate and free, so they live in automation_host.cpp, which is not a real-time unit.
//  - The read: any thread, wait-free (an atomic and a seqlock).
//  - The audio callback (latest, applied, endBlock, all inline here): one triple-buffer read a block, one seqlock
//    store when it takes a table, one atomic store when a block ends. No lock, no allocation.
//
// Freeing: a curve that the newest table no longer names is retired with that table's number. It is freed by a later
// host call once two things hold: the callback has taken that table or a later one (it then follows the curve
// nowhere: taking a table replaces every pointer it held), and two render blocks have ended since the table was
// published. The first matters for a table that waits for its arrangement (with_next_arrangement): until the callback
// takes it, the old curves still play. The callback never frees.
#ifndef TEMBRA_AUTOMATION_AUTOMATION_HOST_H
#define TEMBRA_AUTOMATION_AUTOMATION_HOST_H

#include <atomic>
#include <cstdint>
#include <memory>
#include <mutex>
#include <vector>

#include "automation/automation_curve.h"
#include "automation/automation_table.h"
#include "metronome/triple_buffer.h"
#include "tembra_engine.h"
#include "tuner/seqlock.h"

namespace tembra::automation {

class AutomationHost {
public:
    /** Render blocks that must have ended before a retired curve is freed. */
    static constexpr uint64_t kRetireBlocks = 2;

    AutomationHost();
    ~AutomationHost();

    AutomationHost(const AutomationHost&) = delete;
    AutomationHost& operator=(const AutomationHost&) = delete;

    // --- Host, any thread but the callback ------------------------------------------------------------------------------

    /**
     * The transport opened, and the callback cannot run yet: no curve, an empty table, the state at zero.
     * [arrangementSerial] is the renderer's count of the arrangements published, which a table is stamped with (null:
     * every table is stamped 0, for a host without a renderer).
     */
    void open(const std::atomic<uint32_t>* arrangementSerial);

    /** The transport closed, and no callback can run: every curve is freed, the table is empty, the read gives zeros. */
    void close();

    /**
     * tembra_automation_set: sets, replaces or (point_count 0) removes the curve of one setting and publishes the
     * table. TEMBRA_ERR_STATE while closed; TEMBRA_ERR_ARGUMENT, with nothing changed, as the contract's table says.
     */
    int32_t set(const tembra_automation_curve* curve, const tembra_automation_point* points);

    /**
     * tembra_automation_replace: every curve at once, [points] holding theirs one after another. The same refusals,
     * for the whole call. With [withNextArrangement] the table is stamped with the serial of the arrangement that is
     * published next, and the callback applies it with that arrangement (rule 1).
     */
    int32_t replace(const tembra_automation_curve* curves, uint32_t count, const tembra_automation_point* points, bool withNextArrangement);

    /** Frees the retired curves the callback has let go (set and replace do it too). */
    void sweep();

    /** The curves the published table names. */
    uint32_t liveCurves() const;
    /** Curves that left the table and whose memory still waits. */
    uint32_t retiredCurves() const;

    /** TEMBRA_OK, or TEMBRA_ERR_ARGUMENT for a header the contract refuses. Pure. */
    static int32_t validateHeader(const tembra_automation_curve& curve);
    /** TEMBRA_OK, or TEMBRA_ERR_ARGUMENT for a range or for points the contract refuses; [curve] has at least one point. Pure. */
    static int32_t validatePoints(const tembra_automation_curve& curve, const tembra_automation_point* points);

    // --- Any thread, wait-free --------------------------------------------------------------------------------------------

    bool isOpen() const { return open_.load(std::memory_order_acquire); }

    /** tembra_automation_read: the tables published and applied and the applied one's entries; zeros while closed. */
    void read(tembra_automation_state& out) const;

    // --- The audio callback -----------------------------------------------------------------------------------------------

    /** The newest table: the one triple-buffer read of a render block. It stays as it is until the next call. */
    const AutomationTable& latest() { return tables_.latest(); }

    /** The callback follows table [sequence] with [curves] entries from here on and holds no pointer of an older one. */
    void applied(uint32_t sequence, uint32_t curves) { applied_.store(Applied{sequence, curves}); }

    /** A render block ended (the clock of the retire rule). */
    void endBlock() { blocks_.store(blocks_.load(std::memory_order_relaxed) + 1, std::memory_order_release); }

private:
    struct Applied {
        uint32_t sequence = 0;
        uint32_t curves = 0;
    };

    struct Retired {
        std::unique_ptr<AutomationCurve> curve;
        uint32_t sequence = 0;  // the first table without it
        uint64_t block = 0;     // the blocks that had ended when that table was published
    };

    void publishLocked(bool withNextArrangement);
    void retireLocked(std::unique_ptr<AutomationCurve> curve);
    void sweepLocked();

    mutable std::mutex mutex_;  // host threads only
    std::atomic<bool> open_{false};
    std::atomic<uint32_t> published_{0};
    std::atomic<uint64_t> blocks_{0};
    Seqlock<Applied> applied_;  // callback to host
    TripleBuffer<AutomationTable> tables_;

    // Under mutex_.
    const std::atomic<uint32_t>* arrangementSerial_ = nullptr;
    std::vector<std::unique_ptr<AutomationCurve>> live_;  // sorted by setting, as the table's entries are
    std::vector<Retired> retired_;
};

}  // namespace tembra::automation

#endif  // TEMBRA_AUTOMATION_AUTOMATION_HOST_H
