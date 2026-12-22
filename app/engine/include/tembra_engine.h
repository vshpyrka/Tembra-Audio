/*
 * Tembra Audio engine C ABI, revision 13.
 *
 * This header is the only interface the Kotlin side ever sees (JNI shim on Android, cinterop on
 * iOS). Rules: plain C, no C++ types, no callbacks into the host, every returned pointer has static
 * storage and is never freed by the caller, every function is safe from any thread that is not an
 * audio callback and nothing here is ever called on one. Revision 1 (descriptor functions) is
 * specs/001-project-scaffold/contracts/engine-c-abi.md; revision 2 (the tuner) is
 * specs/003-instrument-tuner/contracts/engine-c-abi-v2.md; revision 3 (the metronome: TEMBRA_ERR_SILENT,
 * TEMBRA_AUDIO_METRONOME and the tembra_metronome_* functions; every revision 2 function unchanged) is
 * specs/004-metronome/contracts/engine-c-abi-v3.md; revision 4 (the tuner's noise gate: tembra_tuner_set_gate and
 * the input_level_db and gate_open fields of tembra_pitch_reading; every revision 3 function unchanged) is
 * specs/006-tuner-noise-gate/contracts/engine-c-abi-v4.md; revision 5 (the audio-thread health counters:
 * tembra_audio_health and tembra_engine_audio_health; every revision 4 function unchanged) is
 * specs/007-performance-pipeline/contracts/engine-audio-health.md; revision 6 (the project transport:
 * TEMBRA_AUDIO_TRANSPORT, the tembra_transport_* and tembra_clip_source_* functions, the offline tembra_audio_inspect and
 * tembra_audio_overview_build, and the avg_us, starvation and clips_active fields of tembra_audio_health; every
 * revision 5 function unchanged) is specs/009-timeline-arranger/contracts/engine-c-abi-v6.md; revision 7 (microphone
 * recording on the timeline: the duplex transport with tembra_transport_arm/disarm/set_monitor, the takes with
 * tembra_transport_record_start/cancel/stop, the tembra_capture_* telemetry, tembra_storage_free_bytes, TEMBRA_ERR_IO, the
 * count_in_beats_left and recording fields of tembra_transport_snapshot and the input_overruns, record_backlog and
 * input_xruns fields of tembra_audio_health; every revision 6 function unchanged) is
 * specs/010-timeline-recording/contracts/engine-c-abi-v7.md; revision 8 (the mixer: the lock-free tembra_mixer_set_track /
 * set_pan / set_master / set_metering, the tembra_mixer_read telemetry and tembra_mixer_reset_clip, TEMBRA_MIXER_MASTER_INDEX,
 * the master_clips field of tembra_audio_health; tembra_transport_set_track and set_master keep their signatures and
 * forward to the lock-free path; every revision 7 function unchanged) is specs/012-mixer/contracts/engine-c-abi-v8.md;
 * revision 9 (effects: the pooled tembra_effect_* objects, the racks of the tracks and of the master with tembra_rack_set /
 * set_enabled, the lock-free settings, the tembra_effects_watch / read telemetry and the broken_output field of
 * tembra_audio_health; every revision 8 function unchanged, and a project without effects renders bit for bit as it did)
 * is specs/013-track-effects/contracts/engine-c-abi-v9.md; revision 10 (the live spectrum of the sound that enters a
 * watched equaliser: tembra_effects_read_spectrum and TEMBRA_EFFECT_SPECTRUM_MAX_BANDS; every revision 9 function
 * unchanged, and no sample of the output changes) is the section "Revision 10" of the same contract; revision 11 (clips
 * that follow the tempo: the tempo_bpm field of tembra_clip_state, and tembra_transport_set_tempo keeps the position in
 * beats; a clip with tempo_bpm 0 renders as it did) is specs/009-timeline-arranger/contracts/clip-tempo.md; revision 12
 * (drums: the kits of tembra_drum_sound_load, the drum table of tembra_transport_set_drums with its tracks and pattern
 * clips, pad taps through tembra_drum_trigger, the repeat of a pattern's bars through tembra_transport_set_repeat, the
 * tembra_drums_read telemetry, and the late_hits, inexact_passages and drum_voices_max fields of tembra_audio_health,
 * which grows from 64 to 72 bytes; every revision 11 function unchanged, and with no drum table and no repeat rule the
 * engine renders bit for bit as it did) is
 * specs/014-drum-sequencer/contracts/engine-c-abi-v12.md; revision 13 (automation: the curves of
 * tembra_automation_set and tembra_automation_replace, which a track's volume and pan, the master's volume and the
 * settings of effects follow by the place of the playhead, the tembra_automation_read telemetry, and the
 * automation_late and automation_curves_max fields of tembra_audio_health, which grows from 72 to 80 bytes; every
 * revision 12 function unchanged, and with no curve the engine renders bit for bit as it did) is
 * specs/015-automation/contracts/engine-c-abi-v13.md.
 */
#ifndef TEMBRA_ENGINE_H
#define TEMBRA_ENGINE_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* ABI revision of this header. Incremented whenever a function is added, removed or changed. */
#define TEMBRA_ENGINE_ABI_VERSION 13u
uint32_t tembra_engine_abi_version(void);

/* Human-readable engine name, e.g. "Tembra Engine". Static storage. */
const char* tembra_engine_name(void);

/* Engine semantic version "major.minor.patch", e.g. "0.4.0". Static storage. */
const char* tembra_engine_version(void);

/*
 * One-line description: "<name> <version> (<lib> <ver>; <lib> <ver>; ...)".
 * Lists every third-party native library compiled into the engine with its version.
 * Static storage, ASCII, no trailing newline.
 */
const char* tembra_engine_describe(void);

/* Every command below returns TEMBRA_OK or a negative tembra_error. */
enum tembra_error {
    TEMBRA_OK = 0,
    TEMBRA_ERR_STATE = -1,    /* the command is not allowed in the current audio state */
    TEMBRA_ERR_DEVICE = -2,   /* the platform stream could not open (no permission, no device) */
    TEMBRA_ERR_ARGUMENT = -3, /* null pointer or a value outside its range */
    TEMBRA_ERR_DECODE = -4,   /* the bytes are not a WAV dr_wav can decode */
    TEMBRA_ERR_SILENT = -5,   /* the file decodes but holds no sound above -60 dBFS */
    TEMBRA_ERR_IO = -6        /* revision 7: a file could not be created or written */
};

