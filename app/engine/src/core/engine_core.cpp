#include "core/engine_core.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>

#include "drums/drum_table.h"
#include "effects/flush_denormals.h"
#include "metronome/click_synth.h"
#include "metronome/custom_sound_loader.h"
#include "timeline/audio_decoder.h"
#include "timeline/prime_plan.h"

#include "platform/null_audio_device.h"
#include "platform/synthetic_audio_device.h"

#if defined(__ANDROID__)
#include "platform/android/oboe_audio_device.h"
#elif defined(__APPLE__)
#include <TargetConditionals.h>
#if TARGET_OS_IPHONE
#include "platform/apple/remote_io_audio_device.h"
#endif
#endif

namespace tembra {

namespace {

/** Oboe on Android, RemoteIO on iOS, a silent device on the macOS host where the tests run (research R3). */
std::unique_ptr<AudioDevice> makePlatformDevice() {
#if defined(__ANDROID__)
    return std::make_unique<OboeAudioDevice>();
#elif defined(__APPLE__) && TARGET_OS_IPHONE
    return std::make_unique<RemoteIoAudioDevice>();
#else
    return std::make_unique<NullAudioDevice>();
#endif
}

}  // namespace

EngineCore& EngineCore::instance() {
    static EngineCore engine;
    return engine;
}

EngineCore::EngineCore() : platformDevice_(makePlatformDevice()) { telemetryDevice_.store(platformDevice_.get()); }

void EngineCore::defaultConfig(tembra_tuner_config& out) {
    out.window_frames = 4096;
    out.hop_frames = 1024;
    out.min_hz = 50.0f;
    out.max_hz = 1400.0f;
    out.clarity_threshold = 0.5f;
    out.peak_ratio = 0.9f;
    out.median_size = 5;
    out.watchdog_seconds = 5.0f;
}

// --- Capture ---------------------------------------------------------------------------------------------------

int32_t EngineCore::startListening(const tembra_tuner_config& config) {
    if (!TunerAnalyzer::validate(config)) return TEMBRA_ERR_ARGUMENT;
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_IDLE) return TEMBRA_ERR_STATE;
    return beginCapture(config, *platformDevice_, false);
}

int32_t EngineCore::startTestSignal(const tembra_tuner_config& config, const tembra_test_signal& signal) {
    if (!TunerAnalyzer::validate(config)) return TEMBRA_ERR_ARGUMENT;
    if (!(signal.frequency_hz >= 20.0 && signal.frequency_hz <= 20000.0)) return TEMBRA_ERR_ARGUMENT;
    if (!(signal.amplitude > 0.0f && signal.amplitude <= 1.0f)) return TEMBRA_ERR_ARGUMENT;
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_IDLE) return TEMBRA_ERR_STATE;
    syntheticDevice_ = std::make_unique<SyntheticAudioDevice>(signal);
    const int32_t result = beginCapture(config, *syntheticDevice_, true);
    if (result != TEMBRA_OK) syntheticDevice_.reset();
    return result;
}

int32_t EngineCore::beginCapture(const tembra_tuner_config& config, AudioDevice& device, bool synthetic) {
    // A thread left over from a watchdog or device-loss stop is joined before anything new starts.
    running_.store(false);
    if (analysisThread_.joinable()) analysisThread_.join();
    callbackAnalyzer_.store(nullptr, std::memory_order_release);

    const int32_t opened = device.openInput(kPreferredRate, &EngineCore::onInput, this);
    if (opened != TEMBRA_OK) {
        device.close();
        return opened;
    }
    auto analyzer = std::make_shared<TunerAnalyzer>(config, device.sampleRate(), synthetic, gateDb_);
    std::atomic_store(&analyzer_, analyzer);
    activeInput_ = &device;
    callbackRate_.store(device.sampleRate(), std::memory_order_relaxed);
    health_.streamOpened(device.realtime());
    callbackAnalyzer_.store(analyzer.get(), std::memory_order_release);
    running_.store(true);
    state_.store(TEMBRA_AUDIO_LISTENING, std::memory_order_release);
    analysisThread_ = std::thread([this] { analysisLoop(); });
    return TEMBRA_OK;
}

void EngineCore::onInput(void* context, const float* mono, uint32_t frames) {
    auto* engine = static_cast<EngineCore*>(context);
    const uint64_t started = AudioHealth::nowMicros();
    TunerAnalyzer* analyzer = engine->callbackAnalyzer_.load(std::memory_order_acquire);
    if (analyzer != nullptr) analyzer->push(mono, frames);
    engine->health_.record(started, AudioHealth::nowMicros(), frames, engine->callbackRate_.load(std::memory_order_relaxed));
}

void EngineCore::analysisLoop() {
    while (running_.load(std::memory_order_acquire)) {
        TunerAnalyzer* analyzer = callbackAnalyzer_.load(std::memory_order_acquire);
        if (analyzer == nullptr) break;
        if (!analyzer->analyseAvailable()) {
            std::this_thread::sleep_for(std::chrono::milliseconds(kIdleSleepMillis));
        }
        const bool watchdog = analyzer->watchdogExpired(TunerAnalyzer::nowNanos());
        const bool lost = activeInput_ != nullptr && activeInput_->deviceLost();
        if (watchdog || lost) {
            finishCaptureFromThread();
            break;
        }
    }
}

void EngineCore::finishCaptureFromThread() {
    running_.store(false);
    // If a host command holds the lock it is already stopping us; it will close and clean up.
    if (!commands_.try_lock()) return;
    if (state() == TEMBRA_AUDIO_LISTENING) {
        if (activeInput_ != nullptr) activeInput_->close();
        health_.streamClosed();
        callbackAnalyzer_.store(nullptr, std::memory_order_release);
        auto analyzer = std::atomic_load(&analyzer_);
        if (analyzer) analyzer->publishResting();
        state_.store(TEMBRA_AUDIO_IDLE, std::memory_order_release);
    }
    commands_.unlock();
}

void EngineCore::stopListening() {
    std::lock_guard<std::mutex> lock(commands_);
    stopListeningLocked();
}

void EngineCore::stopListeningLocked() {
    running_.store(false);
    if (analysisThread_.joinable()) analysisThread_.join();
    if (state() == TEMBRA_AUDIO_LISTENING) {
        if (activeInput_ != nullptr) activeInput_->close();
        health_.streamClosed();
        state_.store(TEMBRA_AUDIO_IDLE, std::memory_order_release);
    }
    callbackAnalyzer_.store(nullptr, std::memory_order_release);
    auto analyzer = std::atomic_load(&analyzer_);
    if (analyzer) analyzer->publishResting();
    activeInput_ = nullptr;
    syntheticDevice_.reset();
}

int32_t EngineCore::setGate(bool enabled, float openDb) {
    std::lock_guard<std::mutex> lock(commands_);
    gateDb_ = enabled ? openDb : TunerAnalyzer::kGateOff;
    auto analyzer = std::atomic_load(&analyzer_);
    if (analyzer) analyzer->setGate(gateDb_);
    return TEMBRA_OK;
}

void EngineCore::read(tembra_pitch_reading& out) const {
    auto analyzer = std::atomic_load(&analyzer_);
    if (analyzer) {
        analyzer->read(out);
    } else {
        std::memset(&out, 0, sizeof(out));
        out.input_level_db = TunerAnalyzer::kLevelFloorDb;
        out.gate_open = 1;
    }
    out.state = state();
}

// --- Tones and samples (spec FR-018 to FR-021, research R4, R5) ----------------------------------------------------

int32_t EngineCore::ensureOutputOpen() {
    if (outputOpen_) return TEMBRA_OK;
    const int32_t opened = platformDevice_->openOutput(kPreferredRate, &EngineCore::onRender, this);
    if (opened != TEMBRA_OK) {
        platformDevice_->close();
        return opened;
    }
    const uint32_t rate = platformDevice_->sampleRate();
    generator_ = std::make_unique<ToneGenerator>(rate);
    player_ = std::make_unique<SamplePlayer>(rate);
    if (scratch_.size() < kScratchFrames * 2) scratch_.assign(kScratchFrames * 2, 0.0f);
    callbackRate_.store(rate, std::memory_order_relaxed);
    health_.streamOpened(platformDevice_->realtime());
    onOutputOpened(rate);
    callbackGenerator_.store(generator_.get(), std::memory_order_release);
    callbackPlayer_.store(player_.get(), std::memory_order_release);
    callbackMetronome_.store(metronome_.get(), std::memory_order_release);
    outputOpen_ = true;
    return TEMBRA_OK;
}

