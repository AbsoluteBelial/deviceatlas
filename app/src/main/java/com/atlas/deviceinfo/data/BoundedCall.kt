package com.atlas.deviceinfo.data

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

internal class BoundedCall(name: String) {
    private val worker = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(1),
        { task -> Thread(task, name).apply { isDaemon = true } }
    )

    suspend fun <T> run(timeoutMs: Long, abort: () -> Unit = {}, call: () -> T): T? =
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { continuation ->
                val lock = Any()
                var running = false
                val task = FutureTask {
                    synchronized(lock) {
                        if (!continuation.isActive) return@FutureTask
                        running = true
                    }
                    val result = try {
                        call()
                    } catch (_: Exception) {
                        null
                    } finally {
                        synchronized(lock) { running = false }
                    }
                    continuation.resume(result)
                }
                continuation.invokeOnCancellation {
                    synchronized(lock) {
                        task.cancel(true)
                        if (running) abort()
                    }
                    worker.remove(task)
                }
                try {
                    if (continuation.isActive) worker.execute(task)
                } catch (_: RejectedExecutionException) {
                    continuation.resume(null)
                }
            }
        }
}