/*
 * At most one stream is open: listening, a tone, the metronome and the transport never overlap (spec FR-006 of
 * feature 003; data-model.md §6). TRANSPORT (revision 6) means the output stream is open for a project, stopped or
 * playing; tembra_transport_open returns TEMBRA_ERR_STATE unless IDLE, and tembra_tuner_start, tembra_tone_start,
 * tembra_sample_play, tembra_metronome_start and tembra_metronome_preview return TEMBRA_ERR_STATE while TRANSPORT.
 * Capture (revision 7) is a mode of TRANSPORT: tembra_transport_arm opens the input beside the output and the state
 * stays TRANSPORT; tembra_capture_read says whether the input is armed, pre-rolling, recording or monitoring.
 */
enum tembra_audio_state {
    TEMBRA_AUDIO_IDLE = 0,
    TEMBRA_AUDIO_LISTENING = 1,
    TEMBRA_AUDIO_TONE = 2,
    TEMBRA_AUDIO_METRONOME = 3,
    TEMBRA_AUDIO_TRANSPORT = 4
};
uint32_t tembra_audio_state(void); /* atomic read */

/* --- Microphone analysis (research R1, R4) --- */
typedef struct tembra_tuner_config {
    uint32_t window_frames;     /* 4096 */
    uint32_t hop_frames;        /* 1024; must divide window_frames */
    float    min_hz;            /* 50 */
    float    max_hz;            /* 1400 */
    float    clarity_threshold; /* 0.5: below it the reading is "no pitch" */
    float    peak_ratio;        /* 0.9: MPM first-peak rule */
    uint32_t median_size;       /* 5 */
    float    watchdog_seconds;  /* 5: stop capture when tembra_tuner_read is not called for this long; 0 disables */
} tembra_tuner_config;
void    tembra_tuner_default_config(tembra_tuner_config* out);
int32_t tembra_tuner_start(const tembra_tuner_config* config); /* allocates, opens the input stream, starts the analysis thread */
void    tembra_tuner_stop(void);                               /* joins the thread, closes the stream, frees; idempotent */

typedef struct tembra_pitch_reading {
    uint64_t sequence;     /* +1 per analysed hop; 0 before the first hop */
    uint32_t state;        /* tembra_audio_state at the time of the read */
    uint32_t sample_rate;  /* actual input stream rate */
    float    frequency_hz; /* smoothed estimate; meaningful only when has_pitch */
    float    clarity;      /* NSDF peak height 0..1 */
    float    input_peak;   /* linear peak of the last hop before the pre-filter, 0..1 */
    float    input_level_db; /* RMS of the analysis window after the pre-filter, in dB below full scale; floor -120 */
    uint8_t  has_pitch;    /* 0 = resting (silence, noise, out of range, low clarity, held back by the gate) */
    uint8_t  synthetic;    /* 1 while a test signal feeds the analyzer */
    uint8_t  gate_open;    /* 1 while sound is being read (no gate, or the gate is open); 0 while it is held back */
} tembra_pitch_reading;
void    tembra_tuner_read(tembra_pitch_reading* out); /* lock-free seqlock read; also the watchdog heartbeat */

/* --- Noise gate (feature 006, research R1-R5) --- */
int32_t tembra_tuner_set_gate(uint32_t enabled, float open_db);
        /* Allowed in every audio state. The value is kept for the life of the engine: a running analysis uses it from
           its next hop, and every later tembra_tuner_start / tembra_tuner_start_test_signal from its first hop.
           enabled == 0: no gate (open_db is ignored). enabled != 0: open_db must be finite and within -120..0,
           otherwise TEMBRA_ERR_ARGUMENT and the previous value stays. Initially: no gate. */

/* --- Test signal: a generated tone in place of the microphone (research R16; debug tooling, all builds) --- */
typedef struct tembra_test_signal {
    double   frequency_hz;     /* already includes the cents offset */
    float    amplitude;        /* peak of the mix, 0..1 (0.5) */
    uint32_t harmonics;        /* number of partials including the fundamental (5) */
    float    fundamental_gain; /* fundamental relative to the second harmonic (0.25 = -12 dB) */
} tembra_test_signal;
int32_t tembra_tuner_start_test_signal(const tembra_tuner_config* config, const tembra_test_signal* signal); /* as tembra_tuner_start but with the synthetic device */

/* --- Reference sounds (research R5) --- */
int32_t tembra_tone_start(double frequency_hz, uint32_t duration_ms);  /* sine; duration 0 = loop until stopped; same frequency re-arms */
int32_t tembra_sample_load_wav(const uint8_t* bytes, uint32_t length); /* decodes with dr_wav on the calling thread; returns handle >= 0 or error */
int32_t tembra_sample_play(int32_t handle, uint32_t loop);             /* loop 0 = once in full, 1 = seamless loop */
void    tembra_sample_unload(int32_t handle);                          /* never while playing that handle: stop first */
void    tembra_tone_stop(void);                                        /* stops a sine or a sample with a 5 ms release; idempotent */

/* --- Metronome (research R1-R5, R7) --- */
enum tembra_click_level { TEMBRA_CLICK_SUB = 0, TEMBRA_CLICK_CLICK = 1, TEMBRA_CLICK_ACCENT = 2 };
enum tembra_click_sound {
    TEMBRA_SOUND_CLASSIC_WOOD = 0,
    TEMBRA_SOUND_808_RIM = 1,
    TEMBRA_SOUND_DIGITAL_BEEP = 2,
    TEMBRA_SOUND_COWBELL = 3,
    TEMBRA_SOUND_MECHANICAL = 4,
    TEMBRA_SOUND_CUSTOM = 5
};

/* The bar as a flat list of tick levels, computed in Kotlin (research R2). */
typedef struct tembra_metronome_grid {
    double   bpm;             /* 40..240; the beat is the signature's lower-number note */
    uint32_t ticks_per_beat;  /* 1, 2, 3 or 4 */
    uint32_t ticks_per_bar;   /* beats x ticks_per_beat, 1..32 */
    uint8_t  levels[32];      /* tembra_click_level per tick, tick 0 = beat 1 */
} tembra_metronome_grid;
int32_t tembra_metronome_set_grid(const tembra_metronome_grid* grid); /* any state; published to the renderer; applies from the next block (R1 maps the position) */
int32_t tembra_metronome_select_sound(uint32_t sound);                /* tembra_click_sound; TEMBRA_SOUND_CUSTOM needs a loaded custom sound (else TEMBRA_ERR_STATE) */

