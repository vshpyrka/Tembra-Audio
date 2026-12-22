package audio.tembra.core.project

import audio.tembra.core.drums.DrumFixtures.backbeat
import audio.tembra.core.drums.DrumFixtures.drumTrack
import audio.tembra.core.drums.DrumFixtures.drumTrackId
import audio.tembra.core.drums.DrumFixtures.hit
import audio.tembra.core.drums.DrumFixtures.patternClip
import audio.tembra.core.drums.DrumFixtures.patternId
import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.Drums
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.drums.KitRef
import audio.tembra.core.drums.Pattern
import audio.tembra.core.drums.PatternClip
import audio.tembra.core.drums.PatternClock
import audio.tembra.core.drums.SoundSetting
import audio.tembra.core.drums.SoundSettings
import audio.tembra.core.drums.StepGrid
import audio.tembra.core.drums.Swing
import audio.tembra.core.effects.EffectRack
import audio.tembra.core.metronome.TimeSignature
import audio.tembra.core.project.ProjectFixtures.clip
import audio.tembra.core.project.ProjectFixtures.clipId
import audio.tembra.core.project.ProjectFixtures.project
import audio.tembra.core.project.ProjectFixtures.stereoAssetId
import audio.tembra.core.project.ProjectFixtures.track
import audio.tembra.core.project.ProjectFixtures.trackId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The drum sequencer's thirteen edits, the three reused ones and every rejection (feature 014; data-model §1.8, §1.9;
 * contracts/document-and-session.md §2; spec FR-008, FR-014 to FR-028). The fixtures run in 4/4 unless a test says so.
 */
class ProjectEditorDrumsTest {

    private fun applied(result: EditResult): Project = assertIs<EditResult.Applied>(result).project

    private fun rejected(result: EditResult): EditRejection = assertIs<EditResult.Rejected>(result).reason

    private fun Project.with(vararg edits: ProjectEdit): Project = edits.fold(this) { current, edit -> applied(ProjectEditor.apply(current, edit)) }

    private fun Project.drums(n: Int): Drums = assertNotNull(findTrack(drumTrackId(n))?.drums)

    private fun Project.pattern(n: Int): PatternClip = assertNotNull(findPatternClip(patternId(n)))

    /** The edit applies, and its step goes back and forward through the history. */
    private fun assertUndoRedo(before: Project, edit: ProjectEdit): Project {
        val after = applied(ProjectEditor.apply(before, edit))
        val history = EditHistory.start(before).push(after)
        assertEquals(before, history.undo().present, "undo of $edit")
        assertEquals(after, history.undo().redo().present, "redo of $edit")
        return after
    }

    /** An audio track with the 64-beat loop, then Drums with patterns 1 (bars 1–2, a two-bar backbeat) and 2 (bars 5–8). */
    private val base: Project = project(
        track(1, clip(1, 0.0)),
        drumTrack(1, patternClip(1, start = 0.0, length = 8.0, pattern = backbeat(2)), patternClip(2, start = 16.0, length = 16.0)),
    )

    // --- AddDrumTrack (FR-008) ---------------------------------------------------------------------------------------

    @Test
    fun addDrumTrackAppendsATrackAtTheDefaultsWithOneEmptyOneBarPattern() {
        val before = project(track(1, clip(1, 0.0)))
        val after = assertUndoRedo(before, AddDrumTrack(atBeats = Beats(5.0), trackId = TrackId("d"), clipId = ClipId("p")))
        assertEquals(2, after.tracks.size)
        val added = after.tracks.last()
        assertEquals(TrackId("d"), added.id)
        assertEquals("Drums", added.name)
        assertEquals(InstrumentLabel.Drums, added.label)
        assertEquals(1, added.colorIndex)
        assertEquals(GainDb.Unity, added.gainDb)
        assertEquals(Pan.Centre, added.pan)
        assertFalse(added.muted)
        assertFalse(added.soloed)
        assertEquals(EffectRack.Empty, added.effects)
        assertTrue(added.clips.isEmpty())
        val drums = assertNotNull(added.drums)
        assertEquals(KitRef.of(DrumKit.Studio), drums.kit)
        assertEquals(Swing(0), drums.swing)
        assertEquals(8, drums.sounds.list.size)
        for (sound in DrumSound.entries) assertEquals(SoundSetting(gainDb = 0f, muted = false, soloed = false), drums.sounds[sound])
        // The bar line at or before the playhead, to the project's end (64 beats, more than four bars away).
        val clip = drums.patternClips.single()
        assertEquals(ClipId("p"), clip.id)
        assertEquals(Beats(4.0), clip.startBeats)
        assertEquals(Beats(60.0), clip.lengthBeats)
        assertEquals(0, clip.offsetBars)
        assertEquals("Pattern 1", clip.name)
        assertEquals(Pattern.empty(1), clip.pattern)
    }