void EngineCore::onOutputOpened(uint32_t rate) {
    // The callback does not see the metronome yet, so the click tables may be rewritten here (research R3: the stream
    // rate is stable for the session, so this renders once per rate, not once per open).
    if (builtInRate_ != rate) {
        for (size_t i = 0; i < kBuiltInSounds; ++i) {
            const auto sound = static_cast<tembra_click_sound>(i);
            builtIns_[i].sub = ClickSynth::render(sound, TEMBRA_CLICK_SUB, rate);
            builtIns_[i].click = ClickSynth::render(sound, TEMBRA_CLICK_CLICK, rate);
            builtIns_[i].accent = ClickSynth::render(sound, TEMBRA_CLICK_ACCENT, rate);
        }
        builtInRate_ = rate;
    }
    if (custom_ && customRate_ != rate) {
        // Re-prepare the custom sound from the app's copy at the new rate (research R4); a vanished copy falls back.
        auto set = std::make_unique<ClickSet>();
        tembra_custom_sound_info info{};
        if (CustomSoundLoader::load(customPath_.c_str(), rate, &info, set.get()) == TEMBRA_OK) {
            custom_ = std::move(set);
            customInfo_ = info;
            customRate_ = rate;
        } else {
            custom_.reset();
            customPath_.clear();
            customRate_ = 0;
            if (selectedSound_ == TEMBRA_SOUND_CUSTOM) selectedSound_ = TEMBRA_SOUND_CLASSIC_WOOD;
        }
    }
    if (!metronome_ || metronome_->sampleRate() != rate) {
        if (metronome_) retiredRenderers_.push_back(std::move(metronome_));
        metronome_ = std::make_unique<MetronomeRenderer>(rate);
    }
    metronome_->setGrid(grid_);
    metronome_->setSet(selectedSetLocked());
    telemetryMetronome_.store(metronome_.get(), std::memory_order_release);
}

void EngineCore::closeOutputLocked() {
    callbackGenerator_.store(nullptr, std::memory_order_release);
    callbackPlayer_.store(nullptr, std::memory_order_release);
    callbackMetronome_.store(nullptr, std::memory_order_release);
    callbackTransport_.store(nullptr, std::memory_order_release);
    platformDevice_->close();  // returns after the last callback
    health_.streamClosed();
    outputOpen_ = false;
    playingHandle_ = -1;
    if (metronome_) metronome_->silence();
    sweepRetiredLocked(true);
}

int32_t EngineCore::startTone(double frequencyHz, uint32_t durationMs) {
    if (!(frequencyHz >= 20.0 && frequencyHz <= 20000.0)) return TEMBRA_ERR_ARGUMENT;
    std::lock_guard<std::mutex> lock(commands_);
    if (state() == TEMBRA_AUDIO_LISTENING || state() == TEMBRA_AUDIO_METRONOME || state() == TEMBRA_AUDIO_TRANSPORT) return TEMBRA_ERR_STATE;
    const int32_t opened = ensureOutputOpen();
    if (opened != TEMBRA_OK) return opened;
    if (player_->isActive()) player_->stop();
    if (metronome_->isActive()) metronome_->stop();  // a preview click gives way
    generator_->start(frequencyHz, durationMs);  // a running tone at this frequency is only re-armed
    playingHandle_ = -1;
    state_.store(TEMBRA_AUDIO_TONE, std::memory_order_release);
    return TEMBRA_OK;
}

int32_t EngineCore::loadSample(const uint8_t* bytes, uint32_t length) {
    if (bytes == nullptr || length == 0) return TEMBRA_ERR_ARGUMENT;
    auto decoded = WavDecoder::decode(bytes, length);
    if (!decoded.has_value()) return TEMBRA_ERR_DECODE;
    std::lock_guard<std::mutex> lock(samples_);
    for (size_t i = 0; i < sampleTable_.size(); ++i) {
        if (!sampleTable_[i]) {
            sampleTable_[i] = std::make_unique<DecodedSample>(std::move(*decoded));
            return static_cast<int32_t>(i);
        }
    }
    sampleTable_.push_back(std::make_unique<DecodedSample>(std::move(*decoded)));
    return static_cast<int32_t>(sampleTable_.size() - 1);
}

int32_t EngineCore::playSample(int32_t handle, bool loop) {
    std::lock_guard<std::mutex> lock(commands_);
    if (state() == TEMBRA_AUDIO_LISTENING || state() == TEMBRA_AUDIO_METRONOME || state() == TEMBRA_AUDIO_TRANSPORT) return TEMBRA_ERR_STATE;
    const DecodedSample* sample = nullptr;
    {
        std::lock_guard<std::mutex> samplesLock(samples_);
        if (handle < 0 || static_cast<size_t>(handle) >= sampleTable_.size() || !sampleTable_[static_cast<size_t>(handle)]) return TEMBRA_ERR_ARGUMENT;
        sample = sampleTable_[static_cast<size_t>(handle)].get();
    }
    const int32_t opened = ensureOutputOpen();
    if (opened != TEMBRA_OK) return opened;
    if (generator_->isActive()) generator_->stop();
    if (metronome_->isActive()) metronome_->stop();
    player_->play(*sample, loop);
    playingHandle_ = handle;
    state_.store(TEMBRA_AUDIO_TONE, std::memory_order_release);
    return TEMBRA_OK;
}

void EngineCore::unloadSample(int32_t handle) {
    std::lock_guard<std::mutex> lock(commands_);
    if (state() == TEMBRA_AUDIO_TONE && playingHandle_ == handle) return;  // never while it plays: stop first
    std::lock_guard<std::mutex> samplesLock(samples_);
    if (handle < 0 || static_cast<size_t>(handle) >= sampleTable_.size()) return;
    sampleTable_[static_cast<size_t>(handle)].reset();
}

void EngineCore::waitForRelease() {
    // The callback applies the 5 ms release; give it a moment before the stream closes so a stop never clicks.
    const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(kReleaseWaitMillis);
    while (std::chrono::steady_clock::now() < deadline) {
        const bool active = (generator_ && generator_->isActive()) || (player_ && player_->isActive()) ||
                            (metronome_ && metronome_->isActive()) || (transport_ && transport_->readersActive());
        if (!active) return;
        std::this_thread::sleep_for(std::chrono::milliseconds(2));
    }
}

void EngineCore::stopTone() {
    std::lock_guard<std::mutex> lock(commands_);
    // The metronome and the transport are stopped by their own stop and close only.
    if (state() == TEMBRA_AUDIO_METRONOME || state() == TEMBRA_AUDIO_TRANSPORT) return;
    stopToneLocked();
}

void EngineCore::stopToneLocked() {
    if (!outputOpen_) return;
    if (generator_) generator_->stop();
    if (player_) player_->stop();
    if (metronome_ && metronome_->isActive()) metronome_->stop();  // a preview click
    waitForRelease();
    closeOutputLocked();
    if (state() == TEMBRA_AUDIO_TONE) state_.store(TEMBRA_AUDIO_IDLE, std::memory_order_release);
}

void EngineCore::onCapture(void* context, const float* interleaved, uint32_t channels, uint32_t frames, uint32_t shortFrames) {
    // Audio thread, immediately before onRender of the same device callback (research R2, R3): remember the block.
    auto* engine = static_cast<EngineCore*>(context);
    engine->inputBlock_ = interleaved;
    engine->inputBlockChannels_ = channels;
    engine->inputBlockFrames_ = frames;
    engine->inputBlockShort_ = shortFrames;
}

void EngineCore::onRender(void* context, float* interleavedStereo, uint32_t frames) {
    // Flush-to-zero around the whole render (feature 013, research R13): a ring that dies away never costs the
    // callback a denormal's hundredfold multiply. The register is the thread's again when the scope ends.
    const fx::FlushDenormals flushDenormals;
    auto* engine = static_cast<EngineCore*>(context);
    const uint64_t started = AudioHealth::nowMicros();
    engine->render(interleavedStereo, frames);
    engine->health_.record(started, AudioHealth::nowMicros(), frames, engine->callbackRate_.load(std::memory_order_relaxed));
}

