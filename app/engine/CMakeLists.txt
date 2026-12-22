cmake_minimum_required(VERSION 3.22)
project(tembra_engine LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

option(TEMBRA_BUILD_TESTS "Build the Catch2 test target" OFF)
# Tracing facade (feature 007): compiled only into measurement builds (-Ptembra.perf=true passes
# -DTEMBRA_TRACING=ON from both the Android and the iOS engine builds); off, the macros in
# include/tembra_trace.h expand to nothing and no signpost name exists in the binary (FR-014).
option(TEMBRA_TRACING "Compile the tracing facade" OFF)
# Directory of drop-in reference recordings checked on pitch by recordings_on_pitch_test (feature 003, research R5).
set(TEMBRA_TUNER_RECORDINGS_DIR "" CACHE PATH "Directory scanned for <instrument>-<note>.wav recordings by the tests")

# The engine core is always a static library. Its archive is named libtembra_engine.a on every
# platform so the Kotlin/Native cinterop definition (staticLibraries = libtembra_engine.a) matches;
# on Android the :engine:android module wraps it in a shared library of the same name.
add_library(tembra_engine_core STATIC
    src/engine_info.cpp
    src/third_party_check.cpp
    src/tuner/band_pass.cpp
    src/tuner/mcleod_pitch_detector.cpp
    src/tuner/pitch_smoother.cpp
    src/tuner/level_gate.cpp
    src/tuner/tuner_analyzer.cpp
    src/tuner/tone_generator.cpp
    src/tuner/wav_decoder.cpp
    src/tuner/sample_player.cpp
    src/tuner/tuner_abi.cpp
    src/platform/null_audio_device.cpp
    src/platform/synthetic_audio_device.cpp
)
# Core, metronome, transport, timeline and mixer sources are globbed (feature 004, research R16; feature 009, R2);
# CONFIGURE_DEPENDS re-runs CMake when files appear.
file(GLOB TEMBRA_CORE_SOURCES CONFIGURE_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/src/core/*.cpp)
file(GLOB TEMBRA_METRONOME_SOURCES CONFIGURE_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/src/metronome/*.cpp)
file(GLOB TEMBRA_TRANSPORT_SOURCES CONFIGURE_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/src/transport/*.cpp)
file(GLOB TEMBRA_TIMELINE_SOURCES CONFIGURE_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/src/timeline/*.cpp)
file(GLOB TEMBRA_MIXER_SOURCES CONFIGURE_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/src/mixer/*.cpp)
# Feature 010: the capture path (the input source, the take recorder, the WAV writer, the capture ABI).
file(GLOB TEMBRA_CAPTURE_SOURCES CONFIGURE_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/src/capture/*.cpp)
# Feature 013: the effects, their racks and pool and the revision-9 ABI (contracts/engine-c-abi-v9.md "Build").
file(GLOB TEMBRA_EFFECTS_SOURCES CONFIGURE_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/src/effects/*.cpp)
# Feature 014: the drums (the kits, the table, the scheduler, the voices, the taps and the revision-12 ABI;
# contracts/engine-c-abi-v12.md "Build").
file(GLOB TEMBRA_DRUMS_SOURCES CONFIGURE_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/src/drums/*.cpp)
# Feature 015: automation (the curves' evaluation, the strips' and the effects' followers, the host's table and the
# revision-13 ABI; specs/015-automation/contracts/engine-c-abi-v13.md "Build").
file(GLOB TEMBRA_AUTOMATION_SOURCES CONFIGURE_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/src/automation/*.cpp)
target_sources(tembra_engine_core PRIVATE
    ${TEMBRA_CORE_SOURCES} ${TEMBRA_METRONOME_SOURCES}
    ${TEMBRA_TRANSPORT_SOURCES} ${TEMBRA_TIMELINE_SOURCES} ${TEMBRA_MIXER_SOURCES} ${TEMBRA_CAPTURE_SOURCES}
    ${TEMBRA_EFFECTS_SOURCES} ${TEMBRA_DRUMS_SOURCES} ${TEMBRA_AUTOMATION_SOURCES}
)
# A hit's frame is a closed form in doubles that the Kotlin side and the tests evaluate too (ABI rule 3): the scheduler's
# unit is compiled without contraction, so a fused multiply-add never moves a frame by one against them.
set_source_files_properties(${CMAKE_CURRENT_SOURCE_DIR}/src/drums/drum_scheduler.cpp PROPERTIES COMPILE_OPTIONS "-ffp-contract=off")
# The effects are per-sample DSP: debug apps and the host test build pass no optimisation flag, and unoptimised they
# would make the device lanes crackle and the timing test meaningless, so these sources are built at -O2 in every
# configuration (research R19; plan, Complexity #3). A later -O flag of a release configuration still wins.
set_source_files_properties(${TEMBRA_EFFECTS_SOURCES} PROPERTIES COMPILE_OPTIONS "-O2")
# The same for automation: a moving curve is evaluated every 32 frames for every setting that follows one (a power and
# a root a step), on the callback beside the effects.
set_source_files_properties(${TEMBRA_AUTOMATION_SOURCES} PROPERTIES COMPILE_OPTIONS "-O2")
# The same for the time-stretching of clips (specs/009-timeline-arranger/contracts/clip-tempo.md): unoptimised it is
# slower than real time on a phone, and a debug app would play silence at any tempo but a clip's own.
set_source_files_properties(${CMAKE_CURRENT_SOURCE_DIR}/src/timeline/stretch_reader.cpp PROPERTIES COMPILE_OPTIONS "-O2")
set_target_properties(tembra_engine_core PROPERTIES OUTPUT_NAME tembra_engine)
target_include_directories(tembra_engine_core PUBLIC ${CMAKE_CURRENT_SOURCE_DIR}/include)
target_include_directories(tembra_engine_core PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/src
    ${CMAKE_CURRENT_SOURCE_DIR}/third_party/miniaudio
    ${CMAKE_CURRENT_SOURCE_DIR}/third_party/dr_libs
    ${CMAKE_CURRENT_SOURCE_DIR}/third_party/signalsmith-stretch
)
# The test hook that swaps the platform device exists only in test builds.
target_compile_definitions(tembra_engine_core PRIVATE $<$<BOOL:${TEMBRA_BUILD_TESTS}>:TEMBRA_BUILD_TESTS>)
# PUBLIC: the cinterop and JNI consumers see the same TEMBRA_TRACING value as the engine.
target_compile_definitions(tembra_engine_core PUBLIC $<$<BOOL:${TEMBRA_TRACING}>:TEMBRA_TRACING=1>)
# miniaudio contributes its resampler and, since feature 009 (research R5), its WAV, FLAC and MP3 decoders to the
# engine: no device I/O, encoding or generation.
target_compile_definitions(tembra_engine_core PRIVATE MA_NO_DEVICE_IO MA_NO_ENCODING MA_NO_GENERATION)
# The analysis thread and the synthetic device use std::thread.
find_package(Threads REQUIRED)
target_link_libraries(tembra_engine_core PUBLIC Threads::Threads)

# Oboe (Apache-2.0) is provided by Prefab from the :engine:android Gradle module on Android only.
if(ANDROID)
    find_package(oboe REQUIRED CONFIG)
    target_link_libraries(tembra_engine_core PUBLIC oboe::oboe)
    target_sources(tembra_engine_core PRIVATE src/platform/android/oboe_audio_device.cpp)
    # The callback thread's performance-hint session: the system's functions are looked up at run time.
    target_sources(tembra_engine_core PRIVATE src/platform/android/callback_hint.cpp)
    target_link_libraries(tembra_engine_core PUBLIC ${CMAKE_DL_LIBS})
    # The tracing facade's ATrace binding (feature 007): inert stubs unless TEMBRA_TRACING is on.
    target_sources(tembra_engine_core PRIVATE src/platform/trace_android.cpp)
    if(TEMBRA_TRACING)
        target_link_libraries(tembra_engine_core PUBLIC android)
    endif()
else()
    # The os_signpost binding (iOS and the macOS host test build); inert stubs unless TEMBRA_TRACING is on.
    target_sources(tembra_engine_core PRIVATE src/platform/trace_apple.c)
endif()

if(IOS)
    # RemoteIO through the Core Audio C API (research R3); the frameworks propagate to the Kotlin/Native link.
    target_sources(tembra_engine_core PRIVATE src/platform/apple/remote_io_audio_device.cpp)
    target_link_libraries(tembra_engine_core PUBLIC "-framework AudioToolbox" "-framework CoreAudio")
endif()

if(TEMBRA_BUILD_TESTS)
    enable_testing()
    add_subdirectory(tests)
endif()
