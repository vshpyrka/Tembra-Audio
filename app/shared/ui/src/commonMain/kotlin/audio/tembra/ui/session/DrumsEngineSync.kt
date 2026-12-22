package audio.tembra.ui.session

import audio.tembra.core.drums.DrumKit
import audio.tembra.core.drums.DrumSound
import audio.tembra.core.drums.HitLevel
import audio.tembra.core.project.AddAutomationPoint
import audio.tembra.core.project.AddDrumTrack
import audio.tembra.core.project.AddEffect
import audio.tembra.core.project.AddPatternClip
import audio.tembra.core.project.AddTrack
import audio.tembra.core.project.AdjustEffect
import audio.tembra.core.project.ClearAutomation
import audio.tembra.core.project.DeleteClip
import audio.tembra.core.project.DeleteTrack
import audio.tembra.core.project.DuplicatePatternClip
import audio.tembra.core.project.ImportAsNewTracks
import audio.tembra.core.project.ImportToTrack
import audio.tembra.core.project.MoveAutomationPoints
import audio.tembra.core.project.MoveClip
import audio.tembra.core.project.MoveEffect
import audio.tembra.core.project.MoveTrack
import audio.tembra.core.project.PaintHit
import audio.tembra.core.project.Project
import audio.tembra.core.project.ProjectEdit
import audio.tembra.core.project.RecordAutomation
import audio.tembra.core.project.RecordTake
import audio.tembra.core.project.RemoveAutomationPoints
import audio.tembra.core.project.RemoveEffect
import audio.tembra.core.project.RenameProject
import audio.tembra.core.project.RenameTrack
import audio.tembra.core.project.SetAutomationBend
import audio.tembra.core.project.SetAutomationOn
import audio.tembra.core.project.SetCountIn
import audio.tembra.core.project.SetDescription
import audio.tembra.core.project.SetEffectOn
import audio.tembra.core.project.SetEffectSettings
import audio.tembra.core.project.SetFollowsTempo
import audio.tembra.core.project.SetGain
import audio.tembra.core.project.SetHit
import audio.tembra.core.project.SetKey
import audio.tembra.core.project.SetKit
import audio.tembra.core.project.SetLabel
import audio.tembra.core.project.SetMasterVolume
import audio.tembra.core.project.SetMuted
import audio.tembra.core.project.SetPan
import audio.tembra.core.project.SetPattern
import audio.tembra.core.project.SetPatternClipLength
import audio.tembra.core.project.SetPatternLength
import audio.tembra.core.project.SetRackOn
import audio.tembra.core.project.SetSoloed
import audio.tembra.core.project.SetSoundGain
import audio.tembra.core.project.SetSoundMuted
import audio.tembra.core.project.SetSoundSoloed
import audio.tembra.core.project.SetSwing
import audio.tembra.core.project.SetTempo
import audio.tembra.core.project.SetTimeSignature
import audio.tembra.core.project.SplitClip
import audio.tembra.core.project.TrackId
import audio.tembra.core.project.hasDrums
import audio.tembra.core.project.isDrum
import audio.tembra.data.projects.DrumKitSource
import audio.tembra.engine.DrumsAudio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.yield
import kotlin.time.TimeSource

/**
 * Keeps the engine's drums in step with the open project (feature 014; contracts/document-and-session.md §4.1): the
 * table of the drum tracks and their pattern clips, sent whole whenever what it is made from changed, and the kits,
 * loaded once for the engine's life.
 *
 * The table goes one of two ways. **Paired**, when the tracks' order may have changed (a new transport, a step of the
 * history, an edit that adds, moves or removes a track): the engine takes it together with the arrangement set next,
 * so the caller sends that arrangement right after, and a drum track never sounds at another track's index for a
 * block. **Alone**, for everything else the table carries: a pattern, a pattern clip, a kit, the swing, a sound's
 * setting, the grid of a new signature. Its version rises by one with every send. A project without a drum track sends
 * nothing, except once when its last one goes: then the engine is told to drop its table.
 *
 * Nothing is sent between [unbind] and [bind]: a closed transport holds no table, and the one that opens next gets it
 * whole. Every member but [loadKits] is a bounded call on the caller's thread, the session's.
 *
 * `kotlin-concurrency-and-flow`: this class owns no scope and launches nothing. [loadKits] suspends, so its caller,
 * the session, decides where it runs, launches it once at its own named site and owns its cancellation.
 */