/* What the custom sound preparation kept (research R4). */
typedef struct tembra_custom_sound_info {
    uint32_t source_rate;     /* as decoded */
    uint32_t source_channels;
    uint32_t source_bits;     /* 32 for float */
    uint32_t kept_frames;     /* after onset alignment and the 2 s cap, at the source rate */
    float    trimmed_ms;      /* leading silence removed */
    float    kept_ms;
} tembra_custom_sound_info;
int32_t tembra_metronome_load_custom_sound(const char* wav_path, tembra_custom_sound_info* out_info);
        /* decodes (dr_wav, first 30 s) and prepares on the calling thread; publishes the custom click set (R4);
           TEMBRA_ERR_ARGUMENT (null / cannot open), TEMBRA_ERR_DECODE (not PCM WAV), TEMBRA_ERR_SILENT */
void    tembra_metronome_unload_custom_sound(void);  /* falls back to Classic Wood if custom was selected */

int32_t tembra_metronome_start(void);  /* opens the output stream, prepares the built-in sets at its rate on first open, state METRONOME, beat 1 at frame 0 of the first block (R1) */
void    tembra_metronome_stop(void);   /* 5 ms release, closes the stream, state IDLE; idempotent (R1, R5) */
int32_t tembra_metronome_preview(uint32_t level);  /* one click of the selected sound at `level`; IDLE only; state TONE until it ends */
void    tembra_metronome_set_output_latency_ns(int64_t nanos);  /* iOS reports AVAudioSession.outputLatency + ioBufferDuration; Android passes 0 = ask the device (R7) */

/* The last emitted tick, latency-compensated for the beat light (research R7). */
typedef struct tembra_metronome_tick {
    uint64_t tick_index;      /* +1 per emitted tick since start; 0 before the first */
    uint32_t beat_index;      /* 0-based beat of the last emitted tick */
    uint32_t level;           /* tembra_click_level of that tick */
    int64_t  audible_in_ns;   /* when that tick reaches the listener, relative to now (negative = already audible) */
    int64_t  beat_period_ns;  /* 60e9 / bpm at the time of the tick */
    uint32_t running;         /* 1 while state == METRONOME */
    uint32_t sample_rate;     /* stream rate */
} tembra_metronome_tick;
void    tembra_metronome_read(tembra_metronome_tick* out);  /* lock-free seqlock read; computes audible_in_ns against the monotonic clock at call time */

/* --- Audio-thread health (feature 007, contracts/engine-audio-health.md; revision 6 fields appended) --- */
typedef struct tembra_audio_health {
    uint64_t callbacks;     /* total render and capture callbacks since stream start      */
    uint32_t last_us;       /* duration of the most recent callback, microseconds         */
    uint32_t max_us;        /* maximum callback duration since stream start               */
    uint32_t over_budget;   /* callbacks whose duration exceeded the buffer period        */
    uint32_t xruns;         /* underruns + overruns reported by the platform stream       */
    uint8_t  realtime;      /* 1 when the audio thread holds real-time status             */
    uint8_t  _reserved[3];
    uint32_t avg_us;        /* revision 6: mean callback duration since stream start, microseconds */
    uint32_t starvation;    /* revision 6: clip fifos found dry by the callback since the transport opened */
    uint32_t clips_active;  /* revision 6: clips rendered in the last block                        */
    uint32_t input_overruns; /* revision 7: captured frames lost (a full fifo, a short read after warm-up) since the arm */
    uint32_t record_backlog; /* revision 7: the largest count of captured frames waiting in the fifo since the take began */
    uint32_t input_xruns;    /* revision 7: the input stream's own xrun count on Android; 0 on iOS */
    uint32_t master_clips;   /* revision 8: blocks in which the master clamp engaged since the transport opened (fills revision 7's padding) */
    uint32_t broken_output;  /* revision 9: blocks whose output held a value that was not a number and was replaced by silence (expected 0) */
    uint32_t late_hits;      /* revision 12: drum hits that could not begin at their frame since the transport opened (more than 32 in one stretch of a block, or a sound without a sample; expected 0); in the word revision 9 kept free */
    uint32_t inexact_passages; /* revision 12: wraps of the repeat at which a source had no prepared audio since the transport opened (expected 0) */
    uint32_t drum_voices_max;  /* revision 12: the largest number of drum voices sounding in one block since the transport opened */
    uint32_t automation_late;  /* revision 13: sudden changes of sounding settings first written more than 48 frames after their place since the transport opened (expected 0) */
    uint32_t automation_curves_max; /* revision 13: the most entries in an automation table the callback applied since the transport opened; sizeof == 80 */
} tembra_audio_health;
/* Non-real-time. Copies the counters into *out (the callback writes them with atomic stores; the xrun count is
   sampled from the platform stream on the calling thread). Returns 0, -1 when no stream is open, or
   TEMBRA_ERR_ARGUMENT for a null pointer. The engine is process-wide, hence no handle argument. */
int32_t tembra_engine_audio_health(tembra_audio_health* out);

/* --- Project transport (revision 6, specs/009-timeline-arranger/contracts/engine-c-abi-v6.md; research R2-R7) --- */
typedef struct tembra_transport_config {
    uint32_t reserved;              /* 0; room for later options */
} tembra_transport_config;

int32_t tembra_transport_open(const tembra_transport_config* config);   /* IDLE -> TRANSPORT: opens the output at the device rate, creates the renderer, position 0, stopped */
void    tembra_transport_close(void);                                    /* pauses with the 5 ms release, joins the streamer, closes the stream -> IDLE; idempotent */

int32_t tembra_transport_set_tempo(uint32_t bpm, uint32_t beats_per_bar, uint32_t beat_unit);  /* 40..240, 1..32, 4|8; applies at the next block; keeps the position in beats (revision 11; not while a take or its count-in runs); re-anchors the click */
int32_t tembra_transport_set_track(uint32_t index, float gain_linear, uint32_t audible);      /* fast path: one track's gain target (0..2.0) and audibility without a new arrangement */
int32_t tembra_transport_set_master(float gain_linear);                                       /* 0..1; smoothed over 10 ms */
int32_t tembra_transport_set_metronome(uint32_t enabled);                                     /* 1: the click joins the mix at the next beat, anchored; 0: releases the voice */

int32_t tembra_transport_play(void);                /* primes every clip within 2 s of the position (blocking, control thread, target < 50 ms), then starts; ERR_STATE unless TRANSPORT */
int32_t tembra_transport_pause(void);               /* 5 ms release, keeps the position; idempotent while stopped */
int32_t tembra_transport_seek_beats(double beats);  /* any TRANSPORT state; playing: silent re-prime and resume from the new position within 100 ms; stopped: moves the position */

