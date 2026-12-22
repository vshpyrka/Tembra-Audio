# Contract: the project document (format version 1)

**Where**: `:shared:core`, package `audio.tembra.core.project`; serialised by
`ProjectDocumentCodec` in `:shared:data` with `kotlinx.serialization` JSON. Research R8; spec
FR-046, FR-049; data model §1.

## Guarantees

1. **One text document** per project, `project.json`, UTF-8, pretty-printed with two-space
   indentation and stable key order (declaration order) so diffs are readable.
2. **Versioned**: `formatVersion` is the first key; readers migrate upward through
   `ProjectDocumentMigrations` and refuse a version above their own with
   `DocumentTooNew(version)`.
3. **Forward-compatible**: `Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true; prettyPrint = true }`.
   Unknown keys are dropped on read and therefore not preserved on write — the migration
   policy for a *newer* document is to refuse (rule 2), never to round-trip blindly.
   **One exception (feature 013, spec FR-038):** an effect this version cannot read — a
   `type` it does not know, or a known type whose settings hold a choice or a value it cannot
   read — is kept whole as it was read (`UnknownEffectSettings`) and written back unchanged,
   so a project opened once by an older build does not lose it. Unknown keys inside an effect
   this version does read are still dropped.
4. **Stable identity**: `id` on the project, every track, every clip and, since feature 013,
   every effect (UUID strings; unique within the project across tracks, clips and effects);
   the asset id is the SHA-256 of the file bytes. Ids never change for the life of the entity;
   a duplicate project gets new project, track and clip ids and keeps the asset ids and the
   effects' ids, which nothing outside their own project refers to.
5. **Beats, not samples**: `startBeats` is a double in beats of the signature's unit; clip
   `offsetFrames` and `lengthFrames` are facts about the audio at the asset's own sample rate
   and never depend on the project tempo. (Amended 2026-12-04, D2: how long the clip is in beats
   is measured at the clip's own `tempo` while it follows the project tempo, so a tempo change
   keeps it; the two frame fields themselves are still facts about the audio and never change
   with the project tempo; `../contracts/clip-tempo.md`.)
6. **Nothing device-specific**: no path, URI, cache state, selection, last-opened, window,
   zoom or grid state. Zoom and grid are remembered per project in the device-side `view.json`
   (contracts/project-storage.md), never in the document (spec FR-049, clarified 2026-10-13).
7. **Evolution rules** (the same rules FlatBuffers and Protobuf enforce): a field's name, type
   and meaning never change; new fields are optional with defaults; a removed field's name is
   never reused; enums only grow and readers map unknown enum values to a documented fallback
   (`InstrumentLabel` → `Other`, `MusicalKey` → `null`, `AudioFormat` → refuse the asset as
   unavailable, `CountIn` → `ONE_BAR`, an effect's `type` or one of its choices → keep the
   effect as it was read and show it as unavailable, rule 3). Amended by feature 014
   (`specs/014-drum-sequencer/contracts/document-and-session.md` §1.2): the version a writer
   stamps is the lowest that can hold the content, not always its own. A project without a
   drum track is written as version 1, byte for byte as before; one with a drum track as
   version 2, which a reader from before the drum sequencer refuses with `DocumentTooNew`
   instead of opening it without its drums. Migration 1 → 2 changes nothing.
8. **Wire readiness**: the same classes serialise to ProtoBuf or CBOR through
   `kotlinx.serialization` when a server arrives; the field order in this contract is the
   future `@ProtoNumber` order (1-based, declaration order), recorded here so it never shifts.

## Shape (version 1)

```json
{
  "formatVersion": 1,
  "project": {
    "id": "0b6f1c9a-…",
    "name": "Demo project",
    "description": "Four loops to play with",
    "key": "Dmin",
    "tempo": 124,
    "timeSignature": "4/4",
    "masterVolume": 80,
    "metronomeOn": false,
    "assets": {
      "3f8a…sha256…": { "fileName": "drums.wav", "format": "wav", "channels": 2, "sampleRate": 48000, "frames": 1486452, "byteSize": 5945808 }
    },
    "tracks": [
      {
        "id": "…", "name": "Drums", "label": "drums", "colorIndex": 0,
        "gainDb": 0.0, "muted": false, "soloed": false,
        "clips": [
          { "id": "…", "assetId": "3f8a…", "startBeats": 0.0, "offsetFrames": 0, "lengthFrames": 1486452, "name": "drums", "tempo": 124, "followsTempo": true }
        ],
        "pan": 0,
        "effects": { "on": true, "chain": [
          { "id": "…", "type": "compressor", "on": true,
            "settings": { "threshold": -18.0, "ratio": 4.0, "attack": 10.0, "release": 150.0, "knee": 6.0, "makeup": 0.0 } },
          { "id": "…", "type": "delay", "on": true,
            "settings": { "sync": true, "note": "1/4", "timeMs": 350.0, "feedback": 0.35, "damping": 0.3, "pingPong": false, "mix": 0.3 } } ] }
      }
    ],
    "countIn": "ONE_BAR",
    "masterEffects": { "on": true, "chain": [] }
  }
}
```