bool EngineCore::readAudioHealth(tembra_audio_health& out) {
    // Host thread: the platform stream's own xrun counter is sampled here, never on the callback (Oboe's rule).
    AudioDevice* device = telemetryDevice_.load(std::memory_order_acquire);
    if (device != nullptr) health_.setXruns(device->xrunCount());
    TransportRenderer* transport = telemetryTransport_.load(std::memory_order_acquire);
    if (transport != nullptr && state() == TEMBRA_AUDIO_TRANSPORT) {
        health_.setTransportCounters(transport->starvation(), transport->clipsActive());
        health_.setMixCounters(transport->masterClips(), transport->brokenOutput());  // features 012 and 013, revisions 8 and 9
        health_.setDrumCounters(transport->lateHits(), transport->inexactPassages(), transport->drumVoicesMax());  // feature 014, revision 12
        health_.setAutomationCounters(transport->automationLate(), transport->automationCurvesMax());  // feature 015, revision 13
    } else {
        health_.setTransportCounters(0, 0);
        health_.setMixCounters(0);
        health_.setDrumCounters(0, 0, 0);
        health_.setAutomationCounters(0, 0);
    }
    // Feature 010: the capture counters, off the callback; the source outlives the arm so a stopped take still reports.
    // The command mutex guards the source, and it is tried, never waited for (feature 013): the app reads the health
    // on its main thread once a second in every build (the session's overload watch), and a read that falls while a
    // command holds the mutex (record-stop's drain, play's prime, an open or a close of the transport) keeps the
    // capture counters of the reading before instead of stalling that thread.
    {
        std::unique_lock<std::mutex> lock(commands_, std::try_to_lock);
        if (lock.owns_lock()) {
            if (capture_ && state() == TEMBRA_AUDIO_TRANSPORT) {
                health_.setCaptureCounters(capture_->inputOverruns(), capture_->recordBacklogMax(), device != nullptr ? device->inputXruns() : 0u);
            } else {
                health_.setCaptureCounters(0, 0, 0);
            }
        }
    }
    return health_.read(out);
}

void EngineCore::render(float* out, uint32_t frames) {
    // Audio thread (Constitution I). The transport, when open, is the whole mix (it renders the click itself) and,
    // since feature 010, receives the input block the device read for this callback with the streams' generations.
    TransportRenderer* transport = callbackTransport_.load(std::memory_order_acquire);
    if (transport != nullptr) {
        InputBlock input;
        input.interleaved = inputBlock_;
        input.channels = inputBlockChannels_;
        input.frames = inputBlockFrames_;
        input.shortFrames = inputBlockShort_;
        const AudioDevice* device = telemetryDevice_.load(std::memory_order_acquire);
        if (device != nullptr) {
            input.inputGeneration = device->inputGeneration();
            input.outputGeneration = device->outputGeneration();
        }
        inputBlock_ = nullptr;
        inputBlockFrames_ = 0;
        transport->render(out, frames, input);
        return;
    }
    // Otherwise render the active sources, sum them, and report idle when all have finished.
    // The state is read before the sources: a start publishes its sources and only then sets TONE, so a block that
    // began in TONE sees that start's sources. A block that began before it (the first callbacks of a stream the start
    // just opened) may hold sources from before the start; it never reports idle, the next block does if it must.
    const bool toneAtStart = state() == TEMBRA_AUDIO_TONE;
    ToneGenerator* generator = callbackGenerator_.load(std::memory_order_acquire);
    SamplePlayer* player = callbackPlayer_.load(std::memory_order_acquire);
    MetronomeRenderer* metronome = callbackMetronome_.load(std::memory_order_acquire);
    const bool generatorActive = generator != nullptr && generator->isActive();
    const bool playerActive = player != nullptr && player->isActive();
    const bool metronomeActive = metronome != nullptr && metronome->isActive();
    if (generatorActive) {
        generator->render(out, frames);
    } else {
        for (uint32_t i = 0; i < frames * 2; ++i) out[i] = 0.0f;
    }
    if (playerActive) {
        if (generatorActive && frames * 2 <= scratch_.size()) {
            player->render(scratch_.data(), frames);
            for (uint32_t i = 0; i < frames * 2; ++i) out[i] += scratch_[i];
        } else if (!generatorActive) {
            player->render(out, frames);
        }
    }
    if (metronomeActive) {
        if (!generatorActive && !playerActive) {
            metronome->render(out, frames);
        } else {
            // Summed through the pre-allocated scratch in bounded chunks (the renderer overwrites what it is given).
            for (uint32_t done = 0; done < frames;) {
                const uint32_t chunk = std::min<uint32_t>(frames - done, static_cast<uint32_t>(scratch_.size() / 2));
                metronome->render(scratch_.data(), chunk);
                for (uint32_t i = 0; i < chunk * 2; ++i) out[done * 2 + i] += scratch_[i];
                done += chunk;
            }
        }
    }
    // Re-check after rendering: a one shot that finished inside this block reports idle now, not a block later.
    const bool stillActive = (generator != nullptr && generator->isActive()) || (player != nullptr && player->isActive()) ||
                             (metronome != nullptr && metronome->isActive());
    if (toneAtStart && !stillActive) {
        // Only TONE becomes IDLE: a state the control thread set meanwhile (a metronome start) is left alone.
        uint32_t expected = TEMBRA_AUDIO_TONE;
        state_.compare_exchange_strong(expected, TEMBRA_AUDIO_IDLE, std::memory_order_acq_rel, std::memory_order_acquire);
    }
}

// --- Metronome (research R1-R5, R7; data-model.md §6) -----------------------------------------------------------

const ClickSet* EngineCore::selectedSetLocked() const {
    if (selectedSound_ == TEMBRA_SOUND_CUSTOM && custom_) return custom_.get();
    const uint32_t index = selectedSound_ < kBuiltInSounds ? selectedSound_ : TEMBRA_SOUND_CLASSIC_WOOD;
    return &builtIns_[index];
}

int32_t EngineCore::setGrid(const tembra_metronome_grid& grid) {
    if (!MetronomeGrid::validate(grid)) return TEMBRA_ERR_ARGUMENT;
    std::lock_guard<std::mutex> lock(commands_);
    grid_ = MetronomeGrid::from(grid);
    if (metronome_) metronome_->setGrid(grid_);
    return TEMBRA_OK;
}

int32_t EngineCore::selectSound(uint32_t sound) {
    if (sound > TEMBRA_SOUND_CUSTOM) return TEMBRA_ERR_ARGUMENT;
    std::lock_guard<std::mutex> lock(commands_);
    if (sound == TEMBRA_SOUND_CUSTOM && !custom_) return TEMBRA_ERR_STATE;
    selectedSound_ = sound;
    if (metronome_) metronome_->setSet(selectedSetLocked());
    return TEMBRA_OK;
}

int32_t EngineCore::loadCustomSound(const char* path, tembra_custom_sound_info* info) {
    if (path == nullptr || info == nullptr) return TEMBRA_ERR_ARGUMENT;
    std::lock_guard<std::mutex> lock(commands_);
    const uint32_t rate = metronome_ ? metronome_->sampleRate() : kPreferredRate;
    auto set = std::make_unique<ClickSet>();
    tembra_custom_sound_info prepared{};
    const int32_t result = CustomSoundLoader::load(path, rate, &prepared, set.get());
    if (result != TEMBRA_OK) return result;  // the previous custom sound, if any, stays
    // Publish the new set first, then retire the old one: the callback swaps on its next voice (no gap).
    std::unique_ptr<ClickSet> previous = std::move(custom_);
    custom_ = std::move(set);
    customPath_ = path;
    customRate_ = rate;
    customInfo_ = prepared;
    if (selectedSound_ == TEMBRA_SOUND_CUSTOM && metronome_) metronome_->setSet(custom_.get());
    retireLocked(std::move(previous));
    sweepRetiredLocked(!outputOpen_);
    *info = prepared;
    return TEMBRA_OK;
}

void EngineCore::unloadCustomSound() {
    std::lock_guard<std::mutex> lock(commands_);
    if (selectedSound_ == TEMBRA_SOUND_CUSTOM) {
        selectedSound_ = TEMBRA_SOUND_CLASSIC_WOOD;
        if (metronome_) metronome_->setSet(selectedSetLocked());
    }
    retireLocked(std::move(custom_));
    customPath_.clear();
    customRate_ = 0;
    customInfo_ = tembra_custom_sound_info{};
    sweepRetiredLocked(!outputOpen_);
}

void EngineCore::retireLocked(std::unique_ptr<ClickSet> set) {
    // A set the callback may still be playing is freed only once it has provably moved off it (sweepRetiredLocked);
    // with the stream closed nothing plays it and it goes at once.
    if (!set || !outputOpen_ || !metronome_) return;
    retiredSets_.push_back(RetiredSet{std::move(set), metronome_->blocksRendered()});
}

void EngineCore::sweepRetiredLocked(bool outputClosed) {
    if (outputClosed || !metronome_) {
        retiredSets_.clear();
        return;
    }
    // Two blocks after the retire, a whole block has started after the replacement was published; the voices it
    // left behind are what references() reports.
    const uint64_t blocks = metronome_->blocksRendered();
    retiredSets_.erase(std::remove_if(retiredSets_.begin(), retiredSets_.end(),
                                      [&](const RetiredSet& retired) {
                                          return blocks >= retired.retiredAtBlock + 2 && !metronome_->references(retired.set.get());
                                      }),
                       retiredSets_.end());
}