/* The arrangement: the derived real-time view of the project (Constitution V); the Kotlin document stays the authority. */
#define TEMBRA_MAX_TRACKS 64u
#define TEMBRA_MAX_CLIPS  1024u

typedef struct tembra_track_state { float gain_linear; uint32_t audible; } tembra_track_state;

typedef struct tembra_clip_state {
    uint32_t track;          /* index into tracks */
    int32_t  source;         /* clip source handle (tembra_clip_source_open) */
    double   start_beats;    /* position in beats of the beat unit */
    int64_t  offset_frames;  /* into the source, at the source rate */
    int64_t  length_frames;  /* at the source rate; > 0 */
    uint32_t tempo_bpm;      /* revision 11: 40..240, the tempo the audio was made at: the clip keeps its beats, stretched with its pitch kept; 0: it plays at its own speed */
    uint32_t reserved;       /* revision 11: 0 */
} tembra_clip_state;

typedef struct tembra_arrangement {
    uint32_t           track_count;              /* <= 64 */
    uint32_t           clip_count;               /* <= 1024 */
    tembra_track_state tracks[TEMBRA_MAX_TRACKS];
    tembra_clip_state  clips[TEMBRA_MAX_CLIPS];  /* any order; the engine sorts by start per track */
} tembra_arrangement;
/* Validated (ERR_ARGUMENT: counts within bounds, every track < track_count, every source an open handle,
   offset + length <= source frames, start_beats >= 0, tempo_bpm 0 or 40..240, gains finite), copied into a triple-buffer snapshot; applies at
   the next block. Two clips on one track may overlap after a tempo change when one plays at its own speed: the later
   start takes precedence. */
int32_t tembra_transport_set_arrangement(const tembra_arrangement* arrangement);

/* --- Clip sources (opened on the host's IO thread, never on the callback) --- */
enum tembra_audio_format { TEMBRA_FORMAT_UNKNOWN = 0, TEMBRA_FORMAT_WAV = 1, TEMBRA_FORMAT_FLAC = 2, TEMBRA_FORMAT_MP3 = 3 };

typedef struct tembra_clip_info { uint32_t channels; uint32_t sample_rate; int64_t frames; uint32_t format; } tembra_clip_info; /* format: tembra_audio_format */

int32_t tembra_clip_source_open(const char* path, tembra_clip_info* out_info);  /* ma_decoder on the file: f32, source channels, output at the stream rate; MP3 with a seek table; returns handle >= 0 or ERR_DECODE / ERR_ARGUMENT; allowed in IDLE and TRANSPORT */
void    tembra_clip_source_close(int32_t handle);                                /* error-free; refused silently while an arrangement references it (the host removes it first) */

/* --- Transport telemetry --- */
typedef struct tembra_transport_snapshot {
    uint32_t playing;
    int64_t  position_frames;      /* at block start, stream rate */
    double   position_beats;       /* position_frames through the tempo map */
    double   audible_seconds;      /* position + elapsed since block - output latency, at call time */
    int64_t  block_time_ns;        /* monotonic time of the block that produced position_frames */
    int64_t  latency_ns;           /* the output latency used */
    uint32_t sample_rate;
    int32_t  count_in_beats_left;  /* revision 7: beats of a running count-in still to sound, down to 1; -1 when no pre-roll runs */
    uint32_t recording;            /* revision 7: 1 while a take captures */
} tembra_transport_snapshot;

void tembra_transport_read(tembra_transport_snapshot* out);  /* lock-free seqlock read, safe every frame; zeros when not TRANSPORT */

/* --- Offline audio tools (any thread, no stream needed) --- */
typedef struct tembra_audio_info { uint32_t format; uint32_t channels; uint32_t sample_rate; int64_t frames; } tembra_audio_info;

int32_t tembra_audio_inspect(const char* path, tembra_audio_info* out);          /* opens and closes a decoder; ERR_DECODE for anything miniaudio cannot read */
int32_t tembra_audio_overview_build(const char* path, const char* out_path);     /* decodes once, writes the .peaks file (header "TPK1", int8 min/max per channel at 256/1024/4096/16384 frames per bucket); flushes the header every 10 s of audio; returns when complete */

/* --- Capture, takes and monitoring (revision 7, specs/010-timeline-recording/contracts/engine-c-abi-v7.md; research R1-R12) --- */

/* Arming: the input half of the transport's stream (research R2 on Android: a second Oboe stream read non-blocking in the
   output callback; R3 on iOS: bus 1 of the RemoteIO unit, which restarts the unit). The input opens at the stream rate with
   the device's channel count clamped to max_channels, without voice processing (FR-002). */
typedef struct tembra_capture_config {
    uint32_t max_channels;  /* 1 or 2 */
    uint32_t reserved;      /* 0 */
} tembra_capture_config;

int32_t tembra_transport_arm(const tembra_capture_config* config);  /* TRANSPORT only (ERR_STATE); opens the input beside the output, starts the meter; ERR_DEVICE when the input cannot open; idempotent while armed */
void    tembra_transport_disarm(void);                                /* ends a running take (kept, finalised synchronously), turns monitoring off, closes the input; idempotent */
int32_t tembra_transport_set_monitor(uint32_t enabled, uint32_t track_index); /* ERR_STATE unless armed; ERR_ARGUMENT unless track_index < track_count; the engine clears it on every output reopen and reports the clear in the capture snapshot */
void    tembra_capture_set_input_latency_ns(int64_t nanos);           /* iOS reports AVAudioSession.inputLatency + ioBufferDuration; 0 = ask the device (Android); any state, kept for the engine's life */

/* Takes (research R6, R9, R10, R11). */
typedef struct tembra_record_config {
    const char* wav_path;        /* created (truncated) on the control thread; 24-bit PCM, the input's channels, the stream rate */
    uint32_t    track_index;     /* the armed track; its clips at or after the take start are silent while recording */
    uint32_t    count_in_beats;  /* 0 = none; ignored while playing */
    int64_t     max_frames;      /* the engine ends the take itself at this length (30 min) */
    uint64_t    min_free_bytes;  /* the engine ends the take itself below this free space (50 MB) */
} tembra_record_config;

int32_t tembra_transport_record_start(const tembra_record_config* config);
/* armed only (ERR_STATE); a take already running → ERR_STATE; file cannot be created → ERR_IO.
   Stopped: the clock moves to start − count_in frames, a pre-roll runs with the click forced on and no clip rendered,
   and at `start` playback and capture begin together on the downbeat (sample-accurate: the block is split at `start`).
   Playing: capture begins at the next block boundary; no pre-roll. The first alignment_frames captured frames are discarded (R9). */

