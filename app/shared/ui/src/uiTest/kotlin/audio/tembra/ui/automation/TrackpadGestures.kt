package audio.tembra.ui.automation

/**
 * Says that the case which follows injects a trackpad's pinch and its two-finger swipe, declared per platform and
 * never probed silently. Where this lane's test input sends those gestures it does nothing. On Android they arrived
 * with Android 14 (API 34): before it a trackpad scrolls as a mouse wheel does, which the wheel's case holds, and the
 * case is skipped there by an assumption that the run reports, as `TrackpadGesturesTest` is.
 */
internal expect fun assumeTrackpadGestures()
