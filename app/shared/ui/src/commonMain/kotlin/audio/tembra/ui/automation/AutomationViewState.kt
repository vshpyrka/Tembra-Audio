package audio.tembra.ui.automation

import androidx.compose.runtime.Immutable
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.scale
import audio.tembra.core.effects.RackTarget
import audio.tembra.core.project.Project
import audio.tembra.core.project.findTrack
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentSet

/**
 * What the screens remember of the open project's automation beside the document (feature 015, data-model.md §4.1;
 * spec FR-062): held by [AutomationViewStore] while the project is open and never saved.
 */
@Immutable
data class AutomationViewState(
    /** The rows whose lane is open, in the order they were opened. */
    val lanes: PersistentList<RackTarget> = persistentListOf(),
    /** The setting each row's lane shows, and showed last: a lane that is opened again shows it again. */
    val shown: PersistentMap<RackTarget, AutomationTarget> = persistentMapOf(),
    val selection: PointSelection? = null,
    val cursor: PointCursor? = null,
    /** The settings "Record moves" is on for. */
    val armed: PersistentSet<AutomationTarget> = persistentSetOf(),
    val request: ShowRequest? = null,
) {
    /** The setting the lane of [owner]'s row shows or would show: the one it showed last, else the row's volume. */
    fun settingOf(owner: RackTarget): AutomationTarget = shown[owner] ?: volumeOf(owner)

    /** [owner]'s lane open, after those that were; one that is open stays where it is. */
    fun opened(owner: RackTarget): AutomationViewState = if (owner in lanes) this else copy(lanes = lanes.adding(owner))

    /** [owner]'s lane closed, and with it its selection and the keys' point; the setting it showed is remembered. */
    fun closed(owner: RackTarget): AutomationViewState = if (owner !in lanes) {
        this
    } else {
        copy(
            lanes = lanes.removing(owner),
            selection = selection?.takeUnless { it.target.owner == owner },
            cursor = cursor?.takeUnless { it.target.owner == owner },
        )
    }

    /**
     * The lane opened last alone (spec FR-005): what a window that takes one lane at a time holds. The others close as
     * [closed] closes them, each with its selection and the keys' point, the setting it showed remembered and its
     * settings left armed. The same state with one lane open or none.
     */
    fun onlyLastLane(): AutomationViewState {
        if (lanes.size <= 1) return this
        val last = lanes.last()
        return copy(
            lanes = persistentListOf(last),
            selection = selection?.takeIf { it.target.owner == last },
            cursor = cursor?.takeIf { it.target.owner == last },
        )
    }

    /**
     * [owner]'s lane showing [target], a setting of that row; a selection and the keys' point on the setting it showed
     * before are dropped, since their points are no longer on show.
     */
    fun showing(owner: RackTarget, target: AutomationTarget): AutomationViewState {
        if (target.owner != owner || settingOf(owner) == target) return this
        return copy(
            shown = shown.putting(owner, target),
            selection = selection?.takeUnless { it.target.owner == owner },
            cursor = cursor?.takeUnless { it.target.owner == owner },
        )
    }

    /** "Record moves" on or off for [target] (spec FR-031); the same state when it is so already. */
    fun arming(target: AutomationTarget, armed: Boolean): AutomationViewState = when {
        armed == (target in this.armed) -> this
        armed -> copy(armed = this.armed.adding(target))
        else -> copy(armed = this.armed.removing(target))
    }

    /** None of [targets] armed any more; the same state when none of them was. */
    fun disarmed(targets: Collection<AutomationTarget>): AutomationViewState {
        var left = armed
        for (target in targets) left = left.removing(target)
        return if (left.size == armed.size) this else copy(armed = left)
    }

    /**
     * This state with what [project] no longer has taken out (data-model.md §4.1): the lane of a row that is gone, the
     * remembered setting of such a row and one that names nothing any more (its lane shows the volume again), a
     * selection and a keys' point whose points are gone or whose lane is closed or shows another setting, an armed
     * setting that no longer resolves, and a request for one. The same object when nothing goes.
     *
     * A selection names its points by their places, so it goes as well when its curve has another number of points
     * than it was made on ([PointSelection.of]): a point was added or removed behind it, by an undo, a redo or a
     * recorded pass, and its places may name other points now. For the same reason a selection and a keys' point of a
     * setting in [written], what the pass that is being recorded has written so far, go at once: the pass replaces
     * the points it runs over, whatever their number is afterwards.
     */
    fun reconciled(project: Project, written: Set<AutomationTarget> = emptySet()): AutomationViewState {
        val lanes = if (lanes.all { project.has(it) }) lanes else lanes.filter { project.has(it) }.toPersistentList()
        var shown = shown
        for ((owner, target) in this.shown) if (!project.has(owner) || project.scale(target) == null) shown = shown.removing(owner)
        fun onShow(target: AutomationTarget, last: Int, of: Int = PointSelection.UNCOUNTED): Boolean {
            val owner = target.owner
            if (target in written || owner !in lanes || (shown[owner] ?: volumeOf(owner)) != target) return false
            val points = project.automation(target)?.points?.size ?: 0
            return last < points && (of == PointSelection.UNCOUNTED || of == points)
        }
        val selection = selection?.takeIf { it.count > 0 && it.first >= 0 && onShow(it.target, it.last, it.of) }
        val cursor = cursor?.takeIf { it.index >= 0 && onShow(it.target, it.index) }
        val armed = if (armed.all { project.scale(it) != null }) armed else armed.filter { project.scale(it) != null }.toPersistentSet()
        val request = request?.takeIf { project.scale(it.target) != null }
        val same = lanes === this.lanes && shown === this.shown && selection == this.selection && cursor == this.cursor && armed === this.armed && request == this.request
        return if (same) this else AutomationViewState(lanes, shown, selection, cursor, armed, request)
    }

    companion object {
        /** The setting a row's lane opens on the first time: the track's volume, the master's volume. */
        fun volumeOf(owner: RackTarget): AutomationTarget = when (owner) {
            is RackTarget.Track -> AutomationTarget.TrackVolume(owner.id)
            RackTarget.Master -> AutomationTarget.MasterVolume
        }

        /** The row of [owner] exists in this project: the master's always does. */
        private fun Project.has(owner: RackTarget): Boolean = when (owner) {
            is RackTarget.Track -> findTrack(owner.id) != null
            RackTarget.Master -> true
        }
    }
}
