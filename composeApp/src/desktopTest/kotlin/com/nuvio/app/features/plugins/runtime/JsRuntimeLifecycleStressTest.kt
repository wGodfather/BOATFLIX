package com.nuvio.app.features.plugins.runtime

import com.dokar.quickjs.binding.function
import com.nuvio.app.features.plugins.runtime.js.JsRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Regression test for a native crash (EXCEPTION_ACCESS_VIOLATION in QuickJs.evaluateBytecode):
 * quickjs-kt deletes its process-wide cached JNI class refs when its unsynchronized instance
 * counter reaches 0, so creating/closing runtimes concurrently with running evaluations could
 * leave those evaluations with deleted refs. Without the fix this can kill the test JVM, so run
 * it in its own Gradle invocation.
 */
class JsRuntimeLifecycleStressTest {
    @Test
    fun `runtimes created and closed concurrently keep host callbacks working`() = runBlocking {
        val results = coroutineScope {
            (0 until 400).map { index ->
                async(Dispatchers.Default) {
                    JsRuntime().use {
                        function("hostEcho") { args -> args.size }
                        evaluate<Any?>(
                            """
                                var total = 0;
                                for (var i = 0; i < 200; i++) { total += hostEcho(i, "$index"); }
                                total;
                            """.trimIndent(),
                        )
                    }
                }
            }.awaitAll()
        }

        assertEquals(400, results.size)
        results.forEach { assertEquals(400L, (it as Number).toLong()) }
    }
}
