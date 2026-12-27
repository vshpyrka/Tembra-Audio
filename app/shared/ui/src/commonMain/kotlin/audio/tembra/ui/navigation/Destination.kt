package audio.tembra.ui.navigation

import audio.tembra.ui.profile.ProfileShown
import audio.tembra.ui.theme.TembraIcon

/**
 * The six places a user can go (data-model.md §1 of feature 002; Pads is the fourth since feature 014, constitution v1.5.0). Declaration order is display order (spec FR-002) and the first
 * entry is the start destination; the shell reads this registry and never `when`s over destinations for layout.
 * [placeholderMessage] is the one sentence FR-011 and FR-013 require, kept as data so tests can assert the exact text.
 */
enum class Destination(
    val id: String,
    val label: String,
    val title: String,
    val icon: TembraIcon,
    val hasSupportingPane: Boolean,
    val placeholderMessage: String,
) {
    Timeline("timeline", "Timeline", "Timeline", TembraIcon.Timeline, hasSupportingPane = false, "The timeline arranger arrives with the transport and timeline feature."),
    Tuner("tuner", "Tuner", "Tuner", TembraIcon.Tuner, hasSupportingPane = false, "The instrument tuner arrives with the tuner feature."),
    Metronome("metronome", "Metronome", "Metronome", TembraIcon.Metronome, hasSupportingPane = false, "The metronome arrives with the metronome feature."),
    Pads("pads", "Pads", "Pads", TembraIcon.GridView, hasSupportingPane = false, "The drum sequencer arrives with the drum sequencer feature."),
    Projects("projects", "Projects", "Projects", TembraIcon.Projects, hasSupportingPane = false, "Your projects and library arrive with the projects feature."),
    Profile("profile", "Profile", "Profile", TembraIcon.Profile, hasSupportingPane = false, "Your profile and sign-in arrive with the collaboration feature."),
    ;

    /**
     * Whether the destination shows the transport bar and so keeps the engine's transport (constitution v1.3.6: the
     * Timeline and, since feature 014, Pads, the drum sequencer of the open project, with the screens opened from the
     * Timeline, which are entries above it and not destinations: a track's settings and, since feature 013, the
     * master's effects; never Tuner, Metronome, Projects or Profile, whose audio needs an idle engine). Effects is not
     * a destination (v1.3.6). Between two destinations that host it the transport stays attached and playback goes on.
     */
    val hostsTransport: Boolean get() = this == Timeline || this == Pads

    companion object {
        /**
         * The destinations the navigation offers, in display order: Pads only with the [drumSequencer] (hidden from
         * release builds since 2026-12-25), Profile only when [ProfileShown] says so (hidden since 2026-12-27).
         */
        fun shown(drumSequencer: Boolean): List<Destination> =
            entries.filter { (it != Pads || drumSequencer) && (it != Profile || ProfileShown) }
    }
}