int32_t EngineCore::startMetronome() {
    std::lock_guard<std::mutex> lock(commands_);
    const uint32_t current = state();
    if (current == TEMBRA_AUDIO_METRONOME) return TEMBRA_OK;
    if (current != TEMBRA_AUDIO_IDLE) return TEMBRA_ERR_STATE;
    const int32_t opened = ensureOutputOpen();
    if (opened != TEMBRA_OK) return opened;
    metronome_->setGrid(grid_);
    metronome_->setSet(selectedSetLocked());
    metronome_->start();
    platformDevice_->refreshOutputLatency();  // control thread; the device also refreshes after a reopen
    state_.store(TEMBRA_AUDIO_METRONOME, std::memory_order_release);
    return TEMBRA_OK;
}

void EngineCore::stopMetronome() {
    std::lock_guard<std::mutex> lock(commands_);
    stopMetronomeLocked();
}

void EngineCore::stopMetronomeLocked() {
    if (state() != TEMBRA_AUDIO_METRONOME) return;
    metronome_->stop();  // 5 ms release rendered by the callback
    waitForRelease();
    closeOutputLocked();
    state_.store(TEMBRA_AUDIO_IDLE, std::memory_order_release);
}

int32_t EngineCore::previewClick(uint32_t level) {
    if (level > TEMBRA_CLICK_ACCENT) return TEMBRA_ERR_ARGUMENT;
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_IDLE) return TEMBRA_ERR_STATE;
    const int32_t opened = ensureOutputOpen();
    if (opened != TEMBRA_OK) return opened;
    metronome_->setSet(selectedSetLocked());
    metronome_->preview(static_cast<tembra_click_level>(level));
    state_.store(TEMBRA_AUDIO_TONE, std::memory_order_release);  // back to IDLE from the callback when the click ends
    return TEMBRA_OK;
}

void EngineCore::setOutputLatencyNs(int64_t nanos) {
    std::lock_guard<std::mutex> lock(commands_);
    reportedLatencyNs_.store(nanos < 0 ? 0 : nanos, std::memory_order_release);
    platformDevice_->setReportedLatencyNanos(nanos < 0 ? 0 : nanos);
    if (nanos <= 0 && outputOpen_) platformDevice_->refreshOutputLatency();  // 0 = ask the device (contract)
}

int64_t EngineCore::outputLatencyNanos() const {
    // Atomics only: no mutex and no device call on the reader's thread (contract: the read takes no mutex).
    const int64_t reported = reportedLatencyNs_.load(std::memory_order_acquire);
    if (reported > 0) return reported;
    const AudioDevice* device = telemetryDevice_.load(std::memory_order_acquire);
    return device != nullptr ? device->outputLatencyNanos() : 0;
}

void EngineCore::readTick(tembra_metronome_tick& out) {
    MetronomeRenderer* metronome = telemetryMetronome_.load(std::memory_order_acquire);
    if (metronome == nullptr) {
        std::memset(&out, 0, sizeof(out));
        return;
    }
    const int64_t latency = outputLatencyNanos();
    metronome->readTick(latency, MetronomeRenderer::nowNanos(), &out);
    // A stream the platform closed and could not reopen stops the click: report it so the host can stop (R1).
    const AudioDevice* device = telemetryDevice_.load(std::memory_order_acquire);
    const bool lost = device != nullptr && device->deviceLost();
    out.running = state() == TEMBRA_AUDIO_METRONOME && !lost ? 1u : 0u;
}

// --- The project transport (feature 009, contracts/engine-c-abi-v6.md; research R2-R7) ---------------------------

std::vector<ClipSource*> EngineCore::sourceTableLocked() const {
    std::vector<ClipSource*> table;
    table.reserve(clipSources_.size());
    for (const auto& source : clipSources_) table.push_back(source.get());  // nullptr marks a closed handle
    return table;
}

std::vector<ClipSource*> EngineCore::openSourcesLocked() const {
    std::vector<ClipSource*> open;
    for (const auto& source : clipSources_) {
        if (source) open.push_back(source.get());
    }
    return open;
}

void EngineCore::ensureTransportLocked(uint32_t rate) {
    // Built once per stream rate like the metronome renderer; a replaced one is kept for a concurrent read.
    if (!transport_ || transport_->sampleRate() != rate) {
        if (transport_) retiredTransports_.push_back(std::move(transport_));
        transport_ = std::make_unique<TransportRenderer>(rate);
    }
    transport_->setMetronome(metronome_.get());
    transport_->setEffects(&effectPool_);  // the callback cannot see the renderer yet (feature 013)
    transport_->setAutomation(&automationHost_);  // nor here (feature 015)
    telemetryTransport_.store(transport_.get(), std::memory_order_release);
}

int32_t EngineCore::openTransport(const tembra_transport_config& config) {
    if (config.reserved != 0) return TEMBRA_ERR_ARGUMENT;
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_IDLE) return TEMBRA_ERR_STATE;
    const int32_t opened = ensureOutputOpen();  // a lazily kept tone stream is reused as it is
    if (opened != TEMBRA_OK) return opened;
    const uint32_t rate = platformDevice_->sampleRate();
    transportRate_ = rate;
    ensureTransportLocked(rate);
    // Sources opened while idle decode for the preferred rate; the stream's actual rate wins (research R5). A file
    // that cannot be re-opened keeps its decoder.
    for (auto& source : clipSources_) {
        if (!source || source->outputRate() == rate) continue;
        int32_t error = TEMBRA_OK;
        auto decoder = AudioDecoder::open(source->path().c_str(), rate, nullptr, &error);
        if (decoder) source->setDecoder(std::move(decoder));
    }
    hostTempo_ = TempoMap{};
    hostTempo_.rate = rate;
    hostArrangement_ = std::make_unique<ArrangementSnapshot>();
    hostArrangement_->version = ++arrangementVersion_;
    hostTracks_ = TrackTable{};
    hostTracks_.version = ++arrangementVersion_;
    mixTrackCount_.store(0, std::memory_order_release);
    transport_->silence();  // also resets the mixer's parameters and meter (feature 012) and empties the racks (feature 013)
    {
        // Feature 014: the kit sounds at this stream's rate. The set of a rate other than 48 kHz is built here, once,
        // on the thread that opens the transport; the renderer reads it for as long as it lives.
        std::lock_guard<std::mutex> samplesLock(samples_);
        transport_->setDrumKits(drumKits_->setFor(rate));
    }
    {
        // The effects' transport opens: from here create, rack and the setters work (feature 013).
        std::lock_guard<std::mutex> effectsLock(effects_);
        effectPool_.open(rate);
    }
    // Automation's transport opens: no curve, an empty table; from here set and replace work (feature 015).
    automationHost_.open(&transport_->arrangementSerial());
    transport_->setTempo(hostTempo_);
    transport_->setArrangement(*hostArrangement_);
    transport_->setTracks(hostTracks_);
    transport_->setMaster(1.0f);
    transport_->setMetronomeEnabled(false);
    lastSeekSequence_ = transport_->seek(0);
    lastSeekFrame_ = 0;
    hostPlaying_ = false;
    streamer_ = std::make_unique<DiskStreamer>(rate, &transport_->readersActiveFlag());
    streamer_->setSources(openSourcesLocked());
    streamer_->setRepeatExchange(&transport_->repeatExchange());  // feature 014: the repeat's heads are built there
    streamer_->start();
    platformDevice_->refreshOutputLatency();
    callbackTransport_.store(transport_.get(), std::memory_order_release);
    state_.store(TEMBRA_AUDIO_TRANSPORT, std::memory_order_release);
    return TEMBRA_OK;
}

void EngineCore::closeTransport() {
    std::lock_guard<std::mutex> lock(commands_);
    closeTransportLocked();
}

void EngineCore::closeTransportLocked() {
    if (state() != TEMBRA_AUDIO_TRANSPORT) return;
    if (armed_) {
        // A running take is ended and finalised before the stream closes (contracts/engine-c-abi-v7.md "State").
        if (takeRunning_) endTakeLocked(TEMBRA_TAKE_STOP_TRANSPORT_CLOSED);
        disarmLocked();
    }
    transport_->pause();  // the 5 ms release, rendered by the callback
    hostPlaying_ = false;
    waitForRelease();
    if (streamer_) streamer_->stop();  // no producer touches a fifo from here on
    callbackTransport_.store(nullptr, std::memory_order_release);
    closeOutputLocked();  // returns after the last callback; the metronome is silenced there too
    transport_->silence();  // the racks let go of their effects
    {
        // Every effect is freed, every rack, switch and watch slot cleared; a setter racing this stores into a block
        // that outlives it and finds its handle stale (feature 013).
        std::lock_guard<std::mutex> effectsLock(effects_);
        effectPool_.close();
    }
    // Every curve is freed: no callback can run and the renderer has dropped its followers (feature 015).
    automationHost_.close();
    mixTrackCount_.store(0, std::memory_order_release);
    streamer_.reset();
    hostArrangement_.reset();  // the arrangement went with the stream: its sources may be closed now
    sweepRetiredSourcesLocked(true);
    state_.store(TEMBRA_AUDIO_IDLE, std::memory_order_release);
}

