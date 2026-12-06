package audio.tembra.android

import android.net.Uri
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The application graph's hosts outlive [MainActivity]: each activity attaches in `onCreate` and detaches in `onDestroy`.
 * A finishing activity's `onDestroy` can run after its successor's `onCreate` (a window closed and opened again at once),
 * so a detach from an activity that is no longer the attached one must leave the newer activity's launchers in place,
 * and the activity that is attached must be released by its own detach, so the host never keeps it alive.
 */
class HostDetachTest {

    private val replaced = Any()
    private val current = Any()
    private val launched = mutableListOf<String>()

    @Test
    fun theMicrophoneHostKeepsTheCurrentActivityWhenTheReplacedOneDetachesLate() {
        val host = MicrophonePermissionHost()
        host.attach(owner = replaced, launch = { launched += "replaced" }, rationale = { false })
        host.attach(owner = current, launch = { launched += "current" }, rationale = { true })
        host.detach(replaced)
        assertTrue(host.shouldShowRationale(), "the current activity's rationale check was dropped")
        host.detach(current)
        assertFalse(host.shouldShowRationale(), "the host still asks a detached activity")
    }

    @Test
    fun theMicrophoneHostAsksThroughTheCurrentActivityAfterALateDetach() = runBlocking {
        val host = MicrophonePermissionHost()
        host.attach(owner = replaced, launch = { launched += "replaced" }, rationale = { false })
        host.attach(owner = current, launch = { launched += "current" }, rationale = { false })
        host.detach(replaced)
        val answer = async(start = CoroutineStart.UNDISPATCHED) { host.launch() }
        host.onResult(true)
        assertTrue(answer.await())
        assertEquals(listOf("current"), launched)
    }

    @Test
    fun theMicrophoneHostAnswersNoOnceItsActivityDetaches() = runBlocking {
        val host = MicrophonePermissionHost()
        host.attach(owner = current, launch = { launched += "current" }, rationale = { false })
        host.detach(current)
        assertFalse(host.launch())
        assertEquals(emptyList(), launched)
    }

    @Test
    fun thePickerHostOpensThroughTheCurrentActivityAfterALateDetach() = runBlocking {
        val host = AudioFilePickerHost()
        host.attach(owner = replaced, launchOne = { launched += "replaced" }, launchMany = { launched += "replaced" })
        host.attach(owner = current, launchOne = { launched += "current one" }, launchMany = { launched += "current many" })
        host.detach(replaced)
        val pick = async(start = CoroutineStart.UNDISPATCHED) { host.open(arrayOf("audio/*"), multiple = false) }
        host.onResult(null as Uri?)
        assertNull(pick.await())
        assertEquals(listOf("current one"), launched)
    }

    @Test
    fun thePickerHostOpensNothingOnceItsActivityDetaches() = runBlocking {
        val host = AudioFilePickerHost()
        host.attach(owner = current, launchOne = { launched += "current" }, launchMany = { launched += "current" })
        host.detach(current)
        assertNull(host.open(arrayOf("audio/*"), multiple = true))
        assertEquals(emptyList(), launched)
    }

    @Test
    fun theNotificationHostAsksThroughTheCurrentActivityAfterALateDetach() {
        val host = NotificationPermissionHost(sdk = 33, onGranted = {})
        host.attach(owner = replaced, isGranted = { false }, launch = { launched += "replaced" })
        host.attach(owner = current, isGranted = { false }, launch = { launched += "current" })
        host.detach(replaced)
        host.requestOnceForPlayback()
        assertEquals(listOf("current"), launched)
    }

    @Test
    fun theNotificationHostAsksNothingOnceItsActivityDetaches() {
        val host = NotificationPermissionHost(sdk = 33, onGranted = {})
        host.attach(owner = current, isGranted = { false }, launch = { launched += "current" })
        host.detach(current)
        host.requestOnceForPlayback()
        assertEquals(emptyList(), launched)
    }
}
