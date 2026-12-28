package audio.tembra.ui.automation

import android.os.Build
import org.junit.Assume.assumeTrue

/** A trackpad's pinch and swipe arrived in Android 14 (API 34): on a device before it the case is skipped, and the run says so. */
internal actual fun assumeTrackpadGestures() {
    assumeTrue("trackpad pinch and swipe gestures arrived in Android 14 (API 34); this is API ${Build.VERSION.SDK_INT}", Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
}
