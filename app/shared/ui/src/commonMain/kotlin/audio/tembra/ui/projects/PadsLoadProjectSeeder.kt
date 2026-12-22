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
 * Builds feature 014's load project once (contracts/perf-instrumentation.md, phase `pads-load`; the pattern of
 * [EffectsLoadProjectSeeder]): after [beforeStart] (the app's startup has opened its project), a project under
 * [PadsLoadProject.ID] holding feature 013's eight tracks of the demo's loops, imported into the library as a chosen
 * file is, with their 26 effects, and the four full drum tracks [PadsLoadProject] adds. The document is written to the
 * library whole, behind the open project, so the session and what it plays stay as they are; the journey opens the
 * project from its card. A launch that finds the project in the library, long enough, builds nothing, and so does a
 * second call. One launch on the session's scope, named `seedPadsLoadProject`. [seed] is called for a
 * [PadsLoadProjectRequest], which carries nothing to pass on.
 */
class PadsLoadProjectSeeder(
    private val repository: ProjectRepository,
    private val demoAudio: DemoAudioSource,
    private val scope: CoroutineScope,
    private val beforeStart: suspend () -> Unit = {},
) {
    private var job: Job? = null

    fun seed() {
        if (job != null) return
        job = scope.launch(CoroutineName("seedPadsLoadProject")) {
            try {
                beforeStart()
                val built = repository.library().first().entry(PadsLoadProject.ID)
                if (built != null) {
                    if (built.lengthSeconds >= PadsLoadProject.MIN_LENGTH_SECONDS) return@launch
                    repository.delete(PadsLoadProject.ID)
                }
                val empty = repository.create(PadsLoadProject.NAME, PadsLoadProject.ID)
                val loops = DemoProject.LOOPS
                val imported = List(EffectsLoadProject.TRACKS) { index ->
                    val loop = loops[index % loops.size]
                    repository.importAudio(empty.id, PickedFile(loop.fileName) { demoAudio.open(loop.name) })
                }
                val project = PadsLoadProject.build(empty, imported.filterIsInstance<ImportResult.Accepted>()) ?: return@launch
                repository.save(project)
            } catch (cancelled: CancellationException) {
                throw cancelled // the scope is closing: not a failure to answer for
            } catch (failure: Exception) {
                job = null // a debug build that failed (I/O) may be asked again; the app itself is unaffected
            }
        }
    }
}
