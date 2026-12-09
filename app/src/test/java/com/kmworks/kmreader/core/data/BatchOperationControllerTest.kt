package com.kmworks.kmreader.core.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchOperationControllerTest {

    @Test
    fun `runs ids sequentially and returns successful ids`() = runTest {
        val controller = BatchOperationController()
        val events = mutableListOf<String>()
        val ids = listOf("book-1", "book-2", "book-3")

        val outcome = controller.run(ids) { id ->
            events += "start:$id"
            yield()
            events += "end:$id"
        }

        assertEquals(
            listOf(
                "start:book-1",
                "end:book-1",
                "start:book-2",
                "end:book-2",
                "start:book-3",
                "end:book-3",
            ),
            events,
        )
        assertEquals(ids, outcome.succeeded)
        assertTrue(outcome.failed.isEmpty())
        assertNull(outcome.firstError)
        assertEquals(ids.size, outcome.totalCount)
    }

    @Test
    fun `continues after failures and keeps the first error`() = runTest {
        val controller = BatchOperationController()
        val attempts = mutableListOf<String>()
        val firstError = IllegalStateException("first failure")

        val outcome = controller.run(listOf("one", "two", "three", "four")) { id ->
            attempts += id
            when (id) {
                "two" -> throw firstError
                "four" -> throw IllegalArgumentException("second failure")
            }
        }

        assertEquals(listOf("one", "two", "three", "four"), attempts)
        assertEquals(listOf("one", "three"), outcome.succeeded)
        assertEquals(listOf("two", "four"), outcome.failed)
        assertSame(firstError, outcome.firstError)
        assertEquals(4, outcome.totalCount)
        assertEquals(BatchOperationState(completedCount = 4, totalCount = 4), controller.state.value)
    }

    @Test
    fun `publishes progress after each completed attempt`() = runTest {
        val controller = BatchOperationController()
        val thirdStarted = CompletableDeferred<Unit>()
        val finishThird = CompletableDeferred<Unit>()

        val running = async {
            controller.run(listOf("one", "two", "three")) { id ->
                when (id) {
                    "two" -> throw IllegalStateException("failed item still counts as attempted")
                    "three" -> {
                        thirdStarted.complete(Unit)
                        finishThird.await()
                    }
                }
            }
        }

        thirdStarted.await()
        assertEquals(
            BatchOperationState(completedCount = 2, totalCount = 3, isRunning = true),
            controller.state.value,
        )

        finishThird.complete(Unit)
        running.await()
        assertEquals(
            BatchOperationState(completedCount = 3, totalCount = 3, isRunning = false),
            controller.state.value,
        )
    }

    @Test
    fun `empty input completes without invoking the operation`() = runTest {
        val controller = BatchOperationController()

        val outcome = controller.run(emptyList()) {
            throw AssertionError("An empty batch must not invoke its operation")
        }

        assertEquals(BatchOperationOutcome(), outcome)
        assertEquals(BatchOperationState(), controller.state.value)
    }

    @Test
    fun `overlapping run fails its ids without changing the active run`() = runTest {
        val controller = BatchOperationController()
        val activeStarted = CompletableDeferred<Unit>()
        val finishActive = CompletableDeferred<Unit>()
        val activeIds = listOf("active-1", "active-2")

        val activeRun = async {
            controller.run(activeIds) { id ->
                if (id == "active-1") {
                    activeStarted.complete(Unit)
                    finishActive.await()
                }
            }
        }
        activeStarted.await()
        val activeState = controller.state.value

        val rejected = controller.run(listOf("new-1", "new-2")) {
            throw AssertionError("A rejected batch must not invoke its operation")
        }

        assertEquals(BatchOperationOutcome(failed = listOf("new-1", "new-2"), totalCount = 2), rejected)
        assertEquals(activeState, controller.state.value)

        finishActive.complete(Unit)
        val activeOutcome = activeRun.await()
        assertEquals(activeIds, activeOutcome.succeeded)
        assertTrue(activeOutcome.failed.isEmpty())
        assertEquals(
            BatchOperationState(completedCount = 2, totalCount = 2, isRunning = false),
            controller.state.value,
        )
    }

    @Test
    fun `cancellation stops remaining ids and resets running state`() = runTest {
        val controller = BatchOperationController()
        val secondStarted = CompletableDeferred<Unit>()
        val attempts = mutableListOf<String>()

        val running = async {
            controller.run(listOf("one", "two", "three")) { id ->
                attempts += id
                if (id == "two") {
                    secondStarted.complete(Unit)
                    awaitCancellation()
                }
            }
        }
        secondStarted.await()

        running.cancel()
        val cancellation = runCatching { running.await() }.exceptionOrNull()

        assertTrue(cancellation is CancellationException)
        assertEquals(listOf("one", "two"), attempts)
        assertEquals(
            BatchOperationState(completedCount = 1, totalCount = 3, isRunning = false),
            controller.state.value,
        )
    }
}