int32_t EngineCore::setTransportTempo(uint32_t bpm, uint32_t beatsPerBar, uint32_t beatUnit) {
    if (bpm < 40 || bpm > 240 || beatsPerBar < 1 || beatsPerBar > 32 || (beatUnit != 4 && beatUnit != 8)) return TEMBRA_ERR_ARGUMENT;
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_TRANSPORT) return TEMBRA_ERR_STATE;
    // The position as it stands, in the old tempo's frames: read before the callback can apply the new one.
    const TempoMap before = hostTempo_;
    const int64_t position = transportPositionLocked();
    const bool seekPending = transport_->record().seekSequence < lastSeekSequence_;
    hostTempo_.bpm = static_cast<double>(bpm);
    hostTempo_.beatsPerBar = beatsPerBar;
    hostTempo_.beatUnit = beatUnit;
    hostTempo_.rate = transportRate_;
    transport_->setTempo(hostTempo_);  // the callback re-derives the clip frames, keeps its beat and re-anchors the click
    streamer_->invalidate();
    // While playing the callback alone knows the beat. Stopped, or with a seek it has not applied yet, the host's frame
    // is the position: it is asked for again on the same beat, and the sources are primed for the new speed. The tempo
    // goes first: a block that sees only the tempo keeps the beat, and the seek then says the same.
    if (!takeRunning_ && hostTempo_.framesPerBeat() != before.framesPerBeat() && (!hostPlaying_ || seekPending)) {
        const int64_t frame = hostTempo_.beatsToFrame(before.frameToBeats(position));
        lastSeekSequence_ = transport_->seek(frame);
        lastSeekFrame_ = frame;
        if (!hostPlaying_) streamer_->requestReprime(frame, planPrime(*hostArrangement_, hostTempo_, frame));
    }
    return TEMBRA_OK;
}

int32_t EngineCore::setTransportArrangement(const tembra_arrangement& arrangement) {
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_TRANSPORT) return TEMBRA_ERR_STATE;
    const std::vector<ClipSource*> table = sourceTableLocked();
    const int32_t valid = ArrangementSnapshot::validate(arrangement, table.data(), table.size());
    if (valid != TEMBRA_OK) return valid;
    auto snapshot = std::make_unique<ArrangementSnapshot>();
    snapshot->fill(arrangement, table.data(), table.size(), transportRate_, ++arrangementVersion_);
    snapshot->sortClipsByTrackAndStart();
    transport_->setArrangement(*snapshot);
    hostArrangement_ = std::move(snapshot);
    hostTracks_.version = ++arrangementVersion_;
    hostTracks_.count = std::min<uint32_t>(arrangement.track_count, TEMBRA_MAX_TRACKS);
    for (uint32_t t = 0; t < hostTracks_.count; ++t) hostTracks_.tracks[t] = hostArrangement_->tracks[t];
    transport_->setTracks(hostTracks_);  // seeds the lock-free parameters' gain and audibility; the pans are kept (feature 012)
    mixTrackCount_.store(hostTracks_.count, std::memory_order_release);
    streamer_->invalidate();
    sweepRetiredSourcesLocked(false);
    return TEMBRA_OK;
}

// The revision-7 fast paths and the revision-8 mixer calls (feature 012, research R4): atomic stores on the renderer,
// never under commands_, so a fader step from the main thread cannot wait behind play's prime or record-stop's drain.
// The renderer the telemetry pointer names is never freed outside the test hook, so a close racing a store is harmless.

TransportRenderer* EngineCore::mixerTarget() const {
    TransportRenderer* transport = telemetryTransport_.load(std::memory_order_acquire);
    if (transport == nullptr || state() != TEMBRA_AUDIO_TRANSPORT) return nullptr;
    return transport;
}

int32_t EngineCore::setTransportTrack(uint32_t index, float gain, bool audible) {
    if (!std::isfinite(gain) || gain < 0.0f || gain > 2.0f) return TEMBRA_ERR_ARGUMENT;
    TransportRenderer* transport = mixerTarget();
    if (transport == nullptr) return TEMBRA_ERR_STATE;
    if (index >= mixTrackCount_.load(std::memory_order_acquire)) return TEMBRA_ERR_ARGUMENT;  // revision 7's rule: a track of the arrangement
    return transport->mixParams().setGainAndAudible(index, gain, audible) ? TEMBRA_OK : TEMBRA_ERR_ARGUMENT;
}

int32_t EngineCore::setTransportMaster(float gain) {
    if (!std::isfinite(gain) || gain < 0.0f || gain > 1.0f) return TEMBRA_ERR_ARGUMENT;
    TransportRenderer* transport = mixerTarget();
    if (transport == nullptr) return TEMBRA_ERR_STATE;
    transport->setMaster(gain);
    return TEMBRA_OK;
}

int32_t EngineCore::setMixTrack(uint32_t index, float gain, float pan, bool audible) {
    TransportRenderer* transport = mixerTarget();
    if (transport == nullptr) return TEMBRA_ERR_STATE;
    return transport->mixParams().setTrack(index, gain, pan, audible) ? TEMBRA_OK : TEMBRA_ERR_ARGUMENT;
}

int32_t EngineCore::setMixPan(uint32_t index, float pan) {
    TransportRenderer* transport = mixerTarget();
    if (transport == nullptr) return TEMBRA_ERR_STATE;
    return transport->mixParams().setPan(index, pan) ? TEMBRA_OK : TEMBRA_ERR_ARGUMENT;
}

int32_t EngineCore::setMixMaster(float gain) { return setTransportMaster(gain); }

int32_t EngineCore::setMetering(bool enabled) {
    TransportRenderer* transport = mixerTarget();
    if (transport == nullptr) return TEMBRA_ERR_STATE;
    transport->mixParams().setMetering(enabled);
    return TEMBRA_OK;
}

int32_t EngineCore::resetMixClip(uint32_t index) {
    if (index > TEMBRA_MIXER_MASTER_INDEX) return TEMBRA_ERR_ARGUMENT;
    TransportRenderer* transport = mixerTarget();
    if (transport == nullptr) return TEMBRA_ERR_STATE;
    transport->requestClipReset(index);
    return TEMBRA_OK;
}

// --- Drums (feature 014, contracts/engine-c-abi-v12.md) ------------------------------------------------------------

int32_t EngineCore::loadDrumSound(uint32_t kit, uint32_t sound, const uint8_t* wav, uint32_t length) {
    if (kit >= TEMBRA_DRUM_KITS || sound >= TEMBRA_DRUM_SOUNDS) return TEMBRA_ERR_ARGUMENT;
    {
        std::lock_guard<std::mutex> lock(samples_);
        if (drumKits_->filled(kit, sound)) return TEMBRA_OK;  // filled once: a second load changes nothing
    }
    // Decoded and brought to 48 kHz outside the lock, as loadSample decodes: a kit of eight files never holds it long.
    std::vector<float> pcm;
    const int32_t decoded = DrumKits::decode(wav, length, pcm);
    if (decoded != TEMBRA_OK) return decoded;
    std::lock_guard<std::mutex> lock(samples_);
    drumKits_->store(kit, sound, std::move(pcm));  // nothing, when another thread filled the slot meanwhile
    return TEMBRA_OK;
}

int32_t EngineCore::setTransportDrums(const tembra_drum_table* table, bool withNextArrangement) {
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_TRANSPORT) return TEMBRA_ERR_STATE;
    if (table != nullptr) {
        const int32_t valid = validateDrumTable(*table);
        if (valid != TEMBRA_OK) return valid;  // nothing published: the callback keeps the table it has
    }
    // Under the command mutex, as the arrangement is published: the renderer stamps the table with the serial of the
    // arrangement published last, or of the one the next setTransportArrangement publishes (rule 1).
    transport_->setDrums(table, withNextArrangement);
    return TEMBRA_OK;
}

