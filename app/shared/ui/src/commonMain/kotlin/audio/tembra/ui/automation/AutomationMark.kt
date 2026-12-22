package audio.tembra.ui.automation

/**
 * The mark on a control whose setting has a curve (feature 015, spec FR-008; data-model.md §4.2): [On] while the
 * setting follows its curve, [Off] while the curve is kept and switched off, [None] for a setting without one.
 */
enum class AutomationMark { None, On, Off }
