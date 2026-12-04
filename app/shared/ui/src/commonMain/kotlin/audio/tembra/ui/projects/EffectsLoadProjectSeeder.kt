package audio.tembra.ui.projects

import audio.tembra.data.projects.DemoAudioSource
import audio.tembra.data.projects.DemoProject
import audio.tembra.data.projects.ImportResult
import audio.tembra.data.projects.PickedFile
import audio.tembra.data.projects.ProjectRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Builds the load project once (feature 013, research R23; contracts/perf-instrumentation.md, phase `effects-load`;
 * the pattern of [StressProjectSeeder]): after [beforeStart] (the app's startup has opened its project), a project
 * under [EffectsLoadProject.ID] whose eight tracks each play one of the demo's bundled loops, imported into the
 * library as a chosen file is, with the racks [EffectsLoadProject] names: twenty-six effects. The document is written
 * to the library whole, behind the open project, so the session and what it plays stay as they are; the journey opens
 * the project from its card. A launch that finds the project in the library, long enough, builds nothing (a shorter one is replaced), and so does a second call.
 * One launch on the session's scope, named `seedEffectsLoadProject`. [seed] is called for an
 * [EffectsLoadProjectRequest], which carries nothing to pass on.
 */
class EffectsLoadProjectSeeder(
    private val repository: ProjectRepository,
    private val demoAudio: DemoAudioSource,
    private val scope: CoroutineScope,
    private val beforeStart: suspend () -> Unit = {},
) {
    private var job: Job? = null

    fun seed() {
        if (job != null) return
        job = scope.launch(CoroutineName("seedEffectsLoadProject")) {
            try {
                beforeStart()
                val built = repository.library().first().entry(EffectsLoadProject.ID)
                if (built != null) {
                    if (built.lengthSeconds >= EffectsLoadProject.MIN_LENGTH_SECONDS) return@launch
                    repository.delete(EffectsLoadProject.ID) // built when each loop played once: too short to drag for 30 s
                }
                val empty = repository.create(EffectsLoadProject.NAME, EffectsLoadProject.ID)
                val loops = DemoProject.LOOPS
                val imported = List(EffectsLoadProject.TRACKS) { index ->
                    val loop = loops[index % loops.size]
                    repository.importAudio(empty.id, PickedFile(loop.fileName) { demoAudio.open(loop.name) })
                }
                val project = EffectsLoadProject.build(empty, imported.filterIsInstance<ImportResult.Accepted>()) ?: return@launch
                repository.save(project)
            } catch (cancelled: CancellationException) {
                throw cancelled // the scope is closing: not a failure to answer for
            } catch (failure: Exception) {
                job = null // a debug build that failed (I/O) may be asked again; the app itself is unaffected
            }
        }
    }
}
