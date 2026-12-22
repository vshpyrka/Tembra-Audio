package audio.tembra.core.project

import audio.tembra.core.automation.AutomationWrite
import kotlinx.collections.immutable.PersistentList

/**
 * One recorded pass (feature 015, spec FR-034, FR-036): every stretch the pass wrote, on every setting, as one undo
 * step. Each write is fitted into its setting's curve in the order given (`AutomationSplice`), and each written
 * curve is on afterwards. Rejected whole when one write breaks a rule or would leave a curve with more than 4 000
 * points; the recorder thins a pass before it sends it.
 */
data class RecordAutomation(val writes: PersistentList<AutomationWrite>) : ProjectEdit