    @Test
    fun drumTracksAreNamedDrumsThenDrumsNWithDrumsCountingAsOne() {
        fun Project.add(id: String): Project = applied(ProjectEditor.apply(this, AddDrumTrack(Beats.Zero, TrackId(id), ClipId("$id-p"))))
        val one = ProjectFixtures.empty.add("a")
        assertEquals(listOf("Drums"), one.tracks.map { it.name })
        assertEquals(0, one.tracks.single().colorIndex)
        val three = one.add("b").add("c")
        assertEquals(listOf("Drums", "Drums 2", "Drums 3"), three.tracks.map { it.name })
        assertEquals(listOf(0, 1, 2), three.tracks.map { it.colorIndex })
        assertEquals(listOf("Pattern 1", "Pattern 2", "Pattern 3"), three.tracks.map { it.drums!!.patternClips.single().name })
        // One more than the highest in use, whatever kind of track holds the name.
        val high = project(track(1, name = "Drums 7"), track(2, name = "Drums")).add("d")
        assertEquals("Drums 8", high.tracks.last().name)
        // "Drums" itself is free again: it is taken first.
        val free = project(track(1, name = "Drums 2")).add("e")
        assertEquals("Drums", free.tracks.last().name)
    }

    @Test
    fun addDrumTrackIsRefusedAtTheTrackLimitAndAtThePatternLimit() {
        var full = ProjectFixtures.empty
        repeat(ProjectLimits.MAX_TRACKS) { full = applied(ProjectEditor.apply(full, AddTrack(TrackId("t$it")))) }
        assertEquals(EditRejection.TrackLimitReached, rejected(ProjectEditor.apply(full, AddDrumTrack(Beats.Zero))))
        assertEquals(EditRejection.PatternClipLimitReached, rejected(ProjectEditor.apply(withPatterns(ProjectLimits.MAX_PATTERN_CLIPS), AddDrumTrack(Beats.Zero))))
    }

    /** One drum track holding [count] one-bar pattern clips, back to back from the project's start. */
    private fun withPatterns(count: Int): Project = project(drumTrack(1, *Array(count) { patternClip(it + 1, start = it * 4.0, length = 4.0) }))

    // --- AddPatternClip (FR-024, FR-015) and the names of FR-014 -----------------------------------------------------

    @Test
    fun addPatternClipPlacesAnEmptyOneBarPatternByTheRuleAndNamesItPastTheHighest() {
        val before = project(track(1, clip(1, 0.0)), drumTrack(1, patternClip(1, start = 0.0, length = 8.0)), drumTrack(2, patternClip(2, start = 0.0, length = 4.0, name = "Pattern 6")))
        val after = assertUndoRedo(before, AddPatternClip(drumTrackId(1), Beats(2.0), ClipId("new")))
        val added = assertNotNull(after.findPatternClip(ClipId("new")))
        // Bar 1 is taken on the track: the first free bar line, to the project's end at beat 64.
        assertEquals(Beats(8.0), added.startBeats)
        assertEquals(Beats(56.0), added.lengthBeats)
        assertEquals("Pattern 7", added.name)
        assertEquals(Pattern.empty(1), added.pattern)
        assertEquals(0, added.offsetBars)
        assertEquals(listOf(patternId(1), ClipId("new")), after.drums(1).patternClips.map { it.id })
        // Before an existing clip: it ends where that clip begins and the list stays in time order.
        val between = project(drumTrack(1, patternClip(1, start = 12.0, length = 4.0)))
        val placed = applied(ProjectEditor.apply(between, AddPatternClip(drumTrackId(1), Beats(1.0), ClipId("new"))))
        assertEquals(listOf(Beats(0.0) to Beats(12.0), Beats(12.0) to Beats(4.0)), placed.drums(1).patternClips.map { it.startBeats to it.lengthBeats })
    }

    @Test
    fun addPatternClipIsRefusedOnAnAudioTrackOnAnUnknownOneAndAtThe256thClip() {
        assertEquals(EditRejection.NotADrumTrack, rejected(ProjectEditor.apply(base, AddPatternClip(trackId(1), Beats.Zero))))
        assertEquals(EditRejection.UnknownTrack(TrackId("nope")), rejected(ProjectEditor.apply(base, AddPatternClip(TrackId("nope"), Beats.Zero))))
        val almost = withPatterns(ProjectLimits.MAX_PATTERN_CLIPS - 1)
        val full = applied(ProjectEditor.apply(almost, AddPatternClip(drumTrackId(1), Beats.Zero, ClipId("last"))))
        assertEquals(ProjectLimits.MAX_PATTERN_CLIPS, full.patternClipCount)
        // Never too short: it went to the first free bar.
        assertEquals(Beats((ProjectLimits.MAX_PATTERN_CLIPS - 1) * 4.0), full.findPatternClip(ClipId("last"))?.startBeats)
        assertEquals(EditRejection.PatternClipLimitReached, rejected(ProjectEditor.apply(full, AddPatternClip(drumTrackId(1), Beats.Zero))))
    }

