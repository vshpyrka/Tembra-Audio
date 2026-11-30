package audio.tembra.perf

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Lifts the fingers a UiAutomator run left down when its process was stopped in the middle of a gesture. Such a run's
 * injected pointers stay down in the system's input dispatcher, which then drops every other touch on the display,
 * a later run's taps and a hand's alike, with no error anywhere (the Pixel 6 Pro, 2026-11-30: a journey stopped
 * during its pinch; `dumpsys input` showed `DeviceId(-1): touchingPointers=[Pointer(id=0), Pointer(id=1)]`, and the
 * `input` command, which injects one pointer of another device, could not end it). The same injector ends the gesture
 * here: one pointer after the other goes up, for as many pointers as asked.
 *
 * Not a test of the app: it runs only with `-e tembra.liftPointers <count>`, so the profile generation and the rounds,
 * which run this module's tests, skip it:
 *
 * ```
 * adb shell am instrument -w -e class audio.tembra.perf.LiftInjectedPointers -e tembra.liftPointers 2 \
 *     audio.tembra.perf/androidx.test.runner.AndroidJUnitRunner
 * ```
 */
@RunWith(AndroidJUnit4::class)
class LiftInjectedPointers {
    @Test
    fun lift() {
        val asked = InstrumentationRegistry.getArguments().getString(ARGUMENT)?.toIntOrNull() ?: 0
        assumeTrue("runs only with -e $ARGUMENT <count of pointers left down>", asked in 1..MAX_POINTERS)
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val properties = Array(asked) { index -> MotionEvent.PointerProperties().apply { id = index; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coordinates = Array(asked) { index ->
            MotionEvent.PointerCoords().apply { x = FIRST_X + index * STEP_X; y = Y; pressure = 1f; size = 1f }
        }
        val now = SystemClock.uptimeMillis()
        // The last pointer first: each ACTION_POINTER_UP names its index, and the first pointer leaves with ACTION_UP.
        for (left in asked downTo 1) {
            val action = if (left == 1) MotionEvent.ACTION_UP else MotionEvent.ACTION_POINTER_UP or ((left - 1) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            val event = MotionEvent.obtain(
                now, now + (asked - left) * GAP_MS, action, left, properties.copyOf(left), coordinates.copyOf(left),
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
            automation.injectInputEvent(event, true)
            event.recycle()
        }
    }

    private companion object {
        const val ARGUMENT = "tembra.liftPointers"
        const val MAX_POINTERS = 10
        const val FIRST_X = 400f
        const val STEP_X = 200f
        const val Y = 1500f
        const val GAP_MS = 10L
    }
}
