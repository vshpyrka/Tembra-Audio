package audio.tembra.ui.projects

/**
 * The launch argument that builds the load project of feature 013's performance contract (`tembra.effects.load=1` on
 * Android, `--tembra-effects-load=1` on iOS; contracts/perf-instrumentation.md "Journey `effects`", phase
 * `effects-load`; spec SC-005). It carries nothing: the project is always the same one ([EffectsLoadProject]). Debug
 * and measurement builds only; parsed like the other debug requests, and any value but "1" asks for nothing.
 */
data object EffectsLoadProjectRequest {
    /** The request when [value] is "1", spaces around it aside; null for no argument and for any other text. */
    fun parse(value: String?): EffectsLoadProjectRequest? = if (value?.trim() == ON) EffectsLoadProjectRequest else null

    private const val ON = "1"
}
