package audio.tembra.ui.shortcuts

import audio.tembra.core.drums.HitLevel
import audio.tembra.ui.navigation.Destination

/** Targets for every scope that record the action each call stands for (feature 011's dispatcher test). */
class RecordingTargets(private val record: (ShortcutAction) -> Unit) {
    private val shell = object : ShellShortcuts {
        override fun open(destination: Destination): Boolean {
            record(
                when (destination) {
                    Destination.Timeline -> ShortcutAction.OpenTimeline
                    Destination.Tuner -> ShortcutAction.OpenTuner
                    Destination.Metronome -> ShortcutAction.OpenMetronome
                    Destination.Pads -> ShortcutAction.OpenPads
                    Destination.Projects -> ShortcutAction.OpenProjects
                    Destination.Profile -> ShortcutAction.OpenProfile
                },
            )
            return true
        }

        override fun showShortcuts(): Boolean = true.also { record(ShortcutAction.ShowShortcuts) }

        override fun closeOverlay(): Boolean = true.also { record(ShortcutAction.CloseOverlay) }
    }
    private val timeline = object : TimelineShortcuts {
        override fun playPause() = true.also { record(ShortcutAction.TimelinePlayPause) }
        override fun skipToStart() = true.also { record(ShortcutAction.TimelineSkipToStart) }
        override fun step(direction: Int, bar: Boolean) = true.also {
            record(
                when {
                    bar && direction < 0 -> ShortcutAction.TimelineBarBack
                    bar -> ShortcutAction.TimelineBarForward
                    direction < 0 -> ShortcutAction.TimelineStepBack
                    else -> ShortcutAction.TimelineStepForward
                },
            )
        }
        override fun split() = true.also { record(ShortcutAction.TimelineSplit) }
        override fun deleteClip() = true.also { record(ShortcutAction.TimelineDeleteClip) }
        override fun undo() = true.also { record(ShortcutAction.TimelineUndo) }
        override fun redo() = true.also { record(ShortcutAction.TimelineRedo) }
        override fun zoom(steps: Int) = true.also { record(if (steps > 0) ShortcutAction.TimelineZoomIn else ShortcutAction.TimelineZoomOut) }
        override fun toggleMute() = true.also { record(ShortcutAction.TimelineMute) }
        override fun toggleSolo() = true.also { record(ShortcutAction.TimelineSolo) }
        override fun arm() = true.also { record(ShortcutAction.TimelineArm) }
        override fun record() = true.also { this@RecordingTargets.record(ShortcutAction.TimelineRecord) }
        override fun toggleMonitor() = true.also { record(ShortcutAction.TimelineMonitor) }
        override fun toggleMixer() = true.also { record(ShortcutAction.TimelineMixer) }
        override fun trackEffects() = true.also { record(ShortcutAction.TrackEffects) }
        override fun editPattern() = true.also { record(ShortcutAction.TimelineEditPattern) }
        override fun resizePattern(bars: Int) = true.also { record(if (bars > 0) ShortcutAction.TimelinePatternLonger else ShortcutAction.TimelinePatternShorter) }
        override fun duplicate() = true.also { record(ShortcutAction.TimelineDuplicate) }
    }
    private val metronome = object : MetronomeShortcuts {
        override fun startStop() = true.also { record(ShortcutAction.MetronomeStartStop) }
        override fun changeTempo(delta: Int) = true.also {
            record(
                when (delta) {
                    1 -> ShortcutAction.MetronomeTempoUp
                    -1 -> ShortcutAction.MetronomeTempoDown
                    10 -> ShortcutAction.MetronomeTempoUpTen
                    else -> ShortcutAction.MetronomeTempoDownTen
                },
            )
        }
        override fun tapTempo() = true.also { record(ShortcutAction.MetronomeTapTempo) }
    }
    private val tuner = object : TunerShortcuts {
        override fun autoListen() = true.also { record(ShortcutAction.TunerAutoListen) }
        override fun byEar() = true.also { record(ShortcutAction.TunerByEar) }
        override fun playString(number: Int) = true.also { record(ShortcutAction.entries.first { it.name == "TunerPlayString$number" }) }
        override fun stopTone() = true.also { record(ShortcutAction.TunerStopTone) }
        override fun toggleLoop() = true.also { record(ShortcutAction.TunerToggleLoop) }
    }
    private val projects = object : ProjectsShortcuts {
        override fun focusSearch() = true.also { record(ShortcutAction.ProjectsFocusSearch) }
        override fun newProject() = true.also { record(ShortcutAction.ProjectsNewProject) }
    }
    private val mixer = object : MixerShortcuts {
        override fun faderStep(direction: Int) = true.also { record(if (direction > 0) ShortcutAction.MixerFaderUp else ShortcutAction.MixerFaderDown) }
        override fun knobStep(direction: Int) = true.also { record(if (direction > 0) ShortcutAction.MixerKnobRight else ShortcutAction.MixerKnobLeft) }
        override fun page(direction: Int) = true.also { record(if (direction > 0) ShortcutAction.MixerPageUp else ShortcutAction.MixerPageDown) }
        override fun home() = true.also { record(ShortcutAction.MixerHome) }
        override fun mute() = true.also { record(ShortcutAction.MixerMute) }
        override fun solo() = true.also { record(ShortcutAction.MixerSolo) }
    }
    private val effects = object : EffectShortcuts {
        override fun step(dx: Int, dy: Int) = true.also {
            record(
                when {
                    dy > 0 -> ShortcutAction.EffectStepUp
                    dy < 0 -> ShortcutAction.EffectStepDown
                    dx < 0 -> ShortcutAction.EffectStepLeft
                    else -> ShortcutAction.EffectStepRight
                },
            )
        }
        override fun page(direction: Int) = true.also { record(if (direction > 0) ShortcutAction.EffectPageUp else ShortcutAction.EffectPageDown) }
        override fun home() = true.also { record(ShortcutAction.EffectHome) }
    }

    private val pads = object : PadsShortcuts {
        override fun moveCursor(direction: Int) = true.also { record(if (direction < 0) ShortcutAction.PadsCursorLeft else ShortcutAction.PadsCursorRight) }
        override fun cursorToEnd(last: Boolean) = true.also { record(if (last) ShortcutAction.PadsCursorLast else ShortcutAction.PadsCursorFirst) }
        override fun neighbourSound(direction: Int) = true.also { record(if (direction < 0) ShortcutAction.PadsSoundUp else ShortcutAction.PadsSoundDown) }
        override fun tap() = true.also { record(ShortcutAction.PadsTapStep) }
        override fun setLevel(level: HitLevel?) = true.also {
            record(
                when (level) {
                    HitLevel.Soft -> ShortcutAction.PadsSoft
                    HitLevel.Normal -> ShortcutAction.PadsNormal
                    HitLevel.Accent -> ShortcutAction.PadsAccent
                    null -> ShortcutAction.PadsRemoveHit
                },
            )
        }
        override fun turnBar(direction: Int) = true.also { record(if (direction < 0) ShortcutAction.PadsBarBack else ShortcutAction.PadsBarForward) }
        override fun toggleLoop() = true.also { record(ShortcutAction.PadsLoop) }
        override fun toggleMute() = true.also { record(ShortcutAction.PadsMute) }
        override fun toggleSolo() = true.also { record(ShortcutAction.PadsSolo) }
    }

    val all = ShortcutTargets(shell = shell, timeline = timeline, tuner = tuner, metronome = metronome, projects = projects, mixer = mixer, effects = effects, pads = pads)
}