int32_t EngineCore::setTransportRepeat(const tembra_repeat_rule* rule, bool atSpanEnd) {
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_TRANSPORT) return TEMBRA_ERR_STATE;
    // Rule 13: no span exists while a take or its count-in runs, and none is set or cleared then.
    if (takeRunning_) return TEMBRA_ERR_STATE;
    transport_->setRepeat(rule, atSpanEnd);
    // The callback takes the rule at its next block and orders the heads; the streamer builds them (rule 15).
    streamer_->wake();
    return TEMBRA_OK;
}

int32_t EngineCore::triggerDrum(uint32_t track, uint32_t sound, uint32_t level) {
    // Never under commands_: a pad tap from the main thread cannot wait behind play's prime or record-stop's drain.
    TransportRenderer* transport = mixerTarget();
    if (transport == nullptr) return TEMBRA_ERR_STATE;
    return transport->triggerDrum(track, sound, level) ? TEMBRA_OK : TEMBRA_ERR_STATE;  // 64 taps wait: this one is dropped
}

void EngineCore::readDrums(tembra_drum_state& out) {
    TransportRenderer* transport = mixerTarget();
    if (transport == nullptr) {
        std::memset(&out, 0, sizeof(out));
        return;
    }
    out = transport->drumState();
}

void EngineCore::readMix(tembra_mix_snapshot& out) {
    TransportRenderer* transport = mixerTarget();
    if (transport == nullptr) {
        std::memset(&out, 0, sizeof(out));
        return;
    }
    const MixRecord record = transport->mixRecord();
    out.block = record.block;
    out.track_count = record.count;
    out.metering = record.metering;
    std::memcpy(out.peak, record.peak, sizeof(out.peak));
    std::memcpy(out.rms, record.rms, sizeof(out.rms));
    out.master_peak[0] = record.masterPeak[0];
    out.master_peak[1] = record.masterPeak[1];
    out.master_rms[0] = record.masterRms[0];
    out.master_rms[1] = record.masterRms[1];
    out.clip_mask = record.clipMask;
    out.master_clipped = record.masterClipped;
}

int32_t EngineCore::setTransportMetronome(bool enabled) {
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_TRANSPORT) return TEMBRA_ERR_STATE;
    metronome_->setGrid(grid_);  // the standalone metronome's grid and sound are the click (research R4)
    metronome_->setSet(selectedSetLocked());
    transport_->setMetronomeEnabled(enabled);
    return TEMBRA_OK;
}

int64_t EngineCore::transportPositionLocked() const {
    // A seek the callback has not applied yet is still the position the host asked for.
    const TransportRecord record = transport_->record();
    return record.seekSequence < lastSeekSequence_ ? lastSeekFrame_ : record.frame;
}

int32_t EngineCore::transportPlay() {
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_TRANSPORT) return TEMBRA_ERR_STATE;
    sweepRetiredSourcesLocked(false);
    if (hostPlaying_) return TEMBRA_OK;
    const int64_t position = transportPositionLocked();
    // The synchronous prime (research R5; target < 50 ms) is safe only while the callback cannot be popping: after
    // a release tail that is still running, the callback parks what it needs and the streamer thread primes it.
    if (!transport_->readersActive() && !transport_->commandPending()) {
        if (streamer_->primedPosition() != position) streamer_->prime(position, planPrime(*hostArrangement_, hostTempo_, position));
        // Feature 014, rule 15: a repeat rule is armed before the clock starts. The heads for the span at the position
        // are built here, whether or not the sources were primed above; while the callback still reads, the build is
        // the streamer's, from the order the callback publishes in the block that takes this play.
        RepeatOrder order;
        if (!takeRunning_ && repeatOrderAt(transport_->hostRepeat(), *hostArrangement_, hostTempo_, position, order)) streamer_->buildRepeatHeads(order);
    }
    transport_->play();
    hostPlaying_ = true;
    platformDevice_->refreshOutputLatency();  // control thread; the device also refreshes after a reopen
    return TEMBRA_OK;
}

int32_t EngineCore::transportPause() {
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_TRANSPORT) return TEMBRA_ERR_STATE;
    transport_->pause();  // idempotent while stopped: the callback ignores it
    hostPlaying_ = false;
    sweepRetiredSourcesLocked(false);
    return TEMBRA_OK;
}

int32_t EngineCore::transportSeekBeats(double beats) {
    if (!std::isfinite(beats) || beats < 0.0) return TEMBRA_ERR_ARGUMENT;
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_TRANSPORT) return TEMBRA_ERR_STATE;
    const int64_t frame = hostTempo_.beatsToFrame(beats);
    lastSeekSequence_ = transport_->seek(frame);
    lastSeekFrame_ = frame;
    // Playing: the callback moves the clock, parks the sources and the streamer re-primes them (silent, < 100 ms).
    // Stopped: the thread pre-primes the new position so the next play starts at once.
    if (!hostPlaying_) streamer_->requestReprime(frame, planPrime(*hostArrangement_, hostTempo_, frame));
    return TEMBRA_OK;
}

double EngineCore::audibleSeconds(const TransportRecord& record, int64_t elapsedNanos) {
    if (record.rate == 0) return 0.0;
    const double rate = static_cast<double>(record.rate);
    if (record.playing == 0) return static_cast<double>(record.frame) / rate;
    // The block's first frame reaches the listener latency after it was rendered; the rest follows wall time. So the
    // frame that sounds now lies [elapsed] frames from the block's first one in the rendered stream, before it while
    // the latency is longer than the time since the block.
    const double elapsed = static_cast<double>(elapsedNanos) / 1e9 * rate;
    double frame = static_cast<double>(record.frame) + elapsed;
    if (record.wrapped != 0) {
        // Feature 014, rule 17: the repeat wrapped at [wrapOffset] of that stream. What sounds now was rendered before
        // the wrap, at the end of the span, or after it, from the frame the playhead went to.
        const double sinceWrap = elapsed - static_cast<double>(record.wrapOffset);
        frame = static_cast<double>(sinceWrap >= 0.0 ? record.wrapTo : record.wrapFrom) + sinceWrap;
    }
    return frame > 0.0 ? frame / rate : 0.0;
}

void EngineCore::readTransport(tembra_transport_snapshot& out) {
    TransportRenderer* transport = telemetryTransport_.load(std::memory_order_acquire);
    if (transport == nullptr || state() != TEMBRA_AUDIO_TRANSPORT) {
        std::memset(&out, 0, sizeof(out));
        return;
    }
    const TransportRecord record = transport->record();
    const int64_t latency = outputLatencyNanos();
    out.playing = record.playing;
    out.position_frames = record.frame;
    out.position_beats = record.framesPerBeat > 0.0 ? static_cast<double>(record.frame) / record.framesPerBeat : 0.0;
    out.block_time_ns = record.blockTimeNs;
    out.latency_ns = latency;
    out.sample_rate = record.rate;
    out.count_in_beats_left = record.countInBeatsLeft;
    out.recording = record.recording;
    out.audible_seconds = audibleSeconds(record, MetronomeRenderer::nowNanos() - record.blockTimeNs - latency);
}

int32_t EngineCore::openClipSource(const char* path, tembra_clip_info& info) {
    if (path == nullptr) return TEMBRA_ERR_ARGUMENT;
    uint32_t rate = kPreferredRate;
    {
        std::lock_guard<std::mutex> lock(commands_);
        if (outputOpen_) rate = platformDevice_->sampleRate();
    }
    // Decoded outside the command mutex: an MP3 seek table can take a while and nothing else should wait for it.
    int32_t error = TEMBRA_OK;
    tembra_clip_info prepared{};
    std::unique_ptr<AudioDecoder> decoder = AudioDecoder::open(path, rate, &prepared, &error);
    if (!decoder) return error == TEMBRA_OK ? TEMBRA_ERR_DECODE : error;
    auto source = std::make_unique<ClipSource>(std::move(decoder), prepared, path);
    std::lock_guard<std::mutex> lock(commands_);
    if (outputOpen_ && platformDevice_->sampleRate() != source->outputRate()) {
        // The stream opened at another rate while the file was being decoded: decode again for the actual rate.
        auto again = AudioDecoder::open(path, platformDevice_->sampleRate(), nullptr, &error);
        if (again) source->setDecoder(std::move(again));
    }
    int32_t handle = -1;
    for (size_t i = 0; i < clipSources_.size(); ++i) {
        if (!clipSources_[i]) {
            handle = static_cast<int32_t>(i);
            break;
        }
    }
    if (handle < 0) {
        clipSources_.push_back(nullptr);
        handle = static_cast<int32_t>(clipSources_.size() - 1);
    }
    clipSources_[static_cast<size_t>(handle)] = std::move(source);
    if (streamer_) streamer_->setSources(openSourcesLocked());
    info = prepared;
    return handle;
}

