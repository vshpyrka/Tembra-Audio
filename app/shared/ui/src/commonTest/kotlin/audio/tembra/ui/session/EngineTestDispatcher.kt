package audio.tembra.ui.session

import audio.tembra.engine.FakeAudioEngine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlin.coroutines.CoroutineContext

/**
 * Stands in for `EngineDispatchers.blocking` in the session's tests (feature 013, task T038): it runs its work on the
 * test's own dispatcher, so virtual time stays in charge, and remembers which of the fake engine's calls were made by
 * the work it was given ([calls]), which is how a test tells that the racks' bind left the caller's dispatcher. While
 * [hold] is set it keeps what it is given until [release], so a test can act while a bind is in flight.
 */
internal class EngineTestDispatcher(private val delegate: CoroutineDispatcher, private val engine: FakeAudioEngine) : CoroutineDispatcher() {

    /** The engine calls made on this dispatcher, in order. */
    val calls = mutableListOf<String>()

    /** While true, dispatched work waits for [release]. */
    var hold = false

    private val held = ArrayDeque<Pair<CoroutineContext, Runnable>>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        if (hold) held += context to block else run(context, block)
    }

    /** Ends [hold] and hands everything kept to the test's dispatcher, in the order it arrived. */
    fun release() {
        hold = false
        while (held.isNotEmpty()) {
            val (context, block) = held.removeFirst()
            run(context, block)
        }
    }

    private fun run(context: CoroutineContext, block: Runnable) {
        delegate.dispatch(
            context,
            Runnable {
                val from = engine.calls.size
                block.run()
                calls += engine.calls.drop(from)
            },
        )
    }
}
