package audio.tembra.engine

/**
 * One drum track as the engine plays it (`tembra_drum_track`). [index] is the track's place in the arrangement, whose
 * strip (gain, pan, mute, solo, rack) the drums sound through. [token] is stable for the track within a transport, so
 * voices that ring keep ringing when the track moves to another index. [kit] is the kit's index (an unknown kit plays
 * as 0), [swing] 0..100, [gains] the eight sounds' linear gains in the kit's order and [audibleMask] one bit a sound,
 * set when it is heard by its own mute and solo among the track's sounds.
 *
 * Equal by what it holds, the gains included, so two tables can be compared.
 */
class DrumTrackRender(
    val index: Int,
    val token: Int,
    val kit: Int,
    val swing: Int,
    val gains: FloatArray,
    val audibleMask: Int,
) {
    init {
        require(index in 0 until DrumsAudio.MAX_TRACKS) { "a track index is 0..${DrumsAudio.MAX_TRACKS - 1}, was $index" }
        require(gains.size == DrumsAudio.SOUNDS) { "a drum track has ${DrumsAudio.SOUNDS} gains, was ${gains.size}" }
    }

    override fun equals(other: Any?): Boolean =
        this === other || (
            other is DrumTrackRender && index == other.index && token == other.token && kit == other.kit && swing == other.swing &&
                audibleMask == other.audibleMask && gains.contentEquals(other.gains)
            )

    override fun hashCode(): Int {
        var result = index
        result = 31 * result + token
        result = 31 * result + kit
        result = 31 * result + swing
        result = 31 * result + audibleMask
        return 31 * result + gains.contentHashCode()
    }

    override fun toString(): String = "DrumTrackRender(index=$index, token=$token, kit=$kit, swing=$swing, gains=${gains.contentToString()}, audibleMask=$audibleMask)"
}