    // --- DuplicatePatternClip (FR-023) -------------------------------------------------------------------------------

    @Test
    fun duplicatePlacesAnEqualPatternOfItsOwnDirectlyAfterTheClip() {
        val before = project(drumTrack(1, patternClip(1, start = 4.0, length = 8.0, offsetBars = 1, name = "Verse", pattern = backbeat(2))))
        val after = assertUndoRedo(before, DuplicatePatternClip(patternId(1), ClipId("copy")))
        val copy = assertNotNull(after.findPatternClip(ClipId("copy")))
        assertEquals(Beats(12.0), copy.startBeats)
        assertEquals(Beats(8.0), copy.lengthBeats)
        assertEquals(1, copy.offsetBars)
        assertEquals("Verse", copy.name)
        assertEquals(backbeat(2), copy.pattern)
        // Its own: an edit of the copy leaves the original.
        val edited = after.with(SetHit(ClipId("copy"), DrumSound.Crash, bar = 0, step = 0, level = HitLevel.Accent))
        assertEquals(backbeat(2), edited.pattern(1).pattern)
        assertEquals(HitLevel.Accent, edited.findPatternClip(ClipId("copy"))?.pattern?.get(hit(DrumSound.Crash, 0, 0)))
    }

    @Test
    fun aDuplicateIsShortenedToTheRoomAndRefusedUnderOneBar() {
        val room = project(drumTrack(1, patternClip(1, start = 0.0, length = 16.0), patternClip(2, start = 24.0, length = 4.0)))
        val copy = assertNotNull(applied(ProjectEditor.apply(room, DuplicatePatternClip(patternId(1), ClipId("copy")))).findPatternClip(ClipId("copy")))
        assertEquals(Beats(16.0), copy.startBeats)
        assertEquals(Beats(8.0), copy.lengthBeats)
        val oneBar = project(drumTrack(1, patternClip(1, start = 0.0, length = 16.0), patternClip(2, start = 20.0, length = 4.0)))
        assertEquals(Beats(4.0), applied(ProjectEditor.apply(oneBar, DuplicatePatternClip(patternId(1), ClipId("copy")))).findPatternClip(ClipId("copy"))?.lengthBeats)
        val tight = project(drumTrack(1, patternClip(1, start = 0.0, length = 16.0), patternClip(2, start = 19.0, length = 4.0)))
        assertEquals(EditRejection.PatternClipTooShort, rejected(ProjectEditor.apply(tight, DuplicatePatternClip(patternId(1)))))
        val none = project(drumTrack(1, patternClip(1, start = 0.0, length = 16.0), patternClip(2, start = 16.0, length = 4.0)))
        assertEquals(EditRejection.PatternClipTooShort, rejected(ProjectEditor.apply(none, DuplicatePatternClip(patternId(1)))))
        assertEquals(EditRejection.PatternClipLimitReached, rejected(ProjectEditor.apply(withPatterns(ProjectLimits.MAX_PATTERN_CLIPS), DuplicatePatternClip(patternId(256)))))
        assertEquals(EditRejection.UnknownClip(clipId(1)), rejected(ProjectEditor.apply(base, DuplicatePatternClip(clipId(1)))))
    }

    // --- SetPatternClipLength (FR-020) -------------------------------------------------------------------------------

    @Test
    fun theClipsLengthIsAWholeNumberOfBarsFromItsStart() {
        val after = assertUndoRedo(base, SetPatternClipLength(patternId(1), Beats(12.0)))
        assertEquals(Beats(12.0), after.pattern(1).lengthBeats)
        assertEquals(Beats(0.0), after.pattern(1).startBeats)
        assertSame(base.pattern(1).pattern, after.pattern(1).pattern)
        assertEquals(Beats(4.0), applied(ProjectEditor.apply(base, SetPatternClipLength(patternId(1), Beats(4.0)))).pattern(1).lengthBeats)
        // Up to the next clip, not into it.
        assertEquals(Beats(16.0), applied(ProjectEditor.apply(base, SetPatternClipLength(patternId(1), Beats(16.0)))).pattern(1).lengthBeats)
        assertEquals(EditRejection.SpanOccupied, rejected(ProjectEditor.apply(base, SetPatternClipLength(patternId(1), Beats(20.0)))))
        assertEquals(EditRejection.PatternClipTooShort, rejected(ProjectEditor.apply(base, SetPatternClipLength(patternId(1), Beats(2.0)))))
        assertEquals(EditRejection.PatternClipTooShort, rejected(ProjectEditor.apply(base, SetPatternClipLength(patternId(1), Beats(0.0)))))
        assertEquals(EditRejection.PatternClipOffBarLine, rejected(ProjectEditor.apply(base, SetPatternClipLength(patternId(1), Beats(6.0)))))
        assertEquals(EditRejection.UnknownClip(clipId(1)), rejected(ProjectEditor.apply(base, SetPatternClipLength(clipId(1), Beats(8.0)))))
        // The length it has: nothing changes, and the project is the instance it was.
        assertSame(base, applied(ProjectEditor.apply(base, SetPatternClipLength(patternId(1), Beats(8.0)))))
    }

