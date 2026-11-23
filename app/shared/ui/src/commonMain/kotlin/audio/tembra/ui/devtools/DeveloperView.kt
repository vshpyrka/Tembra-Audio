package audio.tembra.ui.devtools

/**
 * Developer-only views, reachable solely through the debug launch argument whose value is [argument] (spec FR-022;
 * feature 013 FR-042, research R24).
 */
enum class DeveloperView(val argument: String) {
    TokenPreview("token-preview"),

    /** The curve toolkit's gallery (feature 013, contracts/curve-toolkit.md §C). */
    CurveGallery("curve-gallery"),
}