void EngineCore::closeClipSource(int32_t handle) {
    std::lock_guard<std::mutex> lock(commands_);
    if (handle < 0 || static_cast<size_t>(handle) >= clipSources_.size() || !clipSources_[static_cast<size_t>(handle)]) return;
    ClipSource* source = clipSources_[static_cast<size_t>(handle)].get();
    if (hostArrangement_ && hostArrangement_->references(source)) return;  // the host removes it from the arrangement first
    std::unique_ptr<ClipSource> closing = std::move(clipSources_[static_cast<size_t>(handle)]);
    if (streamer_) streamer_->setSources(openSourcesLocked());  // no producer touches it from here on
    retireSourceLocked(std::move(closing));
    sweepRetiredSourcesLocked(state() != TEMBRA_AUDIO_TRANSPORT);
}

void EngineCore::retireSourceLocked(std::unique_ptr<ClipSource> source) {
    // A snapshot the callback is still rendering may name the source for up to two blocks after the arrangement
    // that dropped it was published; with no transport stream nothing reads it and it goes at once.
    if (!source) return;
    if (state() != TEMBRA_AUDIO_TRANSPORT || !transport_) return;
    retiredSources_.push_back(RetiredSource{std::move(source), transport_->blocksRendered()});
}

void EngineCore::sweepRetiredSourcesLocked(bool outputClosed) {
    if (outputClosed || !transport_) {
        retiredSources_.clear();
        return;
    }
    const uint64_t blocks = transport_->blocksRendered();
    retiredSources_.erase(std::remove_if(retiredSources_.begin(), retiredSources_.end(),
                                         [&](const RetiredSource& retired) { return blocks >= retired.retiredAtBlock + 2; }),
                          retiredSources_.end());
}

// --- Effects (feature 013, contracts/engine-c-abi-v9.md; research R6, R7) ---------------------------------------
//
// effects_ only, never commands_: a rack edit from the main thread must not wait behind play's prime or record-stop's
// drain. The pool answers TEMBRA_ERR_STATE itself while no transport is open. The lock-free calls are inline in the
// header.

int32_t EngineCore::createEffect(uint32_t kind, const float* params, uint32_t count, uint32_t& outHandle) {
    std::lock_guard<std::mutex> lock(effects_);
    return effectPool_.create(kind, params, count, outHandle);
}

int32_t EngineCore::destroyEffect(uint32_t handle) {
    std::lock_guard<std::mutex> lock(effects_);
    return effectPool_.destroy(handle);
}

int32_t EngineCore::setRack(uint32_t target, const uint32_t* handles, uint32_t count) {
    std::lock_guard<std::mutex> lock(effects_);
    return effectPool_.setRack(target, handles, count);
}

int32_t EngineCore::readEffectSpectrum(uint32_t slot, float* outDb, uint32_t count) {
    // spectrum_ only: the reading side of the taps and the analyzer's arrays, one host thread at a time. The pool
    // answers the floor itself while no transport is open; a close that races the read is harmless (the windows and
    // the settings blocks live as long as the engine).
    std::lock_guard<std::mutex> lock(spectrum_);
    return effectPool_.readSpectrum(slot, outDb, count);
}

// --- Capture, takes and monitoring (feature 010, contracts/engine-c-abi-v7.md; research R1-R12) ------------------

void EngineCore::waitForCallback() {
    // The callback reads the command words at its prologue; one that entered before the command was set may still be
    // pushing. Bounded by one block (a few milliseconds); a stalled stream gives up after 100 ms.
    if (!transport_) return;
    const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(100);
    while (transport_->rendering() && std::chrono::steady_clock::now() < deadline) std::this_thread::sleep_for(std::chrono::microseconds(200));
}

int64_t EngineCore::inputLatencyNanosLocked() const {
    const int64_t reported = reportedInputLatencyNs_.load(std::memory_order_acquire);
    if (reported > 0) return reported;
    return platformDevice_->inputLatencyNanos();
}

void EngineCore::determineAlignmentLocked() {
    // input + output latency at the stream rate (research R9); the host traces the arm around this call.
    platformDevice_->refreshOutputLatency();
    const int64_t inputNs = inputLatencyNanosLocked();
    const int64_t outputNs = outputLatencyNanos();
    inputLatencyNs_.store(inputNs, std::memory_order_release);
    alignmentOutputLatencyNs_.store(outputNs, std::memory_order_release);
    const int64_t frames = std::llround(static_cast<double>(inputNs + outputNs) * static_cast<double>(transportRate_) / 1e9);
    if (capture_) capture_->setAlignmentFrames(frames < 0 ? 0 : frames);
}

int32_t EngineCore::arm(const tembra_capture_config& config) {
    if (config.max_channels < 1 || config.max_channels > CaptureSource::kMaxChannels || config.reserved != 0) return TEMBRA_ERR_ARGUMENT;
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_TRANSPORT) return TEMBRA_ERR_STATE;
    if (armed_) return TEMBRA_OK;
    const int32_t opened = platformDevice_->openInputBeside(transportRate_, config.max_channels, &EngineCore::onCapture, this);
    if (opened != TEMBRA_OK) {
        platformDevice_->closeInput();
        return TEMBRA_ERR_DEVICE;
    }
    uint32_t channels = platformDevice_->inputChannels();
    if (channels == 0) channels = 1;
    if (channels > config.max_channels) channels = config.max_channels;
    if (!capture_ || capture_->rate() != transportRate_) capture_ = std::make_unique<CaptureSource>(transportRate_);
    capture_->prepare(channels, 0);
    determineAlignmentLocked();
    peakRing_.reset();
    takeRunning_ = false;
    armed_ = true;
    transport_->setCapture(capture_.get());
    return TEMBRA_OK;
}

void EngineCore::endTakeLocked(uint32_t stopReason) {
    // Ends the running take on the host's behalf: the callback stops pushing at its next block, the recorder drains.
    if (!takeRunning_) return;
    const TransportRecord before = transport_->record();
    const bool wasPreRoll = before.preRoll != 0 && before.recording == 0;
    if (stopReason != TEMBRA_TAKE_STOP_USER && !capture_->engineStopRequested()) capture_->endTake(stopReason);
    transport_->requestRecordStop();
    waitForCallback();
    if (recorder_) recorder_->stop();
    tembra_take_info info{};
    const TransportRecord record = transport_->record();
    info.start_frames = record.takeStartFrame;
    info.start_beats = hostTempo_.frameToBeats(record.takeStartFrame);
    info.frames = recorder_ ? recorder_->framesWritten() : 0;
    info.channels = capture_->channels();
    info.sample_rate = transportRate_;
    info.alignment_frames = capture_->alignmentFrames();
    info.stop_reason = capture_->engineStopRequested() ? capture_->stopReason() : stopReason;
    if (recorder_ && recorder_->writeFailed() && info.stop_reason == TEMBRA_TAKE_STOP_USER) info.stop_reason = TEMBRA_TAKE_STOP_WRITE_FAILED;
    const int64_t minimum = static_cast<int64_t>(std::llround(0.01 * transportRate_));
    if (wasPreRoll || info.frames < minimum) {
        std::remove(takePath_.c_str());
        info.frames = 0;
    }
    recorder_.reset();
    takeRunning_ = false;
    pendingTakeInfo_ = info;
    takeInfoPending_ = true;
}

void EngineCore::disarmLocked() {
    if (!armed_) return;
    if (takeRunning_) endTakeLocked(TEMBRA_TAKE_STOP_USER);
    transport_->setMonitor(false);
    transport_->setCapture(nullptr);
    waitForCallback();
    platformDevice_->closeInput();
    armed_ = false;
}

void EngineCore::disarm() {
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_TRANSPORT) return;
    disarmLocked();
}

int32_t EngineCore::setMonitor(bool enabled, uint32_t trackIndex) {
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_TRANSPORT || !armed_) return TEMBRA_ERR_STATE;
    if (trackIndex >= hostTracks_.count) return TEMBRA_ERR_ARGUMENT;
    transport_->setArmedTrack(static_cast<int32_t>(trackIndex));
    hostTracks_.version = ++arrangementVersion_;  // re-publish so the monitor strip picks the track's targets
    transport_->setTracks(hostTracks_);
    transport_->setMonitor(enabled);
    return TEMBRA_OK;
}

void EngineCore::setInputLatencyNs(int64_t nanos) {
    std::lock_guard<std::mutex> lock(commands_);
    reportedInputLatencyNs_.store(nanos < 0 ? 0 : nanos, std::memory_order_release);
    platformDevice_->setReportedInputLatencyNanos(nanos < 0 ? 0 : nanos);
    if (armed_ && state() == TEMBRA_AUDIO_TRANSPORT) determineAlignmentLocked();
}