internal class DrumsEngineSync(
    private val drums: DrumsAudio,
    private val kits: DrumKitSource,
    private val clock: TimeSource,
    /** The intervals that end at the engine's word (US9): given in measurement builds only, null otherwise. */
    private val acks: DrumsAckWatcher? = null,
) {
    private val mapper = DrumTableMapper()

    /** The version of the table sent last, for the app's life: the engine says back which one its callback plays. */
    private var version = 0

    /** A transport is open. */
    private var bound = false

    /** The open transport holds a table. */
    private var held = false

    /** A transport opened: it holds no table yet, and its tracks get tokens of their own. [restore] sends it the table. */
    fun bind() {
        bound = true
        held = false
        mapper.reset()
    }

    /** The transport closed or is closing and took its table with it. */
    fun unbind() {
        bound = false
        held = false
        acks?.close()
    }

    /**
     * The table of [project], paired with the arrangement the caller sets next: for a transport that just opened and
     * for every step of the history, which may have changed anything.
     */
    fun restore(project: Project) = send(project, paired = true)

    /**
     * The smallest update for a settled [edit] that turned [before] into [after]. For an edit of the tracks' order it
     * is the table paired, and the caller sets the arrangement right after; for an edit of what the table carries it
     * is the table alone; for every other edit nothing.
     */
    fun apply(before: Project, after: Project, edit: ProjectEdit) {
        val sent = version
        when (edit) {
            is AddTrack, is AddDrumTrack, is MoveTrack, is DeleteTrack, is ImportAsNewTracks -> send(after, paired = true)
            is AddPatternClip, is DuplicatePatternClip, is SetPatternClipLength, is SetHit, is PaintHit, is SetPattern, is SetPatternLength,
            is SetKit, is SetSwing, is SetSoundGain, is SetSoundMuted, is SetSoundSoloed,
            -> send(after, paired = false)
            // The grid: the steps a bar shows and a step's length in beats are the signature's.
            is SetTimeSignature -> send(after, paired = false)
            // A clip of either kind: the table's only when a drum track's content is another than before.
            is SplitClip, is MoveClip, is DeleteClip -> if (drumsDiffer(before, after)) send(after, paired = false)
            // The strip (gain, pan, mute, solo, rack) is the track's and the mixer's; the rest is not the engine's at all.
            is SetGain, is SetPan, is SetMuted, is SetSoloed, is SetTempo, is SetMasterVolume,
            is RenameProject, is SetDescription, is SetKey, is RenameTrack, is SetLabel, is SetCountIn,
            is ImportToTrack, is RecordTake, is SetFollowsTempo,
            is AddEffect, is RemoveEffect, is MoveEffect, is SetEffectOn, is SetRackOn, is SetEffectSettings, is AdjustEffect,
            -> Unit
            // Feature 015: a curve belongs to a setting of the strip or of a rack, never to the drum table.
            is AddAutomationPoint, is MoveAutomationPoints, is RemoveAutomationPoints, is SetAutomationBend, is SetAutomationOn,
            is ClearAutomation, is RecordAutomation,
            -> Unit
        }
        if (acks != null && version != sent) acks.tableSent(edit, version)
    }

    /**
     * One sound of [track] at the callback's next block: a tap on a pad or the audition of a hit just set. Nothing for
     * a track that is no drum track of [project] and while no transport is open.
     */
    fun trigger(project: Project, track: TrackId, sound: DrumSound, level: HitLevel) {
        if (!bound) return
        val index = project.tracks.indexOfFirst { it.id == track }
        if (index !in 0 until DrumsAudio.MAX_TRACKS || !project.tracks[index].isDrum) return
        acks?.padPressed()
        drums.triggerDrum(index, sound, level)
    }

    /**
     * Loads the four kits' 32 sounds into the engine, kit by kit in the kits' order, and says how it went. A sound
     * whose file cannot be read or that the engine refuses is left out and silent; the others are loaded all the
     * same. Between two sounds it yields, so a call waiting for the dispatcher it runs on (a transport opening) gets
     * its turn, and a cancellation of the caller ends it there.
     */
    suspend fun loadKits(): KitLoad {
        val started = clock.markNow()
        var loaded = 0
        var total = 0
        for (kit in DrumKit.entries) {
            for (sound in DrumSound.entries) {
                total++
                if (load(kit, sound)) loaded++
                yield()
            }
        }
        return KitLoad(loaded = loaded, total = total, elapsedMillis = started.elapsedNow().inWholeMilliseconds)
    }

    private suspend fun load(kit: DrumKit, sound: DrumSound): Boolean = try {
        drums.loadDrumSound(kit, sound, kits.bytes(kit, sound))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (unreadable: Exception) {
        false
    }

    private fun send(project: Project, paired: Boolean) {
        if (!bound) return
        if (!project.hasDrums) {
            // The last drum track went, by an edit or by a step of the history; a project that had none sends nothing.
            if (held) {
                held = false
                drums.setDrums(null, withNextArrangement = paired)
            }
            return
        }
        val table = mapper.map(project, version + 1) ?: return
        version = table.version
        held = true
        drums.setDrums(table, withNextArrangement = paired)
    }

    /** True when a drum track's content, or which track is a drum track at which index, differs between the two. */
    private fun drumsDiffer(before: Project, after: Project): Boolean {
        if (before.tracks.size != after.tracks.size) return true
        for (index in before.tracks.indices) {
            val was = before.tracks[index]
            val now = after.tracks[index]
            if (was.id != now.id || was.drums !== now.drums) return true
        }
        return false
    }
}
