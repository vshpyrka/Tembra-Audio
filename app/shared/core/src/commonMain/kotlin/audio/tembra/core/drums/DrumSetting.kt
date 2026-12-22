package audio.tembra.core.drums

/**
 * Which of a drum track's settings a step changed (feature 014; contracts/document-and-session.md §3): what
 * `ProjectChange.DrumSettingChanged` names, so a screen can say "Undid: kit" or "Undid: Snare level".
 */
sealed interface DrumSetting {
    data object Kit : DrumSetting

    data object Swing : DrumSetting

    data class SoundLevel(val sound: DrumSound) : DrumSetting

    data class SoundMute(val sound: DrumSound) : DrumSetting

    data class SoundSolo(val sound: DrumSound) : DrumSetting
}