Field notes: `tempo` is the integer BPM (the metronome's `Tempo`); `timeSignature` is the
metronome's id string ("4/4", "3/4", "6/8", "2/4", "5/4", "7/8"); `key` is one of the 24 display
names or absent; `gainDb` uses `"-Infinity"` for silence (the JSON codec is configured with
`allowSpecialFloatingPointValues = true`); `label` is the lower-case enum name or absent;
`colorIndex` 0–5; `pan` (field 9 of `Track`, after `clips`; added by feature 012) is the whole
percentage per side, an integer −100 (full left) … 100 (full right), default 0 (the centre), so a
document from before feature 012 reads with every track centred. `countIn` (field 11 of
`Project`, after `tracks`; added by feature 010) is `"OFF"`, `"ONE_BAR"` or `"TWO_BARS"`, default
`"ONE_BAR"`. Every field has exactly one JSON type (no number-or-string fields), so the same
shape maps onto ProtoBuf without change.

### Clip tempo (iteration D2, 2026-12-04)

A clip carries two more fields after `name` (`tempo` is field 6 and `followsTempo` field 7 of
`Clip`; `contracts/clip-tempo.md`): `tempo`, the integer BPM at which the clip's audio plays at
its own speed (40 to 240, the project's tempo when the clip was created), and `followsTempo`, a
boolean, `true` by default. The format stays version 1 (rule 7: new fields are optional). Older
documents are filled in before the typed decode: a clip without `tempo` gets 124 when its asset
is one of the bundled demo loops and the project's `tempo` otherwise, so an old project sounds
as it did; a clip without `followsTempo` reads `true`. A `tempo` outside 40 to 240 makes the
document invalid, like the project's own. The golden file `fixtures/demo-project.json` gains the
two fields when it is regenerated.

### Racks (feature 013)

`effects` (field 10 of `Track`, after `pan`) and `masterEffects` (field 12 of `Project`, after
`countIn`) are the track's and the master's rack; both default to `{ "on": true, "chain": [] }`,
so the format stays version 1 and a document from before feature 013 reads with empty racks
(spec FR-068; `specs/013-track-effects/contracts/effects-session.md` "Document and core").

- **Rack**: `on` (the rack's switch, default `true`) and `chain`, at most eight effects in the
  order the sound passes them.
- **Effect**: `id` (text, required), `type` (text, required: `distortion`, `eq`, `compressor`,
  `reverb`, `delay`), `on` (default `true`), `settings` (an object; a missing one reads as the
  type's defaults, and so does every missing key inside it). Settings hold values in the units
  of `specs/013-track-effects/contracts/effect-dsp.md` "Settings", never knob travel; every
  value is written, defaults included.

| `type` | `settings` keys in wire order | Choices on the wire |
|---|---|---|
| `distortion` | `character`, `drive` (0…1), `tone` (Hz), `mix` (0…1), `output` (dB) | `character`: `tube`, `tape`, `clip` |
| `eq` | `bands`: an array of exactly four `{ on, type, frequency (Hz), gain (dB), width, slope }`; `type` and `frequency` are required in a band | `type`: `lowCut`, `lowShelf`, `bell`, `notch`, `highShelf`, `highCut`; `slope`: `db12`, `db24` |
| `compressor` | `threshold` (dB), `ratio`, `attack` (ms), `release` (ms), `knee` (dB), `makeup` (dB) | |
| `reverb` | `decay` (s), `preDelay` (ms), `damping` (0…1), `mix` (0…1) | |
| `delay` | `sync`, `note`, `timeMs` (ms), `feedback` (0…0.95), `damping` (0…1), `pingPong`, `mix` (0…1) | `note`: `1/2`, `1/4`, `1/8`, `1/16`, `1/4.`, `1/8.`, `1/16.`, `1/4T`, `1/8T`, `1/16T` |

A delay in time with the project (`sync`) stores its time as the `note` value, never as a
time (rule 5); `timeMs` is the free time, and both are always written so that the one not in
use returns as it was. An effect this version cannot read is kept as it was read (rule 3).

## Validation on read (`ProjectValidator`)

Rejected documents open as "unavailable project" in the library with the reason: duplicate ids
(tracks, clips and effects share one set), a clip whose asset is missing from `assets` (not the
file — a missing *file* makes the clip unavailable, not the document), `offset + length > frames`,
tempo or signature out of range (the project's or a clip's, D2), a track count above 64 or a clip count above 1024 (the engine's
bounds), names out of length, a rack of more than eight effects, an effect's setting outside its
range, an equaliser with other than four bands. A value out of range never makes a document
unreadable: the settings classes hold plain values and the validator names the effect and the
setting.

## Tests (written first, `commonTest`, both lanes)

- Round trip of the demo project and of a 32-track project: equal after `decode(encode(p))`.
- Unknown top-level and nested keys are ignored; a document with `formatVersion: 2` is refused;
  a document with version 0 is migrated (the test registers a fake migration).
- Unknown `label`, `key` and `format` values map to the documented fallbacks; a document that
  still carries `grid` or `zoom` keys (a pre-release draft) reads fine because unknown keys are
  ignored.
- Serialised text contains no `/`-separated path, no `file:` or `content:` prefix (a regex guard
  that fails if anyone adds a path field later).
- Clip tempo (D2): a document without `tempo` and `followsTempo` on its clips reads the demo's
  124 for the bundled loops and the project's tempo for any other asset, with the switch on; the
  two fields round-trip; a clip `tempo` of 39 or 241 makes the document invalid.
- `-Infinity` gain round-trips; `startBeats` keeps full double precision.
- Key order and indentation are stable (golden file `fixtures/demo-project.json`).
- Field numbering table in this contract matches the class declaration order (a reflection-free
  test over the `SerialDescriptor` element names).
- Racks (feature 013; `ProjectDocumentCodecTest`, `EffectSerializerTest`, `ProjectValidatorTest`):
  a document without the two keys reads empty racks; a rack holding one of each type and every
  preset round-trip; the wire shape above, key by key; an effect of an unknown `type`, or with a
  choice this version does not know, survives a round trip with its object unchanged; unknown
  keys inside a known effect are ignored; a missing `settings` object reads the defaults; a value
  out of range, a ninth effect, a three-band equaliser and a twice-used id make the document
  invalid with their reasons, never malformed.