    @Test
    fun aClipASignatureChangeLeftBetweenBarLinesIsMeasuredOnItsOwnLines() {
        // It began on a bar of 3/4 (beat 6); in 4/4 its lines are 10, 14, 18 and 22, the project's 8, 12, 16 and 20.
        val off = project(drumTrack(1, patternClip(1, start = 6.0, length = 8.0)))
        assertEquals(Beats(12.0), applied(ProjectEditor.apply(off, SetPatternClipLength(patternId(1), Beats(12.0)))).pattern(1).lengthBeats)
        assertEquals(Beats(4.0), applied(ProjectEditor.apply(off, SetPatternClipLength(patternId(1), Beats(4.0)))).pattern(1).lengthBeats)
        // An end on the project's bar line at beat 12 or 16 is not one of the clip's.
        assertEquals(EditRejection.PatternClipOffBarLine, rejected(ProjectEditor.apply(off, SetPatternClipLength(patternId(1), Beats(6.0)))))
        assertEquals(EditRejection.PatternClipOffBarLine, rejected(ProjectEditor.apply(off, SetPatternClipLength(patternId(1), Beats(10.0)))))
        assertEquals(EditRejection.PatternClipTooShort, rejected(ProjectEditor.apply(off, SetPatternClipLength(patternId(1), Beats(2.0)))))
    }

    // --- SetHit, PaintHit ---------------------------------------------------------------------------------------------

    @Test
    fun setHitAndPaintHitSetALevelAndRemoveWithNull() {
        for (make in listOf<(HitLevel?) -> ProjectEdit>(
            { SetHit(patternId(2), DrumSound.Clap, bar = 0, step = 6, level = it) },
            { PaintHit(patternId(2), DrumSound.Clap, bar = 0, step = 6, level = it) },
        )) {
            val set = assertUndoRedo(base, make(HitLevel.Normal))
            assertEquals(HitLevel.Normal, set.pattern(2).pattern[hit(DrumSound.Clap, 0, 6)])
            val louder = assertUndoRedo(set, make(HitLevel.Accent))
            assertEquals(HitLevel.Accent, louder.pattern(2).pattern[hit(DrumSound.Clap, 0, 6)])
            val removed = assertUndoRedo(louder, make(null))
            assertNull(removed.pattern(2).pattern[hit(DrumSound.Clap, 0, 6)])
            assertEquals(base, removed)
            // The other clip, the clip's place and the track are what they were.
            assertSame(base.pattern(1), set.pattern(1))
            assertEquals(base.pattern(2).copy(pattern = set.pattern(2).pattern), set.pattern(2))
        }
    }

    @Test
    fun aHitEditThatChangesNothingReturnsTheProjectItWasGiven() {
        assertSame(base, applied(ProjectEditor.apply(base, SetHit(patternId(2), DrumSound.Kick, 0, 0, null))))
        assertSame(base, applied(ProjectEditor.apply(base, PaintHit(patternId(2), DrumSound.Kick, 0, 0, null))))
        assertSame(base, applied(ProjectEditor.apply(base, SetHit(patternId(1), DrumSound.Kick, 1, 4, HitLevel.Normal))))
        assertSame(base, applied(ProjectEditor.apply(base, PaintHit(patternId(1), DrumSound.Snare, 0, 4, HitLevel.Accent))))
    }

    @Test
    fun aHitMayLieOnAStepTheSignatureHidesButNotOutsideThePattern() {
        // Step 19 exists only in 5/4; the pattern keeps it in every signature (FR-028).
        val hidden = applied(ProjectEditor.apply(base, SetHit(patternId(2), DrumSound.Kick, 0, 19, HitLevel.Normal)))
        assertEquals(HitLevel.Normal, hidden.pattern(2).pattern[hit(DrumSound.Kick, 0, 19)])
        for (edit in listOf(
            SetHit(patternId(2), DrumSound.Kick, bar = 1, step = 0, level = HitLevel.Normal), // a one-bar pattern
            SetHit(patternId(1), DrumSound.Kick, bar = 2, step = 0, level = HitLevel.Normal),
            SetHit(patternId(1), DrumSound.Kick, bar = 0, step = 20, level = HitLevel.Normal),
            SetHit(patternId(1), DrumSound.Kick, bar = -1, step = 0, level = null),
            PaintHit(patternId(1), DrumSound.Kick, bar = 0, step = -1, level = HitLevel.Normal),
            PaintHit(patternId(1), DrumSound.Kick, bar = 4, step = 0, level = null),
        )) {
            assertEquals(EditRejection.StepOutOfRange, rejected(ProjectEditor.apply(base, edit)), "$edit")
        }
        assertEquals(EditRejection.UnknownClip(clipId(1)), rejected(ProjectEditor.apply(base, SetHit(clipId(1), DrumSound.Kick, 0, 0, HitLevel.Normal))))
        assertEquals(EditRejection.UnknownClip(ClipId("nope")), rejected(ProjectEditor.apply(base, PaintHit(ClipId("nope"), DrumSound.Kick, 0, 0, HitLevel.Normal))))
    }

