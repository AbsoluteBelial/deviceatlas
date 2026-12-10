package com.atlas.deviceinfo.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class BoundedCallTest {
    @Test fun timingOutUnblocksCallerAndAllowsNextOperation() = runBlocking {
        val channel = BoundedCall("test-timeout")
        val aborted = AtomicBoolean()
        val result = channel.run(250, { aborted.set(true) }) {
            CountDownLatch(1).await(10, TimeUnit.SECONDS)
            "late"
        }
        assertNull(result)
        assertTrue(aborted.get())
        assertEquals("recovered", channel.run(2_000) { "recovered" })
    }

    @Test fun cancellingForegroundSampleStopsTheWait() = runBlocking {
        val channel = BoundedCall("test-cancel")
        val entered = CompletableDeferred<Unit>()
        val left = CountDownLatch(1)
        val job = launch {
            channel.run(10_000) {
                entered.complete(Unit)
                try {
                    CountDownLatch(1).await(10, TimeUnit.SECONDS)
                } finally {
                    left.countDown()
                }
            }
        }
        withTimeout(2_000) { entered.await() }
        withTimeout(2_000) { job.cancelAndJoin() }
        assertTrue(left.await(2, TimeUnit.SECONDS))
    }
}