int32_t tembra_transport_record_cancel(void);  /* pre-roll only: pauses, restores the position, deletes the file; ERR_STATE otherwise */

enum tembra_take_stop_reason {
    TEMBRA_TAKE_STOP_USER = 0,
    TEMBRA_TAKE_STOP_MAX_LENGTH = 1,
    TEMBRA_TAKE_STOP_DISK_FULL = 2,
    TEMBRA_TAKE_STOP_INPUT_LOST = 3,
    TEMBRA_TAKE_STOP_TRANSPORT_CLOSED = 4,
    TEMBRA_TAKE_STOP_WRITE_FAILED = 5
};

typedef struct tembra_take_info {
    int64_t  start_frames;      /* transport frame of the first kept sample (the downbeat, or the block where capture began) */
    double   start_beats;       /* start_frames through the tempo map */
    int64_t  frames;            /* kept frames; 0 = discarded (shorter than 0.01 s; the file is deleted) */
    uint32_t channels;
    uint32_t sample_rate;
    int64_t  alignment_frames;  /* discarded at the start */
    uint32_t stop_reason;       /* tembra_take_stop_reason */
} tembra_take_info;

int32_t tembra_transport_record_stop(tembra_take_info* out);
/* ends capture at the next block (the take keeps its last sample; monitoring is untouched), drains the recorder,
   finalises the WAV header, fills `out`; blocks for at most 1 s (the FIFO holds 4 s but the drain is a memcpy and a write);
   ERR_STATE when no take runs and none has ended since the last collection. When the engine ended the take itself
   (stop_reason in the snapshot ≠ USER and recording == 0, or the transport closed under it), the host still calls
   record_stop to collect `out`. Playback continues after the stop; the host pauses if it wants to. */

/* Telemetry (research R7, R8). */
typedef struct tembra_capture_snapshot {
    uint32_t armed, recording, pre_roll, monitoring;
    uint32_t input_channels, sample_rate;
    float    peak[2];            /* max |x| over the last 64 ms per channel; 0 when silent */
    uint32_t clipped;            /* sticky: |x| ≥ 0.9999 seen since the last reset */
    int64_t  frames_captured;    /* kept frames so far; grows during a take */
    int64_t  take_start_frames;
    int64_t  alignment_frames;
    int64_t  input_latency_ns, output_latency_ns;
    uint32_t stop_reason;        /* set when the engine ended the take itself; USER otherwise */
    uint32_t input_overruns;     /* FIFO-full and post-warm-up short reads since arm */
    uint32_t backlog_frames;     /* frames waiting in the FIFO at the last block */
} tembra_capture_snapshot;

void tembra_capture_read(tembra_capture_snapshot* out);   /* seqlock read, safe every frame; zeros when not armed */
void tembra_capture_reset_clip(void);                     /* clears `clipped` */

typedef struct tembra_peak_bucket { int8_t min[2]; int8_t max[2]; } tembra_peak_bucket;  /* the .peaks base level: 256 frames */
uint32_t tembra_capture_read_peaks(uint64_t from_index, tembra_peak_bucket* out, uint32_t max_count, uint64_t* out_next_index);
/* copies the buckets [from_index, count) into out (the ring keeps 1024); when from_index has been overwritten the copy starts at the
   oldest kept bucket and *out_next_index − returned > from_index tells the host it missed some (it repeats the previous bucket) */

int64_t tembra_storage_free_bytes(const char* path);      /* statvfs of the containing volume; any thread; −1 on error */

/* --- The mixer (revision 8, specs/012-mixer/contracts/engine-c-abi-v8.md; research R4-R6) --- */

/* Mixer parameters: lock-free, bounded, any host thread; never take the command mutex, so a fader step from the main
   thread cannot wait behind play or record-stop. TEMBRA_ERR_ARGUMENT for an index ≥ 64, a non-finite value or a value
   out of range; TEMBRA_ERR_STATE when the transport is not open; otherwise TEMBRA_OK. The callback applies a change at
   its next block through the strips' 10 ms ramps. Mono sources follow the centre-compensated constant-power pan law
   (1/1 at the centre, √2/0 at the extremes); stereo sources are balanced (the opposite side attenuates). */
int32_t tembra_mixer_set_track(uint32_t index, float gain_linear, float pan, uint32_t audible); /* gain 0..2.0; pan -1 (left) .. 1 (right) */
int32_t tembra_mixer_set_pan(uint32_t index, float pan);                                        /* -1..1; the gain and audibility kept */
int32_t tembra_mixer_set_master(float gain_linear);                                             /* 0..1; smoothed over 10 ms */
int32_t tembra_mixer_set_metering(uint32_t enabled);                                            /* 0 stops measuring; the next block publishes a zeroed snapshot */

#define TEMBRA_MIXER_MASTER_INDEX 64u

/* Meter telemetry: published once per callback block while metering is on, after the fader, pan and audibility of each
   strip and after the master gain and clamp (the click is not metered). */
typedef struct tembra_mix_snapshot {
    uint64_t block;            /* the callback block the record was published on */
    uint32_t track_count;      /* tracks of the arrangement; entries above it are zero */
    uint32_t metering;         /* 1 while measuring */
    float    peak[TEMBRA_MAX_TRACKS][2];   /* max |x| over the last 64 ms per side */
    float    rms[TEMBRA_MAX_TRACKS][2];    /* root mean square over a 300 ms window per side */
    float    master_peak[2];   /* after the master gain and the clamp */
    float    master_rms[2];
    uint64_t clip_mask;        /* bit i set while strip i's latch is lit (|x| ≥ 0.9999 on either side) */
    uint32_t master_clipped;   /* sticky: the clamp engaged, or full scale was reached, since the last reset */
} tembra_mix_snapshot;

void    tembra_mixer_read(tembra_mix_snapshot* out);  /* lock-free seqlock read, safe every frame; zeros when metering is off or the transport is closed */
int32_t tembra_mixer_reset_clip(uint32_t index);      /* 0..63 a strip, TEMBRA_MIXER_MASTER_INDEX the master; applied at the next block; ERR_STATE unless TRANSPORT */

/* --- Effects (revision 9, specs/013-track-effects/contracts/engine-c-abi-v9.md; research R5-R7, R13-R15) --- */

/* Every track (targets 0..63) and the master (TEMBRA_RACK_MASTER_INDEX) has a rack: an ordered chain of at most eight
   effects, processed before the track's strip (fader, pan, audibility) and, for the master, between the sum of the
   tracks and the master gain. The click passes no effect. Effects are objects of the open transport: closing it
   destroys every effect and clears every rack and watch slot. The settings of each kind, their order, ranges and
   defaults are specs/013-track-effects/contracts/effect-dsp.md. */