    // --- SetPattern, SetPatternLength --------------------------------------------------------------------------------

    @Test
    fun setPatternReplacesHitsAndBarsAndReducesTheOffset() {
        val before = project(drumTrack(1, patternClip(1, start = 0.0, length = 16.0, offsetBars = 3, pattern = backbeat(4))))
        val after = assertUndoRedo(before, SetPattern(patternId(1), backbeat(2)))
        assertEquals(backbeat(2), after.pattern(1).pattern)
        assertEquals(1, after.pattern(1).offsetBars)
        assertEquals(Beats(16.0), after.pattern(1).lengthBeats)
        assertEquals(0, applied(ProjectEditor.apply(before, SetPattern(patternId(1), Pattern.empty(1)))).pattern(1).offsetBars)
        assertEquals(EditRejection.PatternLengthInvalid, rejected(ProjectEditor.apply(before, SetPattern(patternId(1), Pattern(bars = 3)))))
        assertEquals(EditRejection.UnknownClip(ClipId("nope")), rejected(ProjectEditor.apply(before, SetPattern(ClipId("nope"), Pattern.empty()))))
        // The pattern it has: the project it was given.
        assertSame(before, applied(ProjectEditor.apply(before, SetPattern(patternId(1), before.pattern(1).pattern))))
    }

    @Test
    fun setPatternLengthCopiesOrCutsBarsKeepsTheClipsLengthAndReducesTheOffset() {
        val before = project(drumTrack(1, patternClip(1, start = 0.0, length = 16.0, offsetBars = 1, pattern = backbeat(2).with(hit(DrumSound.Clap, 1, 19), HitLevel.Soft))))
        val longer = assertUndoRedo(before, SetPatternLength(patternId(1), bars = 4))
        assertEquals(before.pattern(1).pattern.withBars(4), longer.pattern(1).pattern)
        assertEquals(HitLevel.Soft, longer.pattern(1).pattern[hit(DrumSound.Clap, 3, 19)])
        assertEquals(1, longer.pattern(1).offsetBars)
        assertEquals(Beats(16.0), longer.pattern(1).lengthBeats)
        val shorter = assertUndoRedo(before, SetPatternLength(patternId(1), bars = 1))
        assertEquals(1, shorter.pattern(1).pattern.bars)
        assertEquals(0, shorter.pattern(1).offsetBars)
        assertEquals(Beats(16.0), shorter.pattern(1).lengthBeats)
        assertSame(before, applied(ProjectEditor.apply(before, SetPatternLength(patternId(1), bars = 2))))
        for (bars in listOf(0, 3, 8)) assertEquals(EditRejection.PatternLengthInvalid, rejected(ProjectEditor.apply(before, SetPatternLength(patternId(1), bars))))
        assertEquals(EditRejection.UnknownClip(clipId(9)), rejected(ProjectEditor.apply(before, SetPatternLength(clipId(9), 2))))
    }

    // --- The track's drum settings (FR-045, FR-048, FR-050) ----------------------------------------------------------

    @Test
    fun theKitTheSwingAndASoundsSettings() {
        val kit = assertUndoRedo(base, SetKit(drumTrackId(1), KitRef.of(DrumKit.Electro)))
        assertEquals(DrumKit.Electro, kit.drums(1).kit.kit)
        val swing = assertUndoRedo(base, SetSwing(drumTrackId(1), Swing(40)))
        assertEquals(Swing(40), swing.drums(1).swing)
        val gain = assertUndoRedo(base, SetSoundGain(drumTrackId(1), DrumSound.Snare, -6.5f))
        assertEquals(-6.5f, gain.drums(1).sounds[DrumSound.Snare].gainDb)
        assertEquals(0f, gain.drums(1).sounds[DrumSound.Kick].gainDb)
        assertEquals(Float.NEGATIVE_INFINITY, applied(ProjectEditor.apply(base, SetSoundGain(drumTrackId(1), DrumSound.Snare, Float.NEGATIVE_INFINITY))).drums(1).sounds[DrumSound.Snare].gainDb)
        val muted = assertUndoRedo(base, SetSoundMuted(drumTrackId(1), DrumSound.ClosedHat, true))
        assertTrue(muted.drums(1).sounds[DrumSound.ClosedHat].muted)
        assertFalse(muted.drums(1).sounds.audible(DrumSound.ClosedHat))
        assertTrue(muted.drums(1).sounds.audible(DrumSound.Kick))
        val soloed = assertUndoRedo(muted, SetSoundSoloed(drumTrackId(1), DrumSound.Kick, true))
        assertTrue(soloed.drums(1).sounds[DrumSound.Kick].soloed)
        assertEquals(listOf(DrumSound.Kick), DrumSound.entries.filter { soloed.drums(1).sounds.audible(it) })
        // A sound both soloed and muted is silent.
        val both = soloed.with(SetSoundSoloed(drumTrackId(1), DrumSound.ClosedHat, true))
        assertEquals(listOf(DrumSound.Kick), DrumSound.entries.filter { both.drums(1).sounds.audible(it) })
        // Nothing else of the track changed.
        assertEquals(base.drums(1).patternClips, both.drums(1).patternClips)
        // A setting it already has: the project it was given.
        assertSame(base, applied(ProjectEditor.apply(base, SetSwing(drumTrackId(1), Swing(0)))))
        assertSame(base, applied(ProjectEditor.apply(base, SetSoundMuted(drumTrackId(1), DrumSound.Kick, false))))
    }

