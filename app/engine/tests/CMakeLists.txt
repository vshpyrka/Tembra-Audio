include(FetchContent)
FetchContent_Declare(
    Catch2
    GIT_REPOSITORY https://github.com/catchorg/Catch2.git
    GIT_TAG v3.16.0
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(Catch2)

add_executable(tembra_engine_tests
    engine_info_test.cpp
    seqlock_test.cpp
    ring_buffer_test.cpp
    engine_core_state_test.cpp
    mpm_test.cpp
    band_pass_test.cpp
    tuner_analyzer_test.cpp
    level_gate_test.cpp
    tone_generator_test.cpp
    sample_player_test.cpp
    recordings_on_pitch_test.cpp
    triple_buffer_test.cpp
    click_synth_test.cpp
    click_sample_builder_test.cpp
    custom_sound_loader_test.cpp
    metronome_renderer_test.cpp
    audio_health_test.cpp
    trace_poison_test.cpp
    trace_shim_test.cpp
    tempo_map_test.cpp
    transport_clock_test.cpp
    spsc_fifo_test.cpp
    audio_decoder_test.cpp
    clip_source_test.cpp
    disk_streamer_test.cpp
    track_strip_test.cpp
    master_bus_test.cpp
    transport_renderer_test.cpp
    # Clips that follow the tempo (specs/009-timeline-arranger/contracts/clip-tempo.md).
    stretch_reader_test.cpp
    clip_tempo_test.cpp
    overview_builder_test.cpp
    wav_writer_test.cpp
    peak_ring_test.cpp
    capture_source_test.cpp
    input_reservoir_test.cpp
    take_recorder_test.cpp
    monitor_strip_test.cpp
    # Feature 012 (the mixer, contracts/engine-c-abi-v8.md): the pan law, the lock-free parameters, the ABI, the meters.
    pan_law_test.cpp
    mix_params_test.cpp
    mixer_abi_test.cpp
    mix_meter_test.cpp
    # Feature 013 (effects, contracts/engine-c-abi-v9.md and effect-dsp.md): the filters and the five effects against the
    # oracle's fixtures, presence, the idle gate, the fuzz, the timing bound, the settings block, the pool, the ABI,
    # the rack and the renderer's rules.
    biquad_test.cpp
    delay_line_test.cpp
    eq_effect_test.cpp
    compressor_effect_test.cpp
    distortion_effect_test.cpp
    reverb_effect_test.cpp
    delay_effect_test.cpp
    effect_presence_test.cpp
    effect_idle_test.cpp
    effect_fuzz_test.cpp
    effect_timing_test.cpp
    effect_params_test.cpp
    effect_pool_test.cpp
    effects_abi_test.cpp
    effect_rack_test.cpp
    effects_renderer_test.cpp
    # Revision 10 (contracts/engine-c-abi-v9.md "Revision 10"): the spectrum of what enters a watched equaliser, the
    # callback's taps and the host's analysis.
    effect_spectrum_test.cpp
    # T129's host twin: the device case's steps through the ABI against a scripted input.
    monitored_echoes_test.cpp
    # Feature 014 (the drum sequencer, contracts/engine-c-abi-v12.md "Catch2 tests"): the renderer without drums stays
    # bit-exact to revision 11, the table and its ABI, the scheduler's frames, the voices, the taps, the kits, the
    # allocation-free render path, the repeat's span, wrap and heads, and the pattern's render time.
    drums_renderer_test.cpp
    drum_table_test.cpp
    drum_scheduler_test.cpp
    drum_voices_test.cpp
    drum_trigger_test.cpp
    drum_kits_test.cpp
    drums_abi_test.cpp
    drum_alloc_test.cpp
    repeat_span_test.cpp
    repeat_wrap_test.cpp
    repeat_heads_test.cpp
    drum_timing_test.cpp
    # Feature 015 (automation, contracts/engine-c-abi-v13.md "Catch2 tests"): the renderer without automation stays
    # bit-exact to revision 12 (the first case of automation_timing_test), the curves' evaluation against the oracle's
    # fixtures, the ABI, the table and its retiring, the strips' and the effects' followers, the places and the
    # counters, the allocation-free render path, and the curves' render time.
    automation_eval_test.cpp
    automation_abi_test.cpp
    automation_table_test.cpp
    automation_strip_test.cpp
    automation_effect_test.cpp
    automation_timing_test.cpp
    automation_realtime_test.cpp
    automation_render_timing_test.cpp
    # The one replacement of operator new and operator delete in this binary (alloc_hook.h): counts while a test arms
    # it on its own thread, around the calls that belong to the audio callback.
    alloc_hook.cpp
)
target_include_directories(tembra_engine_tests PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/../src
    ${CMAKE_CURRENT_SOURCE_DIR}/../third_party/signalsmith-stretch
    ${CMAKE_CURRENT_SOURCE_DIR}/../third_party/dr_libs
)
target_compile_definitions(tembra_engine_tests PRIVATE TEMBRA_BUILD_TESTS)
# The committed audio fixtures of feature 009 (specs/009-timeline-arranger/fixtures/README.md).
target_compile_definitions(tembra_engine_tests PRIVATE
    TEMBRA_FIXTURES_DIR="${CMAKE_CURRENT_SOURCE_DIR}/../../../specs/009-timeline-arranger/fixtures")
if(TEMBRA_TUNER_RECORDINGS_DIR)
    target_compile_definitions(tembra_engine_tests PRIVATE TEMBRA_TUNER_RECORDINGS_DIR="${TEMBRA_TUNER_RECORDINGS_DIR}")
endif()
# The scheduler's test evaluates the closed form of a hit's frame itself: without contraction, as the scheduler's unit.
set_source_files_properties(drum_scheduler_test.cpp PROPERTIES COMPILE_OPTIONS "-ffp-contract=off")
target_link_libraries(tembra_engine_tests PRIVATE tembra_engine_core Catch2::Catch2WithMain)

list(APPEND CMAKE_MODULE_PATH ${catch2_SOURCE_DIR}/extras)
include(Catch)
catch_discover_tests(tembra_engine_tests)

# --- Real-time guard (feature 007, contracts/tracing-facade.md) ---------------------------------------------------
# The real-time sources (the callback dispatcher, the renderers the callback drives, the capture feed, the devices)
# compile a second time with the tracing facade poisoned: any use of it in these units fails this build.
set(TEMBRA_RT_SOURCES
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/core/engine_core.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/core/audio_health.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/metronome/metronome_renderer.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/metronome/click_synth.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/tuner/tone_generator.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/tuner/sample_player.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/tuner/tuner_analyzer.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/platform/null_audio_device.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/platform/synthetic_audio_device.cpp
    # Feature 009: the clip source the callback pops, the mixer strip and bus, and the transport renderer.
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/timeline/clip_source.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/mixer/track_strip.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/mixer/master_bus.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/transport/transport_renderer.cpp
    # Feature 014: the repeat's part of the renderer (the rule, the wrap, the heads' callback side in repeat_heads.h).
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/transport/transport_repeat.cpp
    # Feature 010: the capture source (and the peak ring and capture record it includes) and the monitor strip.
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/capture/capture_source.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/mixer/monitor_strip.cpp
    # Feature 012: the meter the callback measures and publishes (mix_params.h, pan_law.h, recent_peak.h and mix_record.h
    # come in through the strip, the renderer and the meter).
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/mixer/mix_meter.cpp
)
# Feature 013: every effects source is real-time code except the ABI forwarders (they carry the engine.settingApply
# trace scope), the pool (host side: create, retire, free) and the spectrum's analysis (host side: the transform on
# the reading thread). The spectrum's taps, which the callback fills, are a header the racks' and the pool's units hold.
file(GLOB TEMBRA_EFFECTS_RT_SOURCES CONFIGURE_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/../src/effects/*.cpp)
list(FILTER TEMBRA_EFFECTS_RT_SOURCES EXCLUDE REGEX "/(effects_abi|effect_pool|spectrum_analyzer)\\.cpp$")
list(APPEND TEMBRA_RT_SOURCES ${TEMBRA_EFFECTS_RT_SOURCES})
# Feature 014: the scheduler and the voices run on the callback (with the headers they include: the table, the taps);
# the ABI forwarders and the kits (decode, resample) are host code and stay off the list.
list(APPEND TEMBRA_RT_SOURCES
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/drums/drum_scheduler.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/drums/drum_voices.cpp
)
# Feature 015: the strips' follower runs on the callback. The header-only real-time files (curve_eval.h, travel_laws.h,
# correction.h, span.h, effect_feed.h) are poisoned through the real-time sources that include them: this unit, the renderer and
# the effects. The host's table and the ABI forwarders (automation_host.cpp, automation_abi.cpp) stay off the list.
list(APPEND TEMBRA_RT_SOURCES
    ${CMAKE_CURRENT_SOURCE_DIR}/../src/automation/strip_automation.cpp
)
add_library(tembra_rt_poison OBJECT ${TEMBRA_RT_SOURCES})
target_include_directories(tembra_rt_poison PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/../include
    ${CMAKE_CURRENT_SOURCE_DIR}/../src
    ${CMAKE_CURRENT_SOURCE_DIR}/../third_party/miniaudio
    ${CMAKE_CURRENT_SOURCE_DIR}/../third_party/dr_libs
    ${CMAKE_CURRENT_SOURCE_DIR}/../third_party/signalsmith-stretch
)
target_compile_definitions(tembra_rt_poison PRIVATE TEMBRA_BUILD_TESTS TEMBRA_TRACING=1 TEMBRA_TRACE_POISON=1
    MA_NO_DEVICE_IO MA_NO_ENCODING MA_NO_GENERATION)
target_link_libraries(tembra_rt_poison PRIVATE Threads::Threads)
add_dependencies(tembra_engine_tests tembra_rt_poison)

# The negative check: a unit that traces under the poison must NOT compile.
try_compile(TEMBRA_POISON_NEGATIVE_COMPILED
    ${CMAKE_CURRENT_BINARY_DIR}/poison_negative
    ${CMAKE_CURRENT_SOURCE_DIR}/trace_poison_negative.cpp
    CMAKE_FLAGS "-DINCLUDE_DIRECTORIES=${CMAKE_CURRENT_SOURCE_DIR}/../include"
    COMPILE_DEFINITIONS -DTEMBRA_TRACING=1 -DTEMBRA_TRACE_POISON=1
    CXX_STANDARD 17
)
if(TEMBRA_POISON_NEGATIVE_COMPILED)
    set(TEMBRA_POISON_NEGATIVE_FAILED 0)
else()
    set(TEMBRA_POISON_NEGATIVE_FAILED 1)
endif()
target_compile_definitions(tembra_engine_tests PRIVATE TEMBRA_POISON_NEGATIVE_FAILED=${TEMBRA_POISON_NEGATIVE_FAILED})