#define TEMBRA_RACK_MASTER_INDEX   64u   /* = TEMBRA_MIXER_MASTER_INDEX; tracks are 0..63 */
#define TEMBRA_RACK_MAX_EFFECTS     8u
#define TEMBRA_EFFECT_MAX_PARAMS   24u
#define TEMBRA_EFFECT_MAX_HANDLES 520u   /* 65 racks x 8 */
#define TEMBRA_EFFECT_WATCH_SLOTS   8u

#define TEMBRA_EFFECT_DISTORTION 1u      /* 5 settings: character, drive, tone, mix, output */
#define TEMBRA_EFFECT_EQ         2u      /* 24: per band b = 0..3 at 6*b + n: on, type, frequency, gain, width, slope */
#define TEMBRA_EFFECT_COMPRESSOR 3u      /* 6: threshold, ratio, attack, release, knee, make-up */
#define TEMBRA_EFFECT_REVERB     4u      /* 4: decay, pre-delay, damping, mix */
#define TEMBRA_EFFECT_DELAY      5u      /* 7: sync, time (ms), time (beats), feedback, damping, ping-pong, mix */

/* Create, destroy and rack: any host thread; they take the engine's effects mutex, never the command mutex, so a rack
   edit cannot wait behind play or record-stop. TEMBRA_ERR_STATE without an open transport. */
int32_t tembra_effect_create(uint32_t kind, const float* params, uint32_t count, uint32_t* out_handle);
        /* allocates, prepares at the transport's rate and touches every page of the effect's memory on the calling
           thread; the effect starts on, in no rack, at `params` (clamped; settings past `count` take their defaults);
           TEMBRA_ERR_ARGUMENT for an unknown kind, a count above the kind's settings, a value that is not a number, a
           null out_handle, or when TEMBRA_EFFECT_MAX_HANDLES effects exist; handles are never 0 */
int32_t tembra_effect_destroy(uint32_t handle);
        /* TEMBRA_ERR_STATE while a published rack names the handle; TEMBRA_ERR_ARGUMENT for a stale or unknown handle;
           the memory is freed by a later host call, two rendered blocks after the callback last saw it */
int32_t tembra_rack_set(uint32_t target, const uint32_t* handles, uint32_t count);
        /* the rack's order, first to last; count <= TEMBRA_RACK_MAX_EFFECTS (0 empties it); TEMBRA_ERR_ARGUMENT for a
           target above TEMBRA_RACK_MASTER_INDEX, a stale or unknown handle, a handle twice, or one another rack holds;
           the callback applies it at its next block: leaving and moved effects fade out, entering and moved ones fade
           in, at most 20 ms in all, without a click */

/* Switches and settings: any thread, lock-free (atomic stores into the handle's block of settings), under a
   microsecond. TEMBRA_ERR_ARGUMENT for a stale or unknown handle, an index beyond the kind's settings or a value that
   is not a number (nothing is stored); values are clamped to their ranges. The callback applies a change at its next
   block and smooths it. */
int32_t tembra_rack_set_enabled(uint32_t target, uint32_t enabled);   /* the rack's switch: a 10 ms fade of the whole rack */
int32_t tembra_effect_set_enabled(uint32_t handle, uint32_t enabled); /* the effect's switch: a 10 ms fade; it restarts clean */
int32_t tembra_effect_set_param(uint32_t handle, uint32_t index, float value);
int32_t tembra_effect_set_params(uint32_t handle, const float* values, uint32_t count); /* the first `count` settings as one set */

/* Readings: the callback writes, once per block, the readings of the effect watched in slot n into entry n. A
   compressor has both readings; a distortion has its input peak, with a reduction of 0 (the card lights the part of
   its curve the wave reaches); any other kind reads 0 and -120. */
typedef struct tembra_effect_levels {
    uint64_t block;                                   /* the render block that wrote it */
    float    reduction_db[TEMBRA_EFFECT_WATCH_SLOTS]; /* <= 0: the block's deepest gain reduction */
    float    input_db[TEMBRA_EFFECT_WATCH_SLOTS];     /* the block's input peak, -120 at silence */
    uint32_t active_mask;                             /* bit n: slot n's effect sounded this block */
    uint32_t _reserved;
} tembra_effect_levels;                               /* sizeof == 80 */

int32_t tembra_effects_watch(uint32_t slot, uint32_t handle);  /* slot 0..7; handle 0 clears the slot; any thread, lock-free */
void    tembra_effects_read(tembra_effect_levels* out);        /* lock-free seqlock read, safe every frame; zeros for an empty slot and while the transport is closed */

/* --- The live spectrum (revision 10, specs/013-track-effects/contracts/engine-c-abi-v9.md "Revision 10"; spec FR-073, FR-076) --- */

/* While the effect watched in a slot (tembra_effects_watch) is an equaliser in a rack that is being processed, the
   callback hands over the sound that ENTERS it, before the equaliser and whatever its switch: the mono sum (L + R) / 2,
   as the latest 4 096 samples every 1 024 frames. The callback does nothing else for it: no analysis, no allocation,
   no lock. A slot that is empty, names another kind of effect, or whose rack is not processed (the transport paused,
   the track idle, the rack off) hands over nothing, and a picture that stood is ended by one window of zeros. */
#define TEMBRA_EFFECT_SPECTRUM_MAX_BANDS 256u

int32_t tembra_effects_read_spectrum(uint32_t slot, float* out_db, uint32_t count);
        /* writes `count` levels in dB (1..TEMBRA_EFFECT_SPECTRUM_MAX_BANDS; the equaliser's plot asks for 96) of slot
           0..7's newest window: a Hann window, a 4 096-point transform, then band i, which runs from
           20 * 1000^(i / count) Hz to 20 * 1000^((i + 1) / count) Hz, reads the largest bin in it (a band narrower than
           one bin reads the bin that holds its centre; a band above half the stream's rate reads the floor) as
           20 * log10 of its amplitude, where a sine of full scale reads 0 dB, floored at -120. TEMBRA_OK; or
           TEMBRA_ERR_ARGUMENT for a slot >= 8, a null out_db or a count out of range, and then nothing is written.
           While the transport is closed, the slot is empty or holds no equaliser, every level is -120 and the result
           is TEMBRA_OK. Any ONE host thread at a time, never the main thread at the display's rate: the analysis runs
           on the calling thread (tens of microseconds) under a small mutex of its own that only this function takes;
           it never takes the command mutex or the effects mutex, never blocks the callback and allocates nothing. */