    @Test
    fun theDrumSettingsAreRefusedOnAnAudioTrackAndOutOfRange() {
        val audio = trackId(1)
        for (edit in listOf(
            SetKit(audio, KitRef.Default),
            SetSwing(audio, Swing(10)),
            SetSoundGain(audio, DrumSound.Kick, 0f),
            SetSoundMuted(audio, DrumSound.Kick, true),
            SetSoundSoloed(audio, DrumSound.Kick, true),
        )) {
            assertEquals(EditRejection.NotADrumTrack, rejected(ProjectEditor.apply(base, edit)), "$edit")
        }
        assertEquals(EditRejection.UnknownTrack(TrackId("nope")), rejected(ProjectEditor.apply(base, SetKit(TrackId("nope"), KitRef.Default))))
        assertEquals(EditRejection.SwingOutOfRange, rejected(ProjectEditor.apply(base, SetSwing(drumTrackId(1), Swing(101)))))
        assertEquals(EditRejection.SwingOutOfRange, rejected(ProjectEditor.apply(base, SetSwing(drumTrackId(1), Swing(-1)))))
        assertEquals(EditRejection.SoundGainOutOfRange, rejected(ProjectEditor.apply(base, SetSoundGain(drumTrackId(1), DrumSound.Kick, 6.5f))))
        assertEquals(EditRejection.SoundGainOutOfRange, rejected(ProjectEditor.apply(base, SetSoundGain(drumTrackId(1), DrumSound.Kick, Float.NaN))))
        assertEquals(6f, applied(ProjectEditor.apply(base, SetSoundGain(drumTrackId(1), DrumSound.Kick, 6f))).drums(1).sounds[DrumSound.Kick].gainDb)
        // A kit this version does not know is kept as it is written (FR-063).
        assertEquals(KitRef("tape"), applied(ProjectEditor.apply(base, SetKit(drumTrackId(1), KitRef("tape")))).drums(1).kit)
    }

    // --- MoveClip, SplitClip, DeleteClip on a pattern clip -----------------------------------------------------------

    private val twoDrumTracks: Project = project(
        track(1, clip(1, 0.0)),
        drumTrack(1, patternClip(1, start = 0.0, length = 8.0, offsetBars = 1, pattern = backbeat(2)), patternClip(2, start = 16.0, length = 16.0)),
        drumTrack(2, patternClip(3, start = 8.0, length = 8.0), kit = KitRef.of(DrumKit.Vintage)),
    )

    @Test
    fun aPatternClipMovesToADrumTrackWhoseSpanIsFreeWithItsPattern() {
        val moved = assertUndoRedo(twoDrumTracks, MoveClip(patternId(1), drumTrackId(2), Beats(16.0)))
        assertEquals(listOf(patternId(2)), moved.drums(1).patternClips.map { it.id })
        assertEquals(listOf(patternId(3), patternId(1)), moved.drums(2).patternClips.map { it.id })
        val clip = moved.pattern(1)
        assertEquals(Beats(16.0), clip.startBeats)
        assertEquals(Beats(8.0), clip.lengthBeats)
        assertEquals(1, clip.offsetBars)
        assertSame(twoDrumTracks.pattern(1).pattern, clip.pattern)
        // Touching the clip already there is free; crossing it is not.
        assertEquals(Beats(0.0), applied(ProjectEditor.apply(twoDrumTracks, MoveClip(patternId(1), drumTrackId(2), Beats(0.0)))).pattern(1).startBeats)
        assertEquals(EditRejection.SpanOccupied, rejected(ProjectEditor.apply(twoDrumTracks, MoveClip(patternId(1), drumTrackId(2), Beats(4.0)))))
    }

