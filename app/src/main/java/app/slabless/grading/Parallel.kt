package app.slabless.grading

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Runs independent per-frame work on a few threads (the pipeline is plain JVM code, no Android). */
internal object Parallel {
    /** Leaves a core for the UI; at most 4, which is where OpenCV's own threading takes over. */
    val threads: Int = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 4)

    /**
     * Calls [block] for every index in 0 until [count], spread over [workers] threads. Each thread
     * first makes its own [resource] (objects that aren't thread-safe, like a feature detector) and
     * releases it with [release] at the end. The first failure is rethrown once all threads stop.
     */
    fun <R> forEach(count: Int, workers: Int = threads, resource: () -> R, release: (R) -> Unit = {}, block: (R, Int) -> Unit) {
        if (count <= 0) return
        val n = workers.coerceIn(1, count)
        if (n == 1) {
            val r = resource()
            try { for (i in 0 until count) block(r, i) } finally { release(r) }
            return
        }
        val next = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(n)
        try {
            val futures = (0 until n).map {
                pool.submit(Callable {
                    val r = resource()
                    try {
                        while (true) {
                            val i = next.getAndIncrement()
                            if (i >= count) break
                            block(r, i)
                        }
                    } catch (e: Throwable) {
                        next.set(count) // the others stop at their next index
                        throw e
                    } finally {
                        release(r)
                    }
                })
            }
            var failure: Throwable? = null
            for (f in futures) {
                try { f.get() } catch (e: ExecutionException) { if (failure == null) failure = e.cause ?: e }
            }
            failure?.let { throw it }
        } finally {
            pool.shutdown()
        }
    }

    fun forEach(count: Int, workers: Int = threads, block: (Int) -> Unit) =
        forEach(count, workers, resource = {}, block = { _, i -> block(i) })
}
