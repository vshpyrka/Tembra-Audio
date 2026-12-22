package audio.tembra.core.automation

import audio.tembra.core.project.Project

/*
 * What a project answers about its automation (feature 015, data-model.md §1.4 to §1.6): pure functions over the
 * document, kept beside the holders as extensions so the serialisable classes stay plain (as `ProjectDerived.kt`).
 */

/**
 * True when any holder holds a curve or a kept curve object: the document is then written at version 3
 * (data-model.md §1.6).
 */
val Project.hasAutomation: Boolean
    get() = masterAutomation != null ||
        masterEffects.chain.any { !it.automation.isEmpty } ||
        tracks.any { track -> track.automation != null || track.effects.chain.any { !it.automation.isEmpty } }