    @Test
    fun alongItsOwnTrackAPatternClipStopsAgainstItsNeighboursAsAnAudioClipDoes() {
        val along = assertUndoRedo(twoDrumTracks, MoveClip(patternId(1), drumTrackId(1), Beats(4.0)))
        assertEquals(Beats(4.0), along.pattern(1).startBeats)
        assertEquals(Beats(8.0), applied(ProjectEditor.apply(twoDrumTracks, MoveClip(patternId(1), drumTrackId(1), Beats(12.0)))).pattern(1).startBeats)
        assertEquals(Beats(0.0), applied(ProjectEditor.apply(twoDrumTracks, MoveClip(patternId(1), drumTrackId(1), Beats(-5.0)))).pattern(1).startBeats)
        assertEquals(Beats(8.0), applied(ProjectEditor.apply(twoDrumTracks, MoveClip(patternId(2), drumTrackId(1), Beats(1.0)))).pattern(2).startBeats)
        assertEquals(listOf(patternId(1), patternId(2)), along.drums(1).patternClips.map { it.id })
    }

    @Test
    fun aClipLandsOnlyOnATrackOfItsOwnKind() {
        assertEquals(EditRejection.ClipKindMismatch, rejected(ProjectEditor.apply(twoDrumTracks, MoveClip(patternId(1), trackId(1), Beats(64.0)))))
        assertEquals(EditRejection.ClipKindMismatch, rejected(ProjectEditor.apply(twoDrumTracks, MoveClip(clipId(1), drumTrackId(2), Beats(64.0)))))
        assertEquals(EditRejection.UnknownTrack(TrackId("nope")), rejected(ProjectEditor.apply(twoDrumTracks, MoveClip(patternId(1), TrackId("nope"), Beats(0.0)))))
        assertEquals(EditRejection.UnknownClip(ClipId("nope")), rejected(ProjectEditor.apply(twoDrumTracks, MoveClip(ClipId("nope"), drumTrackId(1), Beats(0.0)))))
    }

    @Test
    fun theScissorsCutAPatternClipAtItsBarLineNearestThePosition() {
        // Bars 5–8 (beats 16 to 32) of a four-bar pattern that starts at its second bar.
        val before = project(drumTrack(1, patternClip(1, start = 16.0, length = 16.0, offsetBars = 1, name = "Chorus", pattern = backbeat(4).with(hit(DrumSound.Crash, 2, 0), HitLevel.Accent))))
        val after = assertUndoRedo(before, SplitClip(patternId(1), Beats(23.0), ClipId("left"), ClipId("right")))
        val clips = after.drums(1).patternClips
        assertEquals(listOf(ClipId("left"), ClipId("right")), clips.map { it.id })
        val (left, right) = clips
        assertEquals(Beats(16.0) to Beats(8.0), left.startBeats to left.lengthBeats)
        assertEquals(Beats(24.0) to Beats(8.0), right.startBeats to right.lengthBeats)
        assertEquals(1, left.offsetBars)
        assertEquals(3, right.offsetBars)
        assertEquals("Chorus", left.name)
        assertEquals("Chorus", right.name)
        assertEquals(before.pattern(1).pattern, left.pattern)
        assertEquals(before.pattern(1).pattern, right.pattern)
        // Together they play as the original: the same bar and step at every sixteenth of the span.
        val grid = StepGrid.of(TimeSignature.FourFour)
        val original = before.pattern(1)
        var beat = 16.0
        while (beat < 32.0) {
            val half = if (beat < 24.0) left else right
            assertEquals(PatternClock.stepAt(beat, original, grid, Swing.None), PatternClock.stepAt(beat, half, grid, Swing.None), "beat $beat")
            beat += 0.25
        }
        // The offset wraps: two bars on from the pattern's last bar is its second.
        val wrapped = project(drumTrack(1, patternClip(1, start = 0.0, length = 16.0, offsetBars = 3, pattern = backbeat(4))))
        val halves = applied(ProjectEditor.apply(wrapped, SplitClip(patternId(1), Beats(9.0), ClipId("left"), ClipId("right")))).drums(1).patternClips
        assertEquals(listOf(3, 1), halves.map { it.offsetBars })
        assertEquals(listOf(Beats(8.0), Beats(8.0)), halves.map { it.lengthBeats })
    }

