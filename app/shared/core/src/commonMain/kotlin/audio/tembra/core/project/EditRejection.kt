package audio.tembra.core.project

import audio.tembra.core.effects.EffectId

/** Every reason [ProjectEditor] refuses an edit, each a small data holder the UI can name in a message. */
sealed interface EditRejection {
    data class UnknownTrack(val id: TrackId) : EditRejection

    data class UnknownClip(val id: ClipId) : EditRejection

    data class UnknownAsset(val id: AudioAssetId) : EditRejection

    /** The trimmed project name is empty or longer than 60 characters. */
    data object ProjectNameOutOfRange : EditRejection

    /** The trimmed description is longer than 120 characters. */
    data object DescriptionTooLong : EditRejection

    /** The trimmed track name is longer than 40 characters. */
    data object TrackNameTooLong : EditRejection

    /** Move up on the first track or move down on the last. */
    data object TrackAtEnd : EditRejection

    /** The split position is not strictly inside the clip. */
    data object SplitOutsideClip : EditRejection

    /** The split position lies within a hundredth of a second of a clip edge. */
    data object SplitTooCloseToEdge : EditRejection

    /** A cross-track move whose span another clip already occupies. */
    data object SpanOccupied : EditRejection

    /** The arrangement already holds the engine's maximum of tracks. */
    data object TrackLimitReached : EditRejection

    /** The arrangement already holds the engine's maximum of clips. */
    data object ClipLimitReached : EditRejection

    /** The take is shorter than a hundredth of a second at its asset's rate (feature 010, spec FR-011). */
    data object TakeTooShort : EditRejection

    /** A pan outside −100..100 (feature 012, spec FR-006); the controls clamp before they edit, so only a bad caller sees it. */
    data object PanOutOfRange : EditRejection

    /** The rack of the edit's target holds no effect with this id (feature 013). */
    data class UnknownEffect(val id: EffectId) : EditRejection

    /** The rack already holds its eight effects (feature 013, spec FR-009, FR-011). */
    data object RackFull : EditRejection

    /** Move up on a rack's first effect or move down on its last (feature 013, spec FR-012). */
    data object EffectAtEnd : EditRejection

    /**
     * The settings are another effect type's than the effect's, or the effect is of a type this version does not know,
     * which may only be moved and removed (feature 013, spec FR-038).
     */
    data object EffectTypeMismatch : EditRejection

    /**
     * A setting outside its range, or an equaliser without its four bands (feature 013); the controls clamp before
     * they edit, so only a bad caller sees it.
     */
    data object EffectSettingOutOfRange : EditRejection

    /** A drum edit named a track that holds no drums (feature 014). */
    data object NotADrumTrack : EditRejection

    /** Audio on a drum track, or a pattern clip on an audio track (feature 014, spec FR-012, FR-021). */
    data object ClipKindMismatch : EditRejection

    /** The project already holds the engine's 256 pattern clips (feature 014, spec FR-014). */
    data object PatternClipLimitReached : EditRejection

    /** A pattern clip shorter than one bar, or less than one bar free for a duplicate (feature 014, spec FR-020, FR-023). */
    data object PatternClipTooShort : EditRejection

    /**
     * A pattern clip's length that is not a whole number of bars from its start (feature 014, spec FR-020); the handle
     * and the keys ask `PatternClipSpan` first, so only a bad caller sees it.
     */
    data object PatternClipOffBarLine : EditRejection

    /** The scissors on a pattern clip with no bar line strictly inside it (feature 014, spec FR-022). */
    data object NoBarLineInside : EditRejection

    /** A hit outside its pattern: a bar the pattern does not have, or a step beyond the twenty a bar stores (feature 014). */
    data object StepOutOfRange : EditRejection

    /** A pattern that is not one, two or four bars long (feature 014, spec FR-027). */
    data object PatternLengthInvalid : EditRejection

    /** A swing outside 0..100 (feature 014, spec FR-050); the control clamps before it edits. */
    data object SwingOutOfRange : EditRejection

    /** A sound's level above +6 dB or not a number (feature 014, spec FR-048); the control clamps before it edits. */
    data object SoundGainOutOfRange : EditRejection

    /** The curve already holds its 4 000 points, or a pass would leave it with more (feature 015, spec FR-020). */
    data object AutomationPointLimit : EditRejection

    /**
     * An automation edit named a setting that cannot follow a curve: a key the effect's type does not have, or an
     * effect of a type this version does not know (feature 015, spec FR-003). An unknown track or effect is refused
     * as [UnknownTrack] and [UnknownEffect].
     */
    data object UnknownAutomationSetting : EditRejection

    /** An edit of a curve named a setting that has none (feature 015). */
    data object NoAutomation : EditRejection

    /**
     * An automation edit that would break a curve's rules (feature 015; data-model.md §1.7): places out of order, a
     * third point at one place, a value outside the setting's range, or points the curve does not have. The lane asks
     * `PointPlacement` and the scale before it edits, so only a bad caller sees it.
     */
    data object AutomationOutOfRange : EditRejection
}
