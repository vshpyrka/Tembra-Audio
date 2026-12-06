package audio.tembra.android

import android.os.Binder
import java.lang.ref.WeakReference

/**
 * The in-process binder [PlaybackForegroundService] returns, so an instrumented test can reach the running service
 * and read its foreground type. The service is not exported; nothing outside the app can bind it.
 *
 * The service is held weakly. Once the binder has been handed out, a native global reference keeps it alive until the
 * system's process lets go of its proxy, which can be long after the service was destroyed: a strong field kept every
 * service that had been bound in memory after it stopped (MemoryLeakTest, LeakCanary). While the service runs, the
 * application's `ActivityThread` holds it.
 */
internal class PlaybackServiceBinder(service: PlaybackForegroundService) : Binder() {
    private val reference = WeakReference(service)

    /** The running service; reading it after the service has been destroyed and collected is a test error. */
    val service: PlaybackForegroundService
        get() = checkNotNull(reference.get()) { "the playback service has been destroyed" }
}
