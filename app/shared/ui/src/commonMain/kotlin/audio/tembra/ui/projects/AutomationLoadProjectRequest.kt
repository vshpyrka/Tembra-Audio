package audio.tembra.ui.projects

/**
 * The launch argument that builds the load project of feature 015's performance contract (`tembra.automation.load=1`
 * on Android, `--tembra-automation-load=1` on iOS; contracts/perf-instrumentation.md, phase `automation-load`; spec
 * SC-007). It carries nothing: the project is always the same one ([AutomationLoadProject]). Debug and measurement
 * builds only; parsed like the other debug requests, and any value but "1" asks for nothing.
 */
data object AutomationLoadProjectRequest {
    /** The request when [value] is "1", spaces around it aside; null for no argument and for any other text. */
    fun parse(value: String?): AutomationLoadProjectRequest? = if (value?.trim() == ON) AutomationLoadProjectRequest else null

    private const val ON = "1"
}