int32_t EngineCore::recordStart(const tembra_record_config& config) {
    if (config.wav_path == nullptr || config.max_frames < 0) return TEMBRA_ERR_ARGUMENT;
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_TRANSPORT || !armed_) return TEMBRA_ERR_STATE;
    if (takeRunning_) return TEMBRA_ERR_STATE;
    if (config.track_index >= hostTracks_.count && hostTracks_.count > 0) return TEMBRA_ERR_ARGUMENT;
    // A route change since the arm re-measures the discard (research R9).
    determineAlignmentLocked();
    TakeRecorder::Config recorderConfig;
    recorderConfig.path = config.wav_path;
    recorderConfig.channels = capture_->channels();
    recorderConfig.rate = transportRate_;
    recorderConfig.maxFrames = config.max_frames;
    recorderConfig.minFreeBytes = config.min_free_bytes;
    capture_->beginTake();
    auto recorder = std::make_unique<TakeRecorder>(*capture_, peakRing_, recorderConfig);
    if (!recorder->start()) return TEMBRA_ERR_IO;
    recorder_ = std::move(recorder);
    takePath_ = config.wav_path;
    takeTrack_ = config.track_index;
    takeInfoPending_ = false;
    transport_->setArmedTrack(static_cast<int32_t>(config.track_index));
    sweepRetiredSourcesLocked(false);
    int64_t start = transportPositionLocked();
    int64_t preRoll = 0;
    if (!hostPlaying_) {
        preRoll = config.count_in_beats > 0 ? hostTempo_.beatsToFrame(static_cast<double>(config.count_in_beats)) : 0;
        if (!transport_->readersActive() && !transport_->commandPending() && streamer_->primedPosition() != start) {
            streamer_->prime(start, planPrime(*hostArrangement_, hostTempo_, start));
        }
        hostPlaying_ = true;
        platformDevice_->refreshOutputLatency();
    }
    transport_->requestRecordStart(start, preRoll);
    takeRunning_ = true;
    return TEMBRA_OK;
}

int32_t EngineCore::recordCancel() {
    std::lock_guard<std::mutex> lock(commands_);
    if (state() != TEMBRA_AUDIO_TRANSPORT || !takeRunning_) return TEMBRA_ERR_STATE;
    const TransportRecord record = transport_->record();
    // Only a take that has not begun capturing (the count-in, or a start the callback has not applied yet) can be cancelled.
    const bool capturing = record.recording != 0 || capture_->framesCaptured() > 0 || capture_->engineStopRequested();
    if (capturing) return TEMBRA_ERR_STATE;
    transport_->requestRecordCancel();
    waitForCallback();
    if (recorder_) recorder_->stop();
    recorder_.reset();
    std::remove(takePath_.c_str());
    takeRunning_ = false;
    takeInfoPending_ = false;
    hostPlaying_ = false;
    return TEMBRA_OK;
}

int32_t EngineCore::recordStop(tembra_take_info& out) {
    std::lock_guard<std::mutex> lock(commands_);
    if (takeRunning_ && state() == TEMBRA_AUDIO_TRANSPORT) {
        const TransportRecord record = transport_->record();
        if (record.preRoll != 0 && record.recording == 0) {
            // A stop during the count-in cancels it (nothing was captured); the position is restored.
            transport_->requestRecordCancel();
            waitForCallback();
            if (recorder_) recorder_->stop();
            recorder_.reset();
            std::remove(takePath_.c_str());
            takeRunning_ = false;
            hostPlaying_ = false;
            std::memset(&out, 0, sizeof(out));
            out.channels = capture_ ? capture_->channels() : 0;
            out.sample_rate = transportRate_;
            out.alignment_frames = capture_ ? capture_->alignmentFrames() : 0;
            takeInfoPending_ = false;
            return TEMBRA_OK;
        }
        endTakeLocked(TEMBRA_TAKE_STOP_USER);
    }
    if (!takeInfoPending_) return TEMBRA_ERR_STATE;
    out = pendingTakeInfo_;
    takeInfoPending_ = false;
    return TEMBRA_OK;
}

void EngineCore::readCapture(tembra_capture_snapshot& out) {
    // Lock-free: the seqlock record plus the latency atomics; zeros when nothing is armed.
    std::memset(&out, 0, sizeof(out));
    TransportRenderer* transport = telemetryTransport_.load(std::memory_order_acquire);
    if (transport == nullptr || state() != TEMBRA_AUDIO_TRANSPORT) return;
    // capture_ is replaced only under the command mutex while the transport is closed; readers see one source per session.
    CaptureSource* source = capture_.get();
    if (source == nullptr || !armed_.load(std::memory_order_acquire)) return;
    const CaptureRecord record = source->record();
    if (record.armed == 0) return;
    out.armed = record.armed;
    out.recording = record.recording;
    out.pre_roll = record.preRoll;
    out.monitoring = record.monitoring;
    out.input_channels = record.channels;
    out.sample_rate = record.rate;
    out.peak[0] = record.peak[0];
    out.peak[1] = record.peak[1];
    out.clipped = record.clipped;
    out.frames_captured = record.framesCaptured;
    out.take_start_frames = record.takeStartFrames;
    out.alignment_frames = record.alignmentFrames;
    out.input_latency_ns = inputLatencyNs_.load(std::memory_order_acquire);
    out.output_latency_ns = alignmentOutputLatencyNs_.load(std::memory_order_acquire);
    out.stop_reason = record.stopReason;
    out.input_overruns = record.inputOverruns;
    out.backlog_frames = record.backlogFrames;
}

void EngineCore::resetClip() {
    std::lock_guard<std::mutex> lock(commands_);
    if (capture_) capture_->requestClipReset();
}

uint32_t EngineCore::readPeaks(uint64_t fromIndex, tembra_peak_bucket* out, uint32_t maxCount, uint64_t* nextIndex) {
    static_assert(sizeof(PeakBucket) == sizeof(tembra_peak_bucket), "the peak bucket mirrors the ABI struct");
    return peakRing_.read(fromIndex, reinterpret_cast<PeakBucket*>(out), maxCount, nextIndex);
}

#ifdef TEMBRA_BUILD_TESTS
void EngineCore::setDevice(std::unique_ptr<AudioDevice> device) {
    std::lock_guard<std::mutex> lock(commands_);
    stopListeningLocked();
    stopMetronomeLocked();
    closeTransportLocked();
    stopToneLocked();
    std::atomic_store(&analyzer_, std::shared_ptr<TunerAnalyzer>());
    gateDb_ = TunerAnalyzer::kGateOff;
    platformDevice_ = std::move(device);
    telemetryDevice_.store(platformDevice_.get(), std::memory_order_release);
    // Forget the metronome's telemetry and click tables so every test starts from "before any start". Tests read
    // telemetry on this thread only, so freeing the renderers here is safe.
    callbackMetronome_.store(nullptr, std::memory_order_release);
    telemetryMetronome_.store(nullptr, std::memory_order_release);
    metronome_.reset();
    retiredRenderers_.clear();
    retiredSets_.clear();
    builtInRate_ = 0;
    reportedLatencyNs_.store(0);
    // The transport and its sources likewise: a test's clip sources never outlive it.
    callbackTransport_.store(nullptr, std::memory_order_release);
    telemetryTransport_.store(nullptr, std::memory_order_release);
    transport_.reset();
    retiredTransports_.clear();
    {
        // The kits too, now that no renderer reads them: every test starts with empty slots.
        std::lock_guard<std::mutex> samplesLock(samples_);
        drumKits_ = std::make_unique<DrumKits>();
    }
    streamer_.reset();
    clipSources_.clear();
    retiredSources_.clear();
    hostArrangement_.reset();
    hostPlaying_ = false;
    recorder_.reset();
    capture_.reset();
    armed_ = false;
    takeRunning_ = false;
    takeInfoPending_ = false;
    reportedInputLatencyNs_.store(0);
    inputLatencyNs_.store(0);
    alignmentOutputLatencyNs_.store(0);
    mixTrackCount_.store(0);
}

std::unique_lock<std::mutex> EngineCore::holdCommandsForTest() { return std::unique_lock<std::mutex>(commands_); }

TransportRenderer* EngineCore::transportRendererForTest() { return telemetryTransport_.load(std::memory_order_acquire); }

int32_t EngineCore::adoptEffectForTest(std::unique_ptr<fx::Effect> effect, const float* params, uint32_t count, uint32_t& outHandle) {
    std::lock_guard<std::mutex> lock(effects_);
    return effectPool_.adoptForTest(std::move(effect), params, count, outHandle);
}
#endif

}  // namespace tembra
