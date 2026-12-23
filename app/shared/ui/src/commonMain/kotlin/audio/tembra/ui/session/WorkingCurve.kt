package audio.tembra.ui.session

import audio.tembra.core.automation.AutomationCurve
import audio.tembra.core.automation.AutomationSplice
import audio.tembra.core.automation.AutomationTarget
import audio.tembra.core.automation.AutomationWrite
import audio.tembra.core.automation.automation
import audio.tembra.core.automation.plain
import audio.tembra.core.automation.scale
import audio.tembra.core.project.Project

/**
 * A setting's curve while a pass writes it (feature 015, data-model.md §4.3; contracts/document-and-session.md §6
 * rule 3): the document's curve with the pass's finished stretches fitted in, by the editor's own splice and in the
 * order they ended. It is what the engine plays, the lane draws and the controls show from a release until the pass
 * ends, and it is exactly the curve the pass's one edit will leave in the document. Never saved.
 */
data class WorkingCurve(val target: AutomationTarget, val curve: AutomationCurve) {
    companion object {
        /**
         * The curve of [target] in [document] with those of [writes] that are its own fitted in, in their order; the
         * document's curve itself, which may be none, when the pass has written nothing to the setting or the setting
         * is not there any more.
         */
        fun of(document: Project, target: AutomationTarget, writes: List<AutomationWrite>): AutomationCurve? {
            var curve = document.automation(target)
            val scale = document.scale(target) ?: return curve
            val plain = document.plain(target) ?: return curve
            for (index in writes.indices) {
                val write = writes[index]
                if (write.target == target) curve = AutomationSplice.apply(curve, plain, write, scale)
            }
            return curve
        }
    }
}
