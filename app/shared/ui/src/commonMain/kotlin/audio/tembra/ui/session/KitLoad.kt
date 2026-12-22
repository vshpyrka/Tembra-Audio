package audio.tembra.ui.session

/**
 * How the one load of the kits went (feature 014, spec FR-049): [loaded] of [total] sounds are the engine's now, after
 * [elapsedMillis]. A sound that is not among them is silent.
 */
internal data class KitLoad(val loaded: Int, val total: Int, val elapsedMillis: Long) {
    val failed: Int get() = total - loaded
}
