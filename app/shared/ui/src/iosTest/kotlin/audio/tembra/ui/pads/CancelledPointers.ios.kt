package audio.tembra.ui.pads

/** The iOS lane's test input sends nothing for `cancel()`: a pointer input never learns that its pointer is gone. */
internal actual val testInputCancelsPointers: Boolean = false