/* --- Drums (revision 12, specs/014-drum-sequencer/contracts/engine-c-abi-v12.md; research R1, R6-R8, R10-R13) --- */

/* A drum track plays one of four kits of eight sounds from the pattern clips that lie on it: a pattern of 1, 2 or 4
   bars of up to 20 steps, each step holding a level per sound. The table is the derived real-time view of the
   project's drums, as the arrangement is of its clips; places inside a pattern are step counts and every position on
   the timeline is in beats (Constitution V). The hits pass the track's rack and strip as a mono clip does. */
#define TEMBRA_DRUM_SOUNDS      8u    /* kick, snare, clap, closed hat, open hat, low tom, high tom, crash */
#define TEMBRA_DRUM_KITS        4u    /* studio, vintage, electro, lo-fi */
#define TEMBRA_DRUM_MAX_CLIPS 256u
#define TEMBRA_DRUM_MAX_BARS    4u
#define TEMBRA_DRUM_MAX_STEPS  20u
#define TEMBRA_DRUM_SOFT   1u         /* -12 dB (0.251); 0 is an empty step */
#define TEMBRA_DRUM_NORMAL 2u         /* -4 dB (0.631) */
#define TEMBRA_DRUM_ACCENT 3u         /* 0 dB */

typedef struct tembra_drum_track {      /* 52 bytes */
    uint32_t is_drum;        /* 1: the track at this index plays the kit */
    uint32_t token;          /* the track's identity; a change at an index releases its voices */
    uint32_t kit;            /* 0..3 */
    uint32_t swing;          /* 0..100 */
    uint32_t audible_mask;   /* bit n: sound n is neither muted nor silenced by a solo */
    float    gains[TEMBRA_DRUM_SOUNDS];  /* linear, 0..2 (silence .. +6 dB) */
} tembra_drum_track;

typedef struct tembra_pattern_clip {    /* 192 bytes */
    double   start_beats;
    double   length_beats;
    double   offset_beats;   /* into the pattern: whole bars, sent in beats */
    uint32_t track;          /* 0..63 */
    uint32_t bars;           /* 1, 2 or 4 */
    uint16_t steps[TEMBRA_DRUM_MAX_BARS][TEMBRA_DRUM_MAX_STEPS];  /* [bar][step]; bits 2n, 2n+1: the level of sound n */
} tembra_pattern_clip;

typedef struct tembra_drum_table {      /* 52 504 bytes */
    uint32_t version;        /* the host's counter; acknowledged in tembra_drum_state */
    uint32_t clip_count;     /* 0..256 */
    uint32_t steps_per_bar;  /* 1..20 (the app sends 8..20) */
    uint32_t _reserved;      /* 0 */
    double   beats_per_step; /* 0.25 or 0.5 */
    tembra_drum_track   tracks[TEMBRA_MAX_TRACKS];
    tembra_pattern_clip clips[TEMBRA_DRUM_MAX_CLIPS];
} tembra_drum_table;

typedef struct tembra_repeat_rule {     /* 32 bytes */
    double clip_start_beats;
    double clip_end_beats;
    double period_beats;     /* the pattern's length */
    double offset_beats;     /* the clip's offset into the pattern */
} tembra_repeat_rule;

typedef struct tembra_drum_state {      /* 32 bytes */
    uint32_t table_version;    /* the version of the table the last block rendered with */
    uint32_t triggers_served;  /* taps started since the transport opened */
    uint32_t repeat_armed;     /* 1 while the next span end will wrap */
    uint32_t passes;           /* wraps made since the rule was set */
    double   span_start_beats; /* the span the playhead is in; 0, 0 when it is in none */
    double   span_end_beats;
} tembra_drum_state;

int32_t tembra_drum_sound_load(uint32_t kit, uint32_t sound, const uint8_t* wav, uint32_t length);
        /* any host thread, never the callback, in every audio state: decodes PCM WAV (dr_wav), resamples to 48 kHz when
           the file is at another rate and fills the slot once. A second load of a filled slot is TEMBRA_OK and changes
           nothing, so a voice that sounds it never loses its sample. TEMBRA_ERR_ARGUMENT for kit >= 4, sound >= 8 or a
           null pointer with a length; TEMBRA_ERR_DECODE for bytes that are not PCM WAV, an empty file (length 0) or
           one longer than 6 s. A transport that opens at another rate than 48 kHz plays a set of its own, resampled
           once when it opens; a sound loaded while such a transport is open joins both sets. */
int32_t tembra_transport_set_drums(const tembra_drum_table* table, uint32_t with_next_arrangement);
        /* NULL removes the drums. TEMBRA_ERR_STATE outside TRANSPORT. TEMBRA_ERR_ARGUMENT, with nothing published,
           when clip_count > 256, a clip's track >= 64 or names a track that is not is_drum, bars is not 1, 2 or 4,
           steps_per_bar is 0 or above 20, beats_per_step is not a positive number, or a drum track's kit >= 4, its
           swing > 100 or one of its gains is not a number or outside 0..2. Without with_next_arrangement the callback
           applies the table at its next block; with it, in the block in which it takes the arrangement published by
           the next tembra_transport_set_arrangement, never earlier. Closing the transport removes the drums. */
int32_t tembra_drum_trigger(uint32_t track, uint32_t sound, uint32_t level);
        /* a pad tap: one sound of the drum track at this index, at TEMBRA_DRUM_SOFT, NORMAL or ACCENT, starting at the
           first frame of the next block, playing or stopped, heard whatever the sound's mute and solo. Any host thread;
           never blocks the callback. TEMBRA_ERR_ARGUMENT for track >= 64, sound >= 8 or a level outside 1..3;
           TEMBRA_ERR_STATE outside TRANSPORT and when 64 taps already wait (the tap is dropped). A tap for a track
           that is not a drum track in the table the callback renders is dropped there, and so is one whose sound
           has no sample yet (counted in late_hits); triggers_served counts the taps whose voice started. */
