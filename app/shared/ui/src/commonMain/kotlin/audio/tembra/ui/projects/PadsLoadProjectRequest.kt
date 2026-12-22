package audio.tembra.ui.projects

/**
 * The launch argument that builds the load project of feature 014's performance contract (`tembra.pads.load=1` on
 * Android, `--tembra-pads-load=1` on iOS; contracts/perf-instrumentation.md, phase `pads-load`; spec SC-008). It
 * carries nothing: the project is always the same one ([PadsLoadProject]). Debug and measurement builds only; parsed
 * like the other debug requests, and any value but "1" asks for nothing.
 */
data object PadsLoadProjectRequest {
    /** The request when [value] is "1", spaces around it aside; null for no argument and for any other text. */
    fun parse(value: String?): PadsLoadProjectRequest? = if (value?.trim() == ON) PadsLoadProjectRequest else null

    private const val ON = "1"
}