    @Test
    fun theScissorsNeedAPositionInsideAndABarLineInside() {
        val one = project(drumTrack(1, patternClip(1, start = 4.0, length = 4.0), patternClip(2, start = 8.0, length = 12.0)))
        assertEquals(EditRejection.NoBarLineInside, rejected(ProjectEditor.apply(one, SplitClip(patternId(1), Beats(6.0)))))
        for (at in listOf(8.0, 20.0, 3.0, 25.0)) assertEquals(EditRejection.SplitOutsideClip, rejected(ProjectEditor.apply(one, SplitClip(patternId(2), Beats(at)))), "at $at")
        // Nearest the position, and strictly inside: never the clip's own start or end.
        fun cut(at: Double): Beats = applied(ProjectEditor.apply(one, SplitClip(patternId(2), Beats(at), ClipId("l"), ClipId("r")))).findPatternClip(ClipId("r"))!!.startBeats
        assertEquals(Beats(12.0), cut(8.5))
        assertEquals(Beats(12.0), cut(13.9))
        assertEquals(Beats(16.0), cut(14.1))
        assertEquals(Beats(16.0), cut(19.9))
        // A clip that starts between bar lines is cut on its own.
        val off = project(drumTrack(1, patternClip(1, start = 6.0, length = 8.0)))
        assertEquals(Beats(10.0), applied(ProjectEditor.apply(off, SplitClip(patternId(1), Beats(12.0), ClipId("l"), ClipId("r")))).findPatternClip(ClipId("r"))?.startBeats)
        // A cut makes one clip more: refused at the limit.
        val full = project(drumTrack(1, *Array(ProjectLimits.MAX_PATTERN_CLIPS - 1) { patternClip(it + 1, start = it * 4.0, length = 4.0) }, patternClip(256, start = 1020.0, length = 8.0)))
        assertEquals(EditRejection.PatternClipLimitReached, rejected(ProjectEditor.apply(full, SplitClip(patternId(256), Beats(1025.0)))))
    }

    @Test
    fun deleteRemovesAPatternClipWithItsPattern() {
        val after = assertUndoRedo(base, DeleteClip(patternId(1)))
        assertEquals(listOf(patternId(2)), after.drums(1).patternClips.map { it.id })
        assertNull(after.findPatternClip(patternId(1)))
        // The audio and its copies are untouched.
        assertEquals(base.assets, after.assets)
        assertEquals(base.tracks[0], after.tracks[0])
        val none = after.with(DeleteClip(patternId(2)))
        assertTrue(none.drums(1).patternClips.isEmpty())
        assertTrue(none.findTrack(drumTrackId(1))!!.isDrum)
    }

    // --- The edits of the other kind ---------------------------------------------------------------------------------

    @Test
    fun audioNeverLandsOnADrumTrackAndFollowTempoIsNotAPatternClips() {
        val audio = clip(5, 0.0)
        assertEquals(EditRejection.ClipKindMismatch, rejected(ProjectEditor.apply(base, ImportToTrack(drumTrackId(1), listOf(audio)))))
        val take = RecordTake(
            trackId = drumTrackId(1),
            assetId = stereoAssetId,
            asset = ProjectFixtures.stereoAsset,
            clipId = ClipId("take"),
            clip = ClipTemplate(assetId = stereoAssetId, name = "Take 1", offsetFrames = 0, lengthFrames = 48_000),
            startBeats = Beats(40.0),
        )
        assertEquals(EditRejection.ClipKindMismatch, rejected(ProjectEditor.apply(base, take)))
        assertEquals(EditRejection.UnknownClip(patternId(1)), rejected(ProjectEditor.apply(base, SetFollowsTempo(patternId(1), false))))
    }

    // --- The signature (FR-028) --------------------------------------------------------------------------------------

    @Test
    fun aSignatureChangeChangesNoPatternNoClipAndNoOffset() {
        val before = project(drumTrack(1, patternClip(1, start = 4.0, length = 12.0, offsetBars = 1, pattern = backbeat(2).with(hit(DrumSound.Crash, 1, 15), HitLevel.Soft))))
        for (signature in TimeSignature.entries) {
            val after = applied(ProjectEditor.apply(before, SetTimeSignature(signature)))
            assertEquals(signature, after.timeSignature)
            assertSame(before.tracks, after.tracks, signature.label)
        }
        val there = applied(ProjectEditor.apply(before, SetTimeSignature(TimeSignature.ThreeFour)))
        assertEquals(before, applied(ProjectEditor.apply(there, SetTimeSignature(TimeSignature.FourFour))))
    }

    @Test
    fun theOtherTrackEditsTreatADrumTrackAsATrack() {
        val renamed = applied(ProjectEditor.apply(base, RenameTrack(drumTrackId(1), "Kit")))
        assertEquals("Kit", renamed.findTrack(drumTrackId(1))?.name)
        assertEquals(base.drums(1), renamed.drums(1))
        val up = applied(ProjectEditor.apply(base, MoveTrack(drumTrackId(1), MoveDirection.Up)))
        assertEquals(listOf(drumTrackId(1), trackId(1)), up.tracks.map { it.id })
        val deleted = applied(ProjectEditor.apply(base, DeleteTrack(drumTrackId(1))))
        assertEquals(listOf(trackId(1)), deleted.tracks.map { it.id })
        assertFalse(deleted.hasDrums)
        assertEquals(SoundSettings.Default, base.drums(1).sounds)
    }
}