int32_t tembra_transport_set_repeat(const tembra_repeat_rule* rule, uint32_t at_span_end);
        /* the repeat: while the playhead is inside the clip, playback that reaches the end of the pattern's repetition
           it is in (cut by the clip) goes back to that repetition's start inside the same block, the click with it,
           drum voices and effect tails ringing on, the audio of clips faded out and in over 5 ms each. NULL clears the
           rule, and one that waits, at once: playback runs straight on. TEMBRA_ERR_ARGUMENT, with nothing published,
           when clip_end_beats <= clip_start_beats, period_beats < 1, offset_beats is outside [0, period_beats) or a
           value is not finite; TEMBRA_ERR_STATE outside TRANSPORT and while a take or a count-in runs (there is no
           span then; a rule set before stays and wraps nothing). The arguments are checked before the state. A rule
           wraps once it is armed: the audio every clip needs after the wrap has been prepared, by the streamer thread
           while playing and by tembra_transport_play before it starts the clock; a repetition that ends before that
           is played straight through. While the transport plays and the current rule is armed for the repetition at
           the playhead, a new rule waits beside it and takes over when its own audio is prepared: in place, with
           nothing jumping, when at_span_end is 0 and it has a repetition at the playhead; otherwise at the armed
           rule's next wrap, by a jump to its clip's start. In every other state it is the rule at once.
           tembra_drums_read tells the repetition the playhead is in, whether its end will wrap and the wraps made;
           inexact_passages of tembra_audio_health counts the wraps at which a clip's audio was not prepared. A
           repetition shorter than 480 frames never wraps. Closing the transport clears the rule. */
void    tembra_drums_read(tembra_drum_state* out);  /* lock-free seqlock read, safe every frame; zeros while the transport is closed */

/* --- Automation (revision 13, specs/015-automation/contracts/engine-c-abi-v13.md; research R9-R13) --- */

/* A curve is the points of one setting in order of place: a track's volume or pan, the master's volume, or one
   setting of an effect. While a curve stands in the table its setting follows it by the place of the playhead, playing
   or stopped, and the plain parameter (tembra_mixer_set_track, tembra_mixer_set_pan, tembra_mixer_set_master,
   tembra_effect_set_param) keeps being stored behind it and is the setting again when the curve goes. The table is the
   derived real-time view of the project's automation: every place is in beats (Constitution V). What a curve's value
   is at a place: specs/015-automation/contracts/automation-sound-and-timing.md, section 1. */
#define TEMBRA_AUTOMATION_MAX_CURVES 6400u  /* curves in the table: 64 x 98 + 97 = 6 369 is the most a project can hold */
#define TEMBRA_AUTOMATION_MAX_POINTS 4000u  /* points in one curve */

#define TEMBRA_AUTOMATION_VOLUME 0u   /* a track's fader or the master's volume */
#define TEMBRA_AUTOMATION_PAN    1u   /* a track's pan */
#define TEMBRA_AUTOMATION_EFFECT 2u   /* one setting of an effect */

#define TEMBRA_LAW_LINEAR      0u     /* low + u * (high - low) */
#define TEMBRA_LAW_LOGARITHMIC 1u     /* low * (high / low)^u */
#define TEMBRA_LAW_RATIO_CUBIC 2u     /* low + u^3 * (high - low) */
#define TEMBRA_LAW_FADER       3u     /* the fader's taper as a linear gain: +6 dB at travel 1, 0 dB at 0.7, -12 at 0.5,
                                         -40 at 0.2, -60 at 0.02, straight lines in dB between them, 0 below 0.02 */

typedef struct tembra_automation_curve {   /* 32 bytes */
    uint32_t target;       /* a track's index 0..63, or 64 for the master */
    uint32_t kind;         /* TEMBRA_AUTOMATION_VOLUME, PAN or EFFECT */
    uint32_t effect;       /* the effect's handle; 0 unless kind is EFFECT */
    uint32_t param;        /* the parameter's index in the effect; 0 unless kind is EFFECT */
    uint32_t law;          /* how a travel becomes a value: TEMBRA_LAW_* */
    float    low;          /* the range the travel spans, in the value's unit; unused by FADER */
    float    high;
    uint32_t point_count;  /* 0 removes the curve (tembra_automation_set only) */
} tembra_automation_curve;

typedef struct tembra_automation_point {   /* 24 bytes */
    double beats;          /* the place */
    float  value;          /* what the setting is here, in the unit of the setter the curve replaces: the linear gain
                              of tembra_mixer_set_track (0..2), a pan of -1..1, the master's 0..1, an effect
                              parameter's own unit */
    float  travel;         /* the same as the control's travel, 0..1 */
    float  bend_x;         /* the bend of the stretch that follows; 0.5, 0.5 is straight */
    float  bend_y;
} tembra_automation_point;

typedef struct tembra_automation_state {   /* 16 bytes */
    uint32_t published;    /* tables published since the transport opened */
    uint32_t applied;      /* the newest one the callback has taken */
    uint32_t curves;       /* entries in the applied table */
    uint32_t reserved;     /* 0 */
} tembra_automation_state;

int32_t tembra_automation_set(const tembra_automation_curve* curve, const tembra_automation_point* points);
        /* sets, replaces or (with point_count 0, and then points may be NULL) removes the curve of one setting. Any
           host thread, never the callback: allocates one curve object, copies its points and one table (about 102 KB)
           under a mutex of its own, which the callback never takes, and never waits for the callback. TEMBRA_ERR_STATE
           unless the transport is open. TEMBRA_ERR_ARGUMENT, with the previous curve left standing, for a null
           pointer, a target above 64, an unknown kind or law, PAN on target 64, EFFECT with a parameter index of 24
           or more, more than 4 000 points, a place that is not a number or lies before the one before it, more than
           two points at one place (two are a sudden change), a value or a travel that is not finite, a travel or a
           bend outside 0..1, a range that is not finite or, for LOGARITHMIC, does not lie above zero, or a table that
           already holds 6 400 other curves. The effect and the parameter of a VOLUME or PAN curve are not read. An
           EFFECT curve whose handle names no living effect is kept and passed over by the callback. */
int32_t tembra_automation_replace(const tembra_automation_curve* curves, uint32_t count,
                                  const tembra_automation_point* points, uint32_t with_next_arrangement);
        /* replaces every curve: points holds the curves' points one after another in the order of curves. The same
           thread rule, state error and refusals, for the whole call (also for more than 6 400 curves): nothing is
           published then. A curve with point_count 0 is left out; of two curves for one setting the later one
           stands. count 0 removes all automation (both pointers may then be NULL). Without with_next_arrangement the
           callback applies the table at its next block; with it, in the block in which it takes the arrangement
           published by the next tembra_transport_set_arrangement, never earlier, so a moved or deleted track never
           meets a curve at its old index. The table is empty when the transport opens, and closing it frees every
           curve. */
void    tembra_automation_read(tembra_automation_state* out);
        /* wait-free (a seqlock read), safe every frame from any thread; zeros while the transport is closed */

#ifdef __cplusplus
}
#endif

#endif /* TEMBRA_ENGINE_H */
