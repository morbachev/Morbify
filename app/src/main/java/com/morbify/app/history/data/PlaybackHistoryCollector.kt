package com.morbify.app.history.data

import com.morbify.app.history.domain.EngineOutput
import com.morbify.app.history.domain.PlaybackHistoryEngine
import com.morbify.app.history.domain.PlaybackObservation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class PlaybackHistoryCollector(
    private val repository: PlaybackHistoryRepository,
    scope: CoroutineScope,
    private val engine: PlaybackHistoryEngine = PlaybackHistoryEngine(),
    private val onCountsChanged: suspend (HistoryCounts) -> Unit,
    private val onError: (Throwable) -> Unit,
) {
    private val eventSignal = Channel<Unit>(capacity = Channel.CONFLATED)
    private val events = BoundedEventBuffer<CollectorEvent>(
        capacity = MAX_BUFFERED_EVENTS,
        preserveWhenPossible = { it is CollectorEvent.Interruption },
        coalesceWithLast = { previous, next ->
            previous is CollectorEvent.Observation &&
                next is CollectorEvent.Observation &&
                previous.value.state == next.value.state &&
                previous.value.stateUpdatedElapsedMs == next.value.stateUpdatedElapsedMs &&
                previous.value.positionMs == next.value.positionMs &&
                previous.value.track.sameIdentityAs(next.value.track)
        },
    )
    @Volatile
    private var overflowReported = false

    init {
        scope.launch {
            retryUntilPersisted {
                repository.recoverInterruptedRecords()
                onCountsChanged(repository.counts())
            }
            for (ignored in eventSignal) {
                while (true) {
                    val event = events.removeFirstOrNull() ?: break
                    val output = when (event) {
                        is CollectorEvent.Observation -> engine.onObservation(event.value)
                        is CollectorEvent.Interruption -> engine.onInterruption(
                            wallClockMs = event.wallClockMs,
                            elapsedRealtimeMs = event.elapsedRealtimeMs,
                            reason = event.reason,
                        )
                    }
                    retryUntilPersisted {
                        persist(output)
                    }
                }
                overflowReported = false
            }
        }
    }

    fun submit(observation: PlaybackObservation) {
        enqueue(CollectorEvent.Observation(observation))
    }

    fun interrupt(wallClockMs: Long, elapsedRealtimeMs: Long, reason: String) {
        enqueue(CollectorEvent.Interruption(wallClockMs, elapsedRealtimeMs, reason))
    }

    private fun enqueue(event: CollectorEvent) {
        val overflowed = events.add(event)
        if (overflowed && !overflowReported) {
            overflowReported = true
            onError(CollectorEventBufferOverflowException(MAX_BUFFERED_EVENTS))
        }
        eventSignal.trySend(Unit)
    }

    private suspend fun persist(output: EngineOutput) {
        if (output.recordsToUpsert.isEmpty()) return
        repository.persist(output.recordsToUpsert)
        onCountsChanged(repository.counts())
    }

    private suspend fun retryUntilPersisted(block: suspend () -> Unit) {
        var retryDelayMs = PERSISTENCE_RETRY_INITIAL_DELAY_MS
        while (true) {
            val result = runCatching { block() }
            if (result.isSuccess) return
            onError(result.exceptionOrNull() ?: IllegalStateException("Unknown persistence failure"))
            delay(retryDelayMs)
            retryDelayMs = nextPersistenceRetryDelay(retryDelayMs)
        }
    }

    internal sealed interface CollectorEvent {
        data class Observation(val value: PlaybackObservation) : CollectorEvent
        data class Interruption(
            val wallClockMs: Long,
            val elapsedRealtimeMs: Long,
            val reason: String,
        ) : CollectorEvent
    }

    companion object {
        internal const val MAX_BUFFERED_EVENTS = 2_048
        internal const val PERSISTENCE_RETRY_INITIAL_DELAY_MS = 1_000L
        internal const val PERSISTENCE_RETRY_MAX_DELAY_MS = 15L * 60L * 1_000L

        internal fun nextPersistenceRetryDelay(currentDelayMs: Long): Long =
            (currentDelayMs * 2).coerceAtMost(PERSISTENCE_RETRY_MAX_DELAY_MS)
    }
}

internal class BoundedEventBuffer<T>(
    private val capacity: Int,
    private val preserveWhenPossible: (T) -> Boolean,
    private val coalesceWithLast: (T, T) -> Boolean = { _, _ -> false },
) {
    private val values = ArrayDeque<T>(capacity)

    init {
        require(capacity > 0)
    }

    @Synchronized
    fun add(value: T): Boolean {
        val last = values.lastOrNull()
        if (last != null && coalesceWithLast(last, value)) {
            values.removeLast()
            values.addLast(value)
            return false
        }
        var overflowed = false
        if (values.size >= capacity) {
            val removableIndex = values.indexOfFirst { !preserveWhenPossible(it) }
            if (removableIndex >= 0) values.removeAt(removableIndex) else values.removeFirst()
            overflowed = true
        }
        values.addLast(value)
        return overflowed
    }

    @Synchronized
    fun removeFirstOrNull(): T? = if (values.isEmpty()) null else values.removeFirst()

    @Synchronized
    fun size(): Int = values.size
}

internal class CollectorEventBufferOverflowException(capacity: Int) :
    Exception("Playback event buffer reached its bounded capacity of $capacity")
